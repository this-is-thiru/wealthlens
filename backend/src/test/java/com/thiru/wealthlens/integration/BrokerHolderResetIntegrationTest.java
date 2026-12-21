package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.dto.BrokerImportPeriod.Source;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.entity.CoveredPeriodEntity;
import com.thiru.wealthlens.portfolio.repository.BrokerImportStartRepository;
import com.thiru.wealthlens.portfolio.repository.CoveredPeriodRepository;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.taxplanning.profile.TaxpayerProfileRepository;
import io.restassured.RestAssured;
import java.net.URI;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W-586g g3 (D-1473, D-1474): reset one broker and holder's data in one transaction, refold P&L from what remains,
 * refuse while a custody transfer touches the broker, and mark affected tax drafts stale via {@code HoldingsReset}.
 */
class BrokerHolderResetIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "broker-holder-reset@example.com";
    private static final String OTHER_USER = "broker-holder-reset-other@example.com";
    private static final String TRADE = "/api/v1/me/portfolio/transaction/v2";
    private static final String PNL = "/api/v1/me/portfolio/profit-and-loss";
    private static final String TAX = "/api/v1/me/tax";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired private PortfolioRepository portfolioRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private TradeOutcomeRepository tradeOutcomeRepository;
    @Autowired private CoveredPeriodRepository coveredPeriodRepository;
    @Autowired private BrokerImportStartRepository brokerImportStartRepository;
    @Autowired private TaxpayerProfileRepository taxpayerProfileRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void registerStocks() {
        registerIsins("INFY", "TCS");
    }

    @Test
    void reset_whenTwoBrokersExist_deletesOnlyTargetRefoldsPnlAndSecondCallIsIdempotent() {
        // Given — Holder H: Zerodha INFY (+200) and Upstox TCS (+300); FY 2023-24 shows 500
        String holderId = ownHolderId(USER);
        seedTwoBrokerTrades(USER, holderId);
        setImportStart(USER, holderId, "ZERODHA", "2023-04-01");
        saveCoveredPeriod(USER, holderId, BrokerName.ZERODHA);
        assertThat(fy2023Profit(USER, holderId)).isEqualTo(500.0);

        // When — test 1: reset H, Zerodha
        ResponseEntity<String> first = reset(USER, holderId, "ZERODHA", "Self");
        assertThat(first.getStatusCode().value()).as(first.getBody()).isEqualTo(200);
        JsonNode body = JSON.readTree(first.getBody());

        // Then — FY 2023-24 shows 300; Zerodha tables empty; Upstox untouched
        assertThat(body.get("transactions").asLong()).isEqualTo(2L);
        assertThat(body.get("tradeOutcomes").asLong()).isEqualTo(1L);
        assertThat(body.get("coveredPeriods").asLong()).isEqualTo(1L);
        assertThat(body.get("brokerImportStarts").asLong()).isEqualTo(1L);
        assertThat(body.get("recomputedFinancialYears").size()).isEqualTo(1);
        assertThat(body.get("recomputedFinancialYears").get(0).asString()).isEqualTo("2023-2024");

        assertThat(fy2023Profit(USER, holderId)).isEqualTo(300.0);
        assertThat(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(USER, BrokerName.ZERODHA, holderId)).isEmpty();
        assertThat(transactionRepository.findByEmailAndAccountHolderIdAndBrokerName(USER, holderId, BrokerName.ZERODHA)).isEmpty();
        assertThat(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndBrokerName(USER, holderId, BrokerName.ZERODHA)).isEmpty();
        assertThat(coveredPeriodRepository.findByEmailAndBrokerNameAndAccountHolderId(USER, BrokerName.ZERODHA, holderId)).isEmpty();
        assertThat(brokerImportStartRepository.findByEmailAndBrokerNameAndAccountHolderId(USER, BrokerName.ZERODHA, holderId)).isEmpty();

        assertThat(transactionRepository.findByEmailAndAccountHolderIdAndBrokerName(USER, holderId, BrokerName.UPSTOX)).hasSize(2);
        assertThat(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndBrokerName(USER, holderId, BrokerName.UPSTOX)).hasSize(1);

        // When — test 2: second identical call deletes 0 rows and keeps P&L at 300
        ResponseEntity<String> second = reset(USER, holderId, "ZERODHA", "Self");
        assertThat(second.getStatusCode().value()).as(second.getBody()).isEqualTo(200);
        JsonNode secondBody = JSON.readTree(second.getBody());
        assertThat(secondBody.get("lots").asLong()).isZero();
        assertThat(secondBody.get("deletedHeldTrades").asLong()).isZero();
        assertThat(secondBody.get("transactions").asLong()).isZero();
        assertThat(secondBody.get("tradeOutcomes").asLong()).isZero();
        assertThat(secondBody.get("coveredPeriods").asLong()).isZero();
        assertThat(secondBody.get("brokerImportStarts").asLong()).isZero();
        assertThat(secondBody.get("userCharges").asLong()).isZero();
        assertThat(secondBody.get("recomputedFinancialYears").size()).isZero();
        assertThat(fy2023Profit(USER, holderId)).isEqualTo(300.0);
    }

    @Test
    void reset_whenConfirmHolderNameIsWrong_returns400AndLeavesEverythingUnchanged() {
        // Given — test 3
        String holderId = ownHolderId(USER);
        seedTwoBrokerTrades(USER, holderId);

        // When
        ResponseEntity<String> response = reset(USER, holderId, "ZERODHA", "self");

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(fy2023Profit(USER, holderId)).isEqualTo(500.0);
        assertThat(transactionRepository.findByEmailAndAccountHolderIdAndBrokerName(USER, holderId, BrokerName.ZERODHA)).hasSize(2);
    }

    @Test
    void reset_whenCustodyTransferTouchesBroker_returns400NamingTransferAndDeletesNothing() {
        // Given — test 4: Zerodha -> Upstox custody transfer of H
        String holderId = ownHolderId(USER);
        buy(USER, holderId, "ZERODHA", "INFY", 10, 100, "2023-04-10");
        ResponseEntity<String> transfer = call(USER, HttpMethod.POST, "/api/v1/me/portfolio/custody-transfers", Map.of(
                "accountHolderId", holderId,
                "fromBroker", "ZERODHA",
                "toBroker", "UPSTOX",
                "assetType", "EQUITY",
                "stockCode", "INFY",
                "quantity", 5,
                "transferDate", "2023-05-15"));
        assertThat(transfer.getStatusCode().value()).as(transfer.getBody()).isEqualTo(201);
        String transferId = JSON.readTree(transfer.getBody()).get("id").asString();

        // When
        ResponseEntity<String> refused = reset(USER, holderId, "ZERODHA", "Self");

        // Then
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains(transferId).contains("2023-05-15");
        assertThat(transactionRepository.findByEmailAndAccountHolderIdAndBrokerName(USER, holderId, BrokerName.ZERODHA)).hasSize(1);
    }

    @Test
    void reset_whenOtherUserAndHolderExist_leavesThemUntouchedAndMarksComputedDraftStale() {
        // Given — test 5: H (Self) + another holder (Ravi) + another user, all on Zerodha; computed draft for FY 2023-24
        String selfHolder = ownHolderId(USER);
        String otherHolder = holderId(USER, "Ravi");
        String otherUserHolder = ownHolderId(OTHER_USER);
        seedTwoBrokerTrades(USER, selfHolder);
        buy(USER, otherHolder, "ZERODHA", "INFY", 10, 100, "2023-04-10");
        buy(OTHER_USER, otherUserHolder, "ZERODHA", "INFY", 10, 100, "2023-04-10");

        String profileId = profile(USER, selfHolder, "ABCDE1234F");
        String draftId = draft(USER, profileId, 2023);

        // When
        ResponseEntity<String> response = reset(USER, selfHolder, "ZERODHA", "Self");
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);

        // Then — other holder & other user untouched
        assertThat(transactionRepository.findByEmailAndAccountHolderIdAndBrokerName(USER, otherHolder, BrokerName.ZERODHA))
                .hasSize(1);
        assertThat(transactionRepository.findByEmailAndAccountHolderIdAndBrokerName(OTHER_USER, otherUserHolder, BrokerName.ZERODHA))
                .hasSize(1);

        // And — draft for FY 2023-24 is marked stale with one ZERODHA reset and empty correctionIds
        JsonNode holdingsChanged = viewDraft(USER, draftId).get("holdingsChanged");
        assertThat(holdingsChanged).isNotNull();
        assertThat(holdingsChanged.get("accountHolderId").asString()).isEqualTo(selfHolder);
        assertThat(holdingsChanged.get("correctionIds").size()).isZero();
        assertThat(holdingsChanged.get("resets").size()).isEqualTo(1);
        assertThat(holdingsChanged.get("resets").get(0).get("brokerName").asString()).isEqualTo("ZERODHA");
        assertThat(holdingsChanged.get("resets").get(0).get("at").asString()).isNotBlank();
    }

    @Test
    void reset_whenDraftHasLegacyHoldingsChangedWithoutResets_readsEmptyResetsAndAppendsNewReset() {
        // Given — test 6: legacy holdings_changed JSON stored without resets
        String selfHolder = ownHolderId(USER);
        seedTwoBrokerTrades(USER, selfHolder);
        String profileId = profile(USER, selfHolder, "ABCDE1234F");
        String draftId = draft(USER, profileId, 2023);
        jdbcTemplate.update("UPDATE taxplanning.tax_filing_drafts SET holdings_changed = ? WHERE id = ?",
                "{\"since\":\"2026-03-10T10:00:00\",\"accountHolderId\":\"" + selfHolder + "\",\"correctionIds\":[\"corr-old\"]}",
                draftId);

        // Verify legacy value reads back with resets empty before the reset
        JsonNode before = viewDraft(USER, draftId).get("holdingsChanged");
        assertThat(before.get("correctionIds").size()).isEqualTo(1);
        assertThat(before.get("correctionIds").get(0).asString()).isEqualTo("corr-old");
        assertThat(before.get("resets").size()).isZero();

        // When
        ResponseEntity<String> response = reset(USER, selfHolder, "ZERODHA", "Self");
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);

        // Then — appends one reset while keeping since and correctionIds
        JsonNode after = viewDraft(USER, draftId).get("holdingsChanged");
        assertThat(after.get("since").asString()).startsWith("2026-03-10T10:00:00");
        assertThat(after.get("correctionIds").size()).isEqualTo(1);
        assertThat(after.get("correctionIds").get(0).asString()).isEqualTo("corr-old");
        assertThat(after.get("resets").size()).isEqualTo(1);
        assertThat(after.get("resets").get(0).get("brokerName").asString()).isEqualTo("ZERODHA");
    }

    private void seedTwoBrokerTrades(String email, String holderId) {
        buy(email, holderId, "ZERODHA", "INFY", 10, 100, "2023-04-10");
        sell(email, holderId, "ZERODHA", "INFY", 10, 120, "2023-06-01");
        buy(email, holderId, "UPSTOX", "TCS", 5, 200, "2023-04-12");
        sell(email, holderId, "UPSTOX", "TCS", 5, 260, "2023-06-05");
    }

    private void buy(String email, String holderId, String broker, String stock, double qty, double price, String date) {
        recordTrade(email, holderId, new TradeSpec(broker, stock, "BUY", qty, price, date));
    }

    private void sell(String email, String holderId, String broker, String stock, double qty, double price, String date) {
        recordTrade(email, holderId, new TradeSpec(broker, stock, "SELL", qty, price, date));
    }

    private void recordTrade(String email, String holderId, TradeSpec spec) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", spec.stock());
        body.put("stockName", spec.stock());
        body.put("exchangeName", "NSE");
        body.put("brokerName", spec.broker());
        body.put("assetType", AssetType.EQUITY.name());
        body.put("segment", "DELIVERY");
        body.put("accountHolderId", holderId);
        body.put("transactionType", spec.side());
        body.put("price", spec.price());
        body.put("quantity", spec.qty());
        body.put("transactionDate", spec.date());
        ResponseEntity<String> traded = call(email, HttpMethod.POST, TRADE, body);
        assertThat(traded.getStatusCode().value()).as(traded.getBody()).isEqualTo(200);
    }

    private record TradeSpec(String broker, String stock, String side, double qty, double price, String date) {
    }

    private void setImportStart(String email, String holderId, String broker, String startsOn) {
        ResponseEntity<String> response = call(email, HttpMethod.PUT, "/api/v1/me/portfolio/broker-import-starts",
                Map.of("brokerName", broker, "accountHolderId", holderId, "startsOn", startsOn));
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
    }

    private void saveCoveredPeriod(String email, String holderId, BrokerName broker) {
        CoveredPeriodEntity period = new CoveredPeriodEntity();
        period.setEmail(email);
        period.setAccountHolderId(holderId);
        period.setBrokerName(broker);
        period.setCoversFrom(LocalDate.of(2023, 4, 1));
        period.setCoversTo(LocalDate.of(2024, 3, 31));
        period.setPeriodSource(Source.STATED);
        period.setFileName("tradebook.xlsx");
        coveredPeriodRepository.save(period);
    }

    private ResponseEntity<String> reset(String email, String holderId, String broker, String confirmName) {
        return call(email, HttpMethod.POST,
                "/api/v1/me/portfolio/account-holders/" + holderId + "/brokers/" + broker + "/reset",
                Map.of("confirmHolderName", confirmName));
    }

    private double fy2023Profit(String email, String holderId) {
        ResponseEntity<String> response = call(email, HttpMethod.GET,
                PNL + "?financialYear=2023-2024&accountHolderId=" + holderId, null);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        return JSON.readTree(response.getBody()).get("realisedProfits")
                .get("gainsByAssetAndSegment").get("EQUITY").get("DELIVERY").get("profit").asDouble();
    }

    private String profile(String email, String holderId, String pan) {
        ResponseEntity<String> created = call(email, HttpMethod.POST, TAX + "/profiles", """
                {"name": "Self", "pan": "%s", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT", "accountHolderId": "%s"}""".formatted(pan, holderId));
        assertThat(created.getStatusCode().value()).as(created.getBody()).isEqualTo(200);
        return taxpayerProfileRepository.findByEmailAndAccountHolderId(email, holderId).getFirst().getId();
    }

    private String draft(String email, String profileId, int taxYearStart) {
        ResponseEntity<String> created = call(email, HttpMethod.POST,
                TAX + "/profiles/" + profileId + "/workspaces/" + taxYearStart + "/drafts",
                "{\"label\": \"Mine\"}");
        assertThat(created.getStatusCode().value()).as(created.getBody()).isEqualTo(200);
        return JSON.readTree(created.getBody()).get("id").asString();
    }

    private JsonNode viewDraft(String email, String draftId) {
        ResponseEntity<String> view = call(email, HttpMethod.GET, TAX + "/drafts/" + draftId, null);
        assertThat(view.getStatusCode().value()).as(view.getBody()).isEqualTo(200);
        return JSON.readTree(view.getBody());
    }

    private ResponseEntity<String> call(String email, HttpMethod method, String path, Object body) {
        RestTemplate client = new RestTemplate(new JdkClientHttpRequestFactory());
        client.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(email, "USER"));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return client.exchange(URI.create("http://localhost:" + RestAssured.port + path), method,
                new HttpEntity<>(body, headers), String.class);
    }
}
