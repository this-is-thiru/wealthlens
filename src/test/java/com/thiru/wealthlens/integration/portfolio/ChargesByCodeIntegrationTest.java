package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.AmendmentKind;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeAmendmentRepository;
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
 * Entering what an old sale's charges were (W-644). The sale of 40 took lots of 10 and 30, so its ₹20 stands as ₹5 and ₹15, and each
 * code entered is shared 1 to 3.
 */
class ChargesByCodeIntegrationTest extends AbstractChargeAuditIntegrationTest {

    @Autowired
    private TradeAmendmentRepository tradeAmendmentRepository;

    @BeforeEach
    void registerTheTradedIsin() {
        registerIsins("INFY");
    }

    @Test
    void enter_whenTheCodesAddUp_sharesEachOverTheLotsAndChangesNoAmount() {
        // Given
        String saleId = oldSale(5, 15);

        // When
        ResponseEntity<String> answer = enter(saleId, Map.of(), Map.of("BROKERAGE", 16.00, "GST", 2.88, "STT", 1.12));

        // Then -- a quarter of each code is on the lot of 10
        assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(200);
        assertThat(rowOf(10).getSellChargeBreakup()).containsExactlyInAnyOrderEntriesOf(Map.of("BROKERAGE", 4.0, "GST", 0.72, "STT", 0.28));
        assertThat(rowOf(30).getSellChargeBreakup()).containsExactlyInAnyOrderEntriesOf(Map.of("BROKERAGE", 12.0, "GST", 2.16, "STT", 0.84));
        assertMoney(5, rowOf(10).getSellBrokerCharges());
        assertMoney(15, rowOf(30).getSellBrokerCharges());
        assertThat(tradeAmendmentRepository.findAll()).singleElement()
                .satisfies(logged -> assertThat(logged.getKind()).isEqualTo(AmendmentKind.CHARGES_BY_CODE));
    }

    @Test
    void enter_whenSharesDoNotComeToWholePaise_stillAddsUpByLotAndByCode() {
        // Given -- 16.95 and 3.05 shared over 6.67 and 13.33 leaves paise over on both lots
        String saleId = oldSale(6.67, 13.33);

        // When
        enter(saleId, Map.of(), Map.of("BROKERAGE", 16.95, "GST", 3.05));

        // Then -- and STT, left out, is a line at nil
        assertMoney(6.67, total(rowOf(10).getSellChargeBreakup()));
        assertMoney(13.33, total(rowOf(30).getSellChargeBreakup()));
        assertMoney(16.95, rowOf(10).getSellChargeBreakup().get("BROKERAGE") + rowOf(30).getSellChargeBreakup().get("BROKERAGE"));
        assertThat(rowOf(10).getSellChargeBreakup()).containsEntry("STT", 0.0);
    }

    @Test
    void enter_whenEnteredAgain_replacesTheEarlierEntry() {
        // Given
        String saleId = oldSale(5, 15);
        enter(saleId, Map.of(), Map.of("BROKERAGE", 20.0));

        // When
        ResponseEntity<String> answer = enter(saleId, Map.of(), Map.of("BROKERAGE", 16.0, "GST", 4.0));

        // Then
        assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(200);
        assertThat(answer.getBody()).contains("\"accountHolderName\":\"Self\"");
        assertThat(rowOf(10).getSellChargeBreakup()).containsEntry("BROKERAGE", 4.0).containsEntry("GST", 1.0);
        assertThat(tradeAmendmentRepository.findAll()).hasSize(2);
    }

    @Test
    void enter_whenTheCodesDoNotAddUp_refusesAndChangesNothing() {
        // Given
        String saleId = oldSale(5, 15);

        // When / Then
        assertRefused(enter(saleId, Map.of(), Map.of("BROKERAGE", 19.99)),
                "The sale charges entered add up to ₹19.99 and those recorded without a breakdown to ₹20.00");
        assertRefused(enter(saleId, Map.of("BROKERAGE", 1.0), Map.of("BROKERAGE", 20.0)), "The purchase charges entered add up to ₹1.00");
        assertRefused(enter(saleId, Map.of(), Map.of("BROKERAGES", 20.0)), "BROKERAGES is not a charge code");
        assertRefused(enter(saleId, Map.of(), Map.of("BROKERAGE", 21.0, "GST", -1.0)), "The amount of GST must be nil or more");
    }

    @Test
    void enter_whenTheExchangeIsNotRecorded_asksForStt() {
        // Given
        String saleId = oldSale(5, 15);
        tradeOutcomeRepository.saveAll(tradeOutcomeRepository.findAll().stream().peek(row -> row.setSellExchangeName(null)).toList());

        // When / Then
        assertRefused(enter(saleId, Map.of(), Map.of("BROKERAGE", 20.0)), "The exchange or segment of the sale is not recorded");
        assertThat(enter(saleId, Map.of(), Map.of("BROKERAGE", 19.0, "STT", 1.0)).getStatusCode().value()).isEqualTo(200);
    }

    @Test
    void enter_whenTheChargeEnginePricedTheSale_refuses() {
        // Given
        String saleId = sale();

        // When / Then
        assertRefused(enter(saleId, Map.of(), Map.of("BROKERAGE", 20.0)), "is priced by its broker's rate card");
    }

    @Test
    void enter_whenTheSaleIsAnothers_refuses() {
        // Given
        String saleId = oldSale(5, 15);

        // When
        ResponseEntity<String> answer = call(HttpMethod.POST, path(saleId), generateToken("another@example.com"),
                Map.of("sellCharges", Map.of("BROKERAGE", 20.0), "reason", "W-644 test"));

        // Then
        assertRefused(answer, "No sale " + saleId + " of yours");
    }

    @Test
    void enter_whenTheEntryIsRefused_givesTheReasonAsACode() {
        // Given -- ₹20.00 of the sale's charges and nothing of the purchase's
        String saleId = oldSale(5, 15);
        tradeOutcomeRepository.saveAll(tradeOutcomeRepository.findAll().stream().peek(row -> row.setSellExchangeName(null)).toList());

        // When / Then
        JsonNode short1 = refusal(enter(saleId, Map.of(), Map.of("BROKERAGE", 18.99, "STT", 1.0)));
        assertThat(short1.get("reason").asString()).isEqualTo("DOES_NOT_ADD_UP");
        assertThat(short1.get("side").asString()).isEqualTo("SELL");
        assertThat(short1.get("enteredRupees").decimalValue()).isEqualByComparingTo("19.99");
        assertThat(short1.get("recordedRupees").decimalValue()).isEqualByComparingTo("20.00");
        JsonNode bought = refusal(enter(saleId, Map.of("BROKERAGE", 1.0), Map.of("BROKERAGE", 19.0, "STT", 1.0)));
        assertThat(bought.get("reason").asString()).isEqualTo("DOES_NOT_ADD_UP");
        assertThat(bought.get("side").asString()).isEqualTo("BUY");
        assertCode(enter(saleId, Map.of(), Map.of("BROKERAGES", 20.0)), "CODE_NOT_KNOWN", "BROKERAGES");
        assertCode(enter(saleId, Map.of(), Map.of("BROKERAGE", 21.0, "GST", -1.0)), "AMOUNT_NOT_IN_PAISE", "GST");
        assertCode(enter(saleId, Map.of(), Map.of("BROKERAGE", 20.0)), "STT_NEEDED", "STT");
        assertThat(refusal(enter("no-such-sale", Map.of(), Map.of("BROKERAGE", 20.0))).get("reason").asString()).isEqualTo("SALE_NOT_ON_FILE");
    }

    @Test
    void enter_whenNothingIsLeftToBreakDown_givesTheReasonAsACode() {
        // Given
        String saleId = sale();

        // When / Then -- first priced by the rate card, then an old sale that bore no charge
        assertThat(refusal(enter(saleId, Map.of(), Map.of("BROKERAGE", 20.0))).get("reason").asString()).isEqualTo("PRICED_BY_RATE_CARD");
        withoutBreakdown(0, 0);
        assertThat(refusal(enter(saleId, Map.of(), Map.of("BROKERAGE", 20.0))).get("reason").asString()).isEqualTo("NOTHING_TO_BREAK_DOWN");
    }

    private JsonNode refusal(ResponseEntity<String> answer) {
        assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(400);
        return json(answer).get("refusal");
    }

    private void assertCode(ResponseEntity<String> answer, String reason, String chargeCode) {
        JsonNode refusal = refusal(answer);
        assertThat(refusal.get("reason").asString()).isEqualTo(reason);
        assertThat(refusal.get("side").asString()).isEqualTo("SELL");
        assertThat(refusal.get("chargeCode").asString()).isEqualTo(chargeCode);
    }

    /** A sale of 40 from lots of 10 and 30, as the first trade flow left it: a total on each row and no breakdown. */
    private String oldSale(double onTheLotOfTen, double onTheLotOfThirty) {
        String saleId = sale();
        withoutBreakdown(onTheLotOfTen, onTheLotOfThirty);
        return saleId;
    }

    private void withoutBreakdown(double onTheLotOfTen, double onTheLotOfThirty) {
        transactionRepository.saveAll(transactionRepository.findAll().stream().peek(trade -> trade.setTradeFlow(null)).toList());
        tradeOutcomeRepository.saveAll(tradeOutcomeRepository.findAll().stream().peek(row -> {
            row.setBuyBrokerCharges(0);
            row.setBuyChargeBreakup(new HashMap<>());
            row.setSellBrokerCharges(row.getSellQuantity() == 10 ? onTheLotOfTen : onTheLotOfThirty);
            row.setSellChargeBreakup(new HashMap<>());
        }).toList());
    }

    private String sale() {
        List.of(trade("INFY", "DELIVERY", "BUY", 10, 1000, "2024-01-10"), trade("INFY", "DELIVERY", "BUY", 30, 1000, "2024-01-11"),
                trade("INFY", "DELIVERY", "SELL", 40, 1200, "2025-06-02")).forEach(trade -> {
                    ResponseEntity<String> recorded = tradeV2(trade);
                    assertThat(recorded.getStatusCode().value()).as(recorded.getBody()).isEqualTo(200);
                });
        return tradeOutcomeRepository.findAll().getFirst().getSourceSellTransactionId();
    }

    private ResponseEntity<String> enter(String saleId, Map<String, Double> buyCharges, Map<String, Double> sellCharges) {
        return call(HttpMethod.POST, path(saleId), generateToken(EMAIL),
                Map.of("buyCharges", buyCharges, "sellCharges", sellCharges, "reason", "W-644 test"));
    }

    private static String path(String saleId) {
        return "/api/v1/me/portfolio/transactions/" + saleId + "/charges-by-code";
    }

    private void assertRefused(ResponseEntity<String> answer, String detail) {
        assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(400);
        assertThat(json(answer).get("detail").asString()).contains(detail);
        assertThat(tradeAmendmentRepository.findAll()).isEmpty();
    }

    private TradeOutcomeEntity rowOf(double quantity) {
        return tradeOutcomeRepository.findAll().stream().filter(row -> row.getSellQuantity() == quantity).findFirst().orElseThrow();
    }

    private static double total(Map<String, Double> breakup) {
        return breakup.values().stream().mapToDouble(Double::doubleValue).sum();
    }
}
