package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.brokercharges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.TradeAmendmentEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.TradeAmendmentRepository;
import com.thiru.wealthlens.portfolio.service.IntradayTradesService;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import com.thiru.wealthlens.taxplanning.profile.TaxpayerProfileRepository;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

/**
 * Correcting an intraday trade prices it again, folds its years' charge summaries again and marks the drafts of those years (W-624),
 * on the shipped cards. Figures by hand in {@code docs/taxplanning-build/plans/W-624.md}.
 */
class IntradayTradeCorrectionIntegrationTest extends AbstractChargeAuditIntegrationTest {

    private static final String YEAR = "2026-2027";
    private static final String DAY = "2026-06-10";
    private static final String TAX = "/api/v1/me/tax";

    @Autowired
    private IntradayTradesService intradayTradesService;

    @Autowired
    private TradeAmendmentRepository tradeAmendmentRepository;

    @Autowired
    private TaxpayerProfileRepository taxpayerProfileRepository;

    @BeforeEach
    void registerTheTradedIsin() {
        registerIsins("INFY");
    }

    @Test
    void amend_whenAnIntradaySalesPriceChanges_pricesItAgainAndRefoldsTheYear() {
        // Given
        intraday("BUY", 1000, DAY);
        intraday("SELL", 1080, DAY);

        // When
        amend(tradeOf(TransactionType.SELL), Map.of("price", 1120));

        // Then -- the sale costs 20 + 28.00 + 3.44 + 0.11 + 4.24 = 55.79; 12,000 - 30.34 - 55.79; one charge row a trade
        assertThat(profitsShown()).hasSize(2).allSatisfy(profit -> assertMoney(11_913.87, profit.asDouble()));
        assertMoney(86.13, yearsCharges(YEAR));
        assertThat(chargeRows()).hasSize(2);
    }

    @Test
    void amend_whenBothIntradayTradesAreVoided_leavesTheYearNoCharges() {
        // Given
        intraday("BUY", 1000, DAY);
        intraday("SELL", 1080, DAY);

        // When
        amend(tradeOf(TransactionType.SELL), Map.of("kind", "VOID"));
        assertMoney(30.34, yearsCharges(YEAR));
        amend(tradeOf(TransactionType.BUY), Map.of("kind", "VOID"));

        // Then
        assertMoney(0, yearsCharges(YEAR));
        assertThat(chargeRows()).isEmpty();
        assertThat(intradayTradesService.tradesFor(EMAIL, YEAR, new TradeHolder(ownHolderId(EMAIL)))).isEmpty();
    }

    @Test
    void amend_whenAnIntradayTradeMovesToAnotherYear_correctsBothYearsAndMarksBothDrafts() {
        // Given -- a buy on 30 March 2026, and a draft for each year
        String profileId = profile();
        String draft2025 = draft(profileId, 2025);
        String draft2026 = draft(profileId, 2026);
        intraday("BUY", 1000, "2026-03-30");
        assertMoney(30.34, yearsCharges("2025-2026"));

        // When
        amend(tradeOf(TransactionType.BUY), Map.of("transactionDate", "2026-04-01"));

        // Then
        assertMoney(0, yearsCharges("2025-2026"));
        assertMoney(30.34, yearsCharges(YEAR));
        assertThat(correctionsOf(draft2025)).containsExactly(onlyAmendment());
        assertThat(correctionsOf(draft2026)).containsExactly(onlyAmendment());
    }

    @Test
    void amend_whenAnIntradayTradeIsCorrected_marksItsYearsDraftOnly() {
        // Given
        String profileId = profile();
        String draft2025 = draft(profileId, 2025);
        String draft2026 = draft(profileId, 2026);
        intraday("BUY", 1000, DAY);
        intraday("SELL", 1080, DAY);
        assertThat(correctionsOf(draft2026)).isEmpty();

        // When
        amend(tradeOf(TransactionType.SELL), Map.of("price", 1120));

        // Then
        assertThat(correctionsOf(draft2026)).containsExactly(onlyAmendment());
        assertThat(correctionsOf(draft2025)).isEmpty();
    }

    @Test
    void amend_whenADeliveryTradeIsCorrected_keepsItsCharges() {
        // Given
        assertThat(tradeV2(trade("INFY", "DELIVERY", "BUY", 100, 1000, DAY)).getStatusCode().value()).isEqualTo(200);
        double chargedBefore = chargeRows().getFirst().getTotalCharges();
        assertThat(chargedBefore).isPositive();

        // When
        amend(tradeOf(TransactionType.BUY), Map.of("price", 2000));

        // Then
        assertThat(chargeRows()).singleElement()
                .satisfies(charge -> assertMoney(chargedBefore, charge.getTotalCharges()));
        assertMoney(chargedBefore, yearsCharges(YEAR));
    }

    private void intraday(String side, double price, String date) {
        Map<String, Object> body = trade("INFY", "DELIVERY", side, 100, price, date);
        body.put("tradeNature", TradeNature.INTRADAY.name());
        assertThat(tradeV2(body).getStatusCode().value()).isEqualTo(200);
    }

    /** Corrects a trade: an {@code AMEND} unless {@code changes} names another kind. */
    private void amend(TransactionEntity trade, Map<String, Object> changes) {
        Map<String, Object> body = new HashMap<>(Map.of("kind", "AMEND", "reason", "W-624 test correction"));
        body.putAll(changes);
        ResponseEntity<String> amended = call(HttpMethod.POST, "/api/v1/me/portfolio/transactions/" + trade.getId() + "/amendments",
                generateToken(EMAIL), body);
        assertThat(amended.getStatusCode().value()).as(amended.getBody()).isEqualTo(200);
    }

    private TransactionEntity tradeOf(TransactionType side) {
        return transactionRepository.findByEmail(EMAIL).stream().filter(trade -> trade.getTransactionType() == side)
                .findFirst().orElseThrow();
    }

    private List<UserChargeEntity> chargeRows() {
        return userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(EMAIL);
    }

    /** The year's charge summary, nil when it holds none. */
    private double yearsCharges(String financialYear) {
        var summary = profitAndLossRepository
                .findByEmailAndAccountHolderIdAndFinancialYear(EMAIL, ownHolderId(EMAIL), FinancialYear.parse(financialYear).label())
                .orElseThrow().getRealisedProfits().getYearlyChargeSummary();
        return summary == null ? 0 : summary.getTotalCharges();
    }

    private List<JsonNode> profitsShown() {
        return json(get("/api/v1/me/portfolio/transactions")).get("content").valueStream()
                .map(row -> row.get("intradayProfit")).toList();
    }

    private String onlyAmendment() {
        List<TradeAmendmentEntity> amendments = tradeAmendmentRepository.findAll();
        assertThat(amendments).hasSize(1);
        return amendments.getFirst().getId();
    }

    private String profile() {
        String holderId = ownHolderId(EMAIL);
        created(TAX + "/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT", "accountHolderId": "%s"}""".formatted(holderId));
        return taxpayerProfileRepository.findByEmailAndAccountHolderId(EMAIL, holderId).getFirst().getId();
    }

    private String draft(String profileId, int taxYearStart) {
        return created(TAX + "/profiles/" + profileId + "/workspaces/" + taxYearStart + "/drafts", "{\"label\": \"Mine\"}")
                .get("id").asString();
    }

    private JsonNode created(String path, String body) {
        ResponseEntity<String> created = call(HttpMethod.POST, path, generateToken(EMAIL), body);
        assertThat(created.getStatusCode().value()).as(created.getBody()).isEqualTo(200);
        return json(created);
    }

    /** The corrections the draft names since it was last computed. */
    private List<String> correctionsOf(String draftId) {
        JsonNode changed = json(get(TAX + "/drafts/" + draftId)).get("holdingsChanged");
        return changed == null || changed.isNull() ? List.of()
                : changed.get("correctionIds").valueStream().map(JsonNode::asString).toList();
    }
}
