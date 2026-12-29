package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsSummary;
import com.thiru.wealthlens.portfolio.profitloss.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

/** The evidence survives a second partial sale and is private to the holder's login. */
class ShareEvidenceIntegrationTest extends AbstractChargeAuditIntegrationTest {

    @Autowired
    private CapitalGainsSummaryService summaries;

    @Test
    void migration_whenV86IsApplied_keepsAllThreeEvidenceColumnsOptional() {
        // Given
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);

        // When
        List<Map<String, Object>> columns = jdbc.queryForList("""
                SELECT table_name, column_name, data_type, is_nullable FROM information_schema.columns
                WHERE table_schema = 'portfolio' AND (table_name, column_name) IN (
                  ('transactions', 'share_evidence_json'), ('security_movements', 'share_evidence_json'),
                  ('trade_outcomes', 'source_buy_entry_id'))
                ORDER BY table_name
                """);

        // Then
        assertThat(columns).hasSize(3).allSatisfy(column ->
                assertThat(column).containsEntry("data_type", "text").containsEntry("is_nullable", "YES"));
    }

    @Test
    void record_whenAPurchaseIsSoldTwice_sharesTheChoiceAndRestrictsTheOfferToOneSale() {
        // Given
        registerIsins("INFY");
        recordTrades();
        TradeOutcomeEntity sale = tradeOutcomeRepository.findAll().getFirst();
        TradeHolder holder = new TradeHolder(sale.getAccountHolderId());
        CapitalGainsSummary before = summaries.summaryFor(EMAIL, "2025-2026", holder);
        String buy = sale.getSourceBuyEntryId();
        assertThat(buy).isNotBlank();
        Map<String, Object> cost = Map.of("acquisition", Map.of("acquiredOn", "2000-05-01", "choice", "ACTUAL_COST"));
        String day = sale.getSellDate().toString();
        Map<String, Object> offer = Map.of("offer", Map.of("transferredOn", day, "listedOn", "2025-07-01",
                "listingExchange", "NSE", "valuedOn", day, "valuePerUnitRupees", 1000));

        // When
        assertThat(put("another@example.com", buy, cost).getStatusCode().value()).isEqualTo(400);
        assertThat(put(EMAIL, buy, offer).getStatusCode().value()).isEqualTo(400);
        assertThat(put(EMAIL, buy, cost).getStatusCode().value()).isEqualTo(200);
        assertThat(put(EMAIL, sale.getSourceSellTransactionId(), offer).getStatusCode().value()).isEqualTo(200);
        CapitalGainsSummary after = summaries.summaryFor(EMAIL, "2025-2026", holder);

        // Then
        assertThat(after.portfolioComputationRef()).isNotEqualTo(before.portfolioComputationRef());
        assertThat(after.valuationsByBucket().values()).hasSize(2).allMatch(value -> value.choice().isPresent())
                .filteredOn(value -> value.offer().isPresent()).hasSize(1);
        assertThat(put(EMAIL, buy, cost).getStatusCode().value()).isEqualTo(200);
        assertThat(summaries.summaryFor(EMAIL, "2025-2026", holder).portfolioComputationRef()).isEqualTo(after.portfolioComputationRef());
    }

    @Test
    void record_whenAGiftMovesBrokerAndSalesReplay_keepsTheOriginalReceipt() {
        // Given
        registerIsins("INFY");
        Map<String, Object> gift = new HashMap<>(Map.of("brokerName", "ZERODHA", "assetType", "EQUITY", "stockCode", "INFY",
                "stockName", "INFY", "isin", isinFor("INFY"), "direction", "CREDIT", "reasonCode", "GIFT",
                "quantity", 10, "movementDate", "2015-07-10", "unitCost", 100));
        gift.put("previousOwnerAcquisitionDate", "2015-06-10");
        gift.put("previousOwnerAcquisition", "ALLOTMENT");
        ResponseEntity<String> credit = call(HttpMethod.POST, "/api/v1/me/portfolio/movements", generateToken(EMAIL), gift);
        assertThat(credit.getStatusCode().is2xxSuccessful()).as(credit.getBody()).isTrue();
        String id = json(credit).get("id").asString();
        Map<String, Object> evidence = Map.of("acquisition", Map.of("acquiredOn", "2015-06-10",
                "receivedOn", "2015-07-10", "taxedOnReceipt", false, "choice", "ACTUAL_COST"));
        assertThat(put(EMAIL, id, Map.of("acquisition", Map.of("acquiredOn", "2015-06-10",
                "receivedOn", "2015-07-10", "taxedOnReceipt", true, "choice", "ACTUAL_COST"))).getStatusCode().value()).isEqualTo(400);
        assertThat(refusal(id, Map.of("acquisition", Map.of("acquiredOn", "2015-06-10",
                "receivedOn", "2015-07-11", "taxedOnReceipt", false, "choice", "ACTUAL_COST")))).isEqualTo("RECEIPT_DIFFERS_FROM_GIFT");
        assertThat(refusal(id, Map.of("acquisition", Map.of("acquiredOn", "2015-06-11",
                "receivedOn", "2015-07-10", "taxedOnReceipt", false, "choice", "ACTUAL_COST")))).isEqualTo("HISTORY_DIFFERS_FROM_CREDIT");
        assertThat(put(EMAIL, id, evidence).getStatusCode().value()).isEqualTo(200);

        // When
        ResponseEntity<String> moved = call(HttpMethod.POST, "/api/v1/me/portfolio/custody-transfers", generateToken(EMAIL),
                Map.of("fromBroker", "ZERODHA", "toBroker", "UPSTOX", "assetType", "EQUITY", "stockCode", "INFY",
                        "stockName", "INFY", "isin", isinFor("INFY"), "quantity", 4, "transferDate", "2025-02-01", "dpCharge", 0));
        assertThat(moved.getStatusCode().value()).as(moved.getBody()).isEqualTo(201);
        sellOrBuyAtDestination("SELL", "2025-06-02");
        sellOrBuyAtDestination("BUY", "2025-05-01");

        // Then
        TradeOutcomeEntity sale = tradeOutcomeRepository.findAll().getFirst();
        TradeHolder holder = new TradeHolder(sale.getAccountHolderId());
        CapitalGainsSummary summary = summaries.summaryFor(EMAIL, "2025-2026", holder);
        assertThat(summary.valuationsByBucket().get(0).choice().orElseThrow().receivedOn().orElseThrow())
                .isEqualTo(java.time.LocalDate.of(2015, 7, 10));
    }

    @Test
    void record_whenTheSalesWereStoredBeforeV86_namesTheirPurchaseAndUsesTheChoice() {
        // Given — 10 bought, sold 4 and 6; rows stored before V86 name no purchase
        registerIsins("INFY");
        recordTrades();
        String buy = tradeOutcomeRepository.findAll().getFirst().getSourceBuyEntryId();
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        jdbc.update("UPDATE portfolio.trade_outcomes SET source_buy_entry_id = NULL");
        List<Double> gains = tradeOutcomeRepository.findAll().stream().map(TradeOutcomeEntity::getNetProfit).sorted().toList();

        // When
        ResponseEntity<String> answer = put(EMAIL, buy, Map.of("acquisition", Map.of("acquiredOn", "2000-05-01", "choice", "ACTUAL_COST")));

        // Then
        assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(200);
        assertThat(json(answer).get("acquisition").get("choice").asString()).isEqualTo("ACTUAL_COST");
        assertThat(json(answer).get("salesNotTraced").size()).isZero();
        List<TradeOutcomeEntity> sales = tradeOutcomeRepository.findAll();
        assertThat(sales).hasSize(2).allMatch(sale -> buy.equals(sale.getSourceBuyEntryId()));
        assertThat(sales.stream().map(TradeOutcomeEntity::getNetProfit).sorted().toList()).isEqualTo(gains);
        CapitalGainsSummary summary = summaries.summaryFor(EMAIL, "2025-2026", new TradeHolder(sales.getFirst().getAccountHolderId()));
        assertThat(summary.valuationsByBucket().values()).hasSize(2).allMatch(value -> value.choice().isPresent());
    }

    @Test
    void record_whenAnOlderSaleDoesNotMatchItsReplay_leavesItAndNamesIt() {
        // Given — the sale of 4 on 2 June 2025 is stored at a purchase price the trades do not give
        registerIsins("INFY");
        recordTrades();
        String buy = tradeOutcomeRepository.findAll().getFirst().getSourceBuyEntryId();
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        jdbc.update("UPDATE portfolio.trade_outcomes SET source_buy_entry_id = NULL");
        jdbc.update("UPDATE portfolio.trade_outcomes SET original_buy_price = 900 WHERE sell_quantity = 4");

        // When
        ResponseEntity<String> answer = put(EMAIL, buy, Map.of("acquisition", Map.of("acquiredOn", "2000-05-01", "choice", "ACTUAL_COST")));

        // Then
        assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(200);
        assertThat(json(answer).get("salesNotTraced").size()).isEqualTo(1);
        assertThat(json(answer).get("salesNotTraced").get(0).get("soldOn").asString()).isEqualTo("2025-06-02");
        assertThat(tradeOutcomeRepository.findAll()).filteredOn(sale -> sale.getSourceBuyEntryId() == null).singleElement()
                .satisfies(sale -> assertThat(sale.getSellQuantity()).isEqualTo(4.0));
    }

    /** Bought 10 on 1 May 2000 and sold at 1,200 on 2 and 3 June 2025; the share is listed on 1 July 2025. */
    @Test
    void record_whenTheHistoryDoesNotFit_givesTheReasonAsACode() {
        // Given
        registerIsins("INFY");
        recordTrades();
        TradeOutcomeEntity sold = tradeOutcomeRepository.findAll().getFirst();
        String buy = sold.getSourceBuyEntryId();
        String sale = sold.getSourceSellTransactionId();
        String day = sold.getSellDate().toString();

        // When / Then — what the entry says otherwise
        assertThat(refusal("no-such-entry", history(Map.of()))).isEqualTo("NOT_ON_FILE");
        assertThat(refusal(buy, history(Map.of("acquiredOn", "2000-05-02")))).isEqualTo("HISTORY_DIFFERS_FROM_PURCHASE");
        assertThat(refusal(buy, offer(day, day, 1000))).isEqualTo("OFFER_DIFFERS_FROM_SALE");
        assertThat(refusal(sale, offer(day, day, 1201))).isEqualTo("VALUE_ABOVE_SALE_PRICE");

        // When / Then — what the body says against itself
        assertThat(refusal(buy, Map.of())).isEqualTo("OFFER_OR_HISTORY");
        assertThat(refusal(sale, offer(day, "2025-06-10", 1000))).isEqualTo("OFFER_DAYS_DO_NOT_FIT");
        assertThat(refusal(buy, history(Map.of("choice", "FAIR_MARKET_VALUE")))).isEqualTo("VALUE_DOES_NOT_FIT_CHOICE");
        assertThat(refusal(buy, history(Map.of("receivedOn", "2001-05-01")))).isEqualTo("RECEIPT_FACTS_MISSING");
        assertThat(refusal(buy, history(Map.of("receivedOn", "2001-05-01", "taxedOnReceipt", true)))).isEqualTo("TAXED_ON_RECEIPT");
        assertThat(refusal(buy, history(Map.of("receivedOn", "2000-04-30", "taxedOnReceipt", false)))).isEqualTo("RECEIVED_BEFORE_ACQUIRED");
    }

    private static Map<String, Object> offer(String transferredOn, String valuedOn, int value) {
        return Map.of("offer", Map.of("transferredOn", transferredOn, "listedOn", "2025-07-01", "listingExchange", "NSE", "valuedOn", valuedOn,
                "valuePerUnitRupees", value));
    }

    private static Map<String, Object> history(Map<String, Object> changes) {
        Map<String, Object> acquisition = new HashMap<>(Map.of("acquiredOn", "2000-05-01", "choice", "ACTUAL_COST"));
        acquisition.putAll(changes);
        return Map.of("acquisition", acquisition);
    }

    private String refusal(String id, Map<String, Object> body) {
        ResponseEntity<String> refused = put(EMAIL, id, body);
        assertThat(refused.getStatusCode().value()).as(refused.getBody()).isEqualTo(400);
        return json(refused).at("/refusal/reason").asString();
    }

    private void sellOrBuyAtDestination(String side, String day) {
        Map<String, Object> request = trade("INFY", "DELIVERY", side, 4, 150, day);
        request.put("brokerName", "UPSTOX");
        ResponseEntity<String> result = tradeV2(request);
        assertThat(result.getStatusCode().value()).as(result.getBody()).isEqualTo(200);
    }

    private void recordTrades() {
        for (var trade : List.of(trade("INFY", "DELIVERY", "BUY", 10, 1000, "2000-05-01"),
                trade("INFY", "DELIVERY", "SELL", 4, 1200, "2025-06-02"),
                trade("INFY", "DELIVERY", "SELL", 6, 1200, "2025-06-03"))) {
            ResponseEntity<String> result = tradeV2(trade);
            assertThat(result.getStatusCode().value()).as(result.getBody()).isEqualTo(200);
        }
    }

    private ResponseEntity<String> put(String email, String id, Map<String, Object> body) {
        return call(HttpMethod.PUT, "/api/v1/me/portfolio/holding-entries/" + id + "/share-evidence", generateToken(email), body);
    }
}
