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
