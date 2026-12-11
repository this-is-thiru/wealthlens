package com.thiru.wealthlens.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

/**
 * The holding rebuild's dry run (W-540d1a): holdings the trade path made, priced by the shipped cards, replay to exactly what is
 * stored; a stored figure altered by hand is named; a holding a corporate action reached is listed as not replayed.
 */
class HoldingRebuildDryRunIntegrationTest extends AbstractChargeAuditIntegrationTest {

    private static final String DIFFERENCES = "/api/v1/admin/portfolio/users/" + EMAIL + "/holding-rebuild/differences";

    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("INFY", "TCS", "HDFCBANK");
    }

    @Test
    void differences_whenEveryHoldingCameThroughTheTradePath_listsNone() {
        // Given: two buys and a sale on one day, a later buy and sale, an intraday round trip, and a second holder's holding
        record(trade("INFY", "DELIVERY", "BUY", 10, 1000, "2025-06-10"));
        record(trade("INFY", "DELIVERY", "BUY", 5, 1200, "2025-06-10"));
        record(trade("INFY", "DELIVERY", "SELL", 12, 1300, "2025-06-10"));
        record(trade("INFY", "DELIVERY", "BUY", 3, 1100, "2025-06-11"));
        record(trade("INFY", "DELIVERY", "SELL", 4, 1250, "2025-06-12"));
        record(trade("INFY", "INTRADAY", "BUY", 5, 1010, "2025-06-10"));
        record(trade("INFY", "INTRADAY", "SELL", 5, 1020, "2025-06-10"));
        Map<String, Object> spouseBuy = trade("TCS", "DELIVERY", "BUY", 8, 3000, "2025-06-10");
        spouseBuy.put("accountHolderId", holderId(EMAIL, "Spouse"));
        record(spouseBuy);
        Map<String, Object> spouseSale = trade("TCS", "DELIVERY", "SELL", 8, 3100, "2025-06-13");
        spouseSale.put("accountHolderId", holderId(EMAIL, "Spouse"));
        record(spouseSale);

        // When
        JsonNode page = differences();

        // Then
        assertEquals(0, page.get("content").size(), page::toString);
        assertEquals(0, page.get("page").get("totalElements").asInt());
    }

    @Test
    void differences_whenAStoredRowWasAltered_namesTheFieldThatDiffers() {
        // Given
        record(trade("HDFCBANK", "DELIVERY", "BUY", 10, 1000, "2025-06-10"));
        record(trade("HDFCBANK", "DELIVERY", "SELL", 4, 1100, "2025-06-11"));
        TradeOutcomeEntity row = tradeOutcomeRepository.findByEmail(EMAIL).getFirst();
        row.setNetProfit(row.getNetProfit() + 1.00);
        tradeOutcomeRepository.save(row);

        // When
        JsonNode content = differences().get("content");

        // Then
        assertEquals(1, content.size(), content::toString);
        JsonNode difference = content.get(0);
        assertEquals("OUTCOME", difference.get("kind").asString());
        assertEquals("netProfit", difference.get("field").asString());
        assertEquals(row.getSourceSellTransactionId(), difference.get("id").asString());
        assertFalse(difference.get("hasV1OrFlowlessTrade").asBoolean());
    }

    @Test
    void differences_whenTheHoldingHoldsAFlowlessTrade_marksEachDifference() {
        // Given: the buy stored as before trades recorded their flow, and a lot figure altered
        record(trade("HDFCBANK", "DELIVERY", "BUY", 10, 1000, "2025-06-10"));
        TransactionEntity buy = transactionRepository.findByEmail(EMAIL).getFirst();
        buy.setTradeFlow(null);
        transactionRepository.save(buy);
        AssetEntity lot = portfolioRepository.findByEmail(EMAIL).getFirst();
        lot.setQuantity(9.0);
        portfolioRepository.save(lot);

        // When
        JsonNode content = differences().get("content");

        // Then
        assertEquals(1, content.size(), content::toString);
        assertEquals("quantity", content.get(0).get("field").asString());
        assertTrue(content.get(0).get("hasV1OrFlowlessTrade").asBoolean());
    }

    @Test
    void differences_whenACorporateActionReachedTheHolding_listsItAsNotReplayed() {
        // Given
        record(trade("INFY", "DELIVERY", "BUY", 10, 1000, "2025-06-10"));
        AssetEntity lot = portfolioRepository.findByEmail(EMAIL).getFirst();
        lot.setCorporateActionType(CorporateActionType.BONUS);
        portfolioRepository.save(lot);

        // When
        JsonNode content = differences().get("content");

        // Then
        assertEquals(1, content.size(), content::toString);
        assertEquals("NOT_REPLAYED", content.get(0).get("kind").asString());
        assertEquals("INFY", content.get(0).get("stockCode").asString());
    }

    private void record(Map<String, Object> trade) {
        ResponseEntity<String> recorded = tradeV2(trade);
        assertEquals(200, recorded.getStatusCode().value(), recorded.getBody());
    }

    private JsonNode differences() {
        ResponseEntity<String> answered = call(HttpMethod.GET, DIFFERENCES, admin(), null);
        assertEquals(200, answered.getStatusCode().value(), answered.getBody());
        return json(answered);
    }
}
