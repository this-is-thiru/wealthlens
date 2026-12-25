package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.testsupport.MoneyAssert;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

/**
 * A sale takes only lots of its own segment, in V1 and V2, and one date's lots in the order they were made (W-385b). The scenario is
 * W-385 (2)'s, from D-911's build: delivery 10 and intraday 5 bought one day, an intraday sale of 5.
 */
class SegmentSaleIntegrationTest extends AbstractChargeAuditIntegrationTest {

    private static final String DAY = "2025-06-10";

    /** The codes these tests trade, so each trade carries an ISIN (W-522). */
    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("INFY", "HDFCBANK");
    }

    private List<AssetEntity> lotsOf(String stockCode) {
        return portfolioRepository.findAll().stream()
                .filter(lot -> EMAIL.equals(lot.getEmail()) && stockCode.equals(lot.getStockCode()))
                .sorted(Comparator.comparing(AssetEntity::getPrice))
                .toList();
    }

    private void intradaySaleTakesOnlyIntradayLots(String stockCode, Function<Map<String, Object>, ResponseEntity<String>> flow) {
        // Given
        assertEquals(200, flow.apply(trade(stockCode, "DELIVERY", "BUY", 10, 1000, DAY)).getStatusCode().value());
        assertEquals(200, flow.apply(trade(stockCode, "INTRADAY", "BUY", 5, 1010, DAY)).getStatusCode().value());

        // When
        ResponseEntity<String> sold = flow.apply(trade(stockCode, "INTRADAY", "SELL", 5, 1020, DAY));

        // Then -- delivery 10 left, the intraday lot gone; before W-385b the sale took 5 of the delivery lot
        assertEquals(200, sold.getStatusCode().value(), sold.getBody());
        List<AssetEntity> lots = lotsOf(stockCode);
        assertEquals(1, lots.size(), () -> "lots: " + lots);
        assertEquals(TradeSegment.DELIVERY, lots.getFirst().getSegment());
        assertThat(lots.getFirst().getQuantity()).isCloseTo(10.0, within(1e-9));

        // And -- a further intraday sale finds no intraday holding, and says so by segment
        ResponseEntity<String> refused = flow.apply(trade(stockCode, "INTRADAY", "SELL", 1, 1020, DAY));
        assertEquals(400, refused.getStatusCode().value());
        assertTrue(refused.getBody().contains("Not enough INTRADAY holdings of " + stockCode + " to sell: 0 held, 1 sold"),
                refused.getBody());
    }

    @Test
    void sellV2_whenTheSaleIsIntraday_takesOnlyIntradayLots() {
        intradaySaleTakesOnlyIntradayLots("INFY", this::tradeV2);
    }

    @Test
    void sellV2_whenTwoLotsShareADate_takesTheFirstMadeFirst() {
        // Given -- two V2 delivery buys one day: 10 @ 1,000, then 10 @ 1,200
        assertEquals(200, tradeV2(trade("HDFCBANK", "DELIVERY", "BUY", 10, 1000, DAY)).getStatusCode().value());
        assertEquals(200, tradeV2(trade("HDFCBANK", "DELIVERY", "BUY", 10, 1200, DAY)).getStatusCode().value());

        // When
        assertEquals(200, tradeV2(trade("HDFCBANK", "DELIVERY", "SELL", 4, 1300, "2025-06-11")).getStatusCode().value());

        // Then -- the first made (@ 1,000) gave its 4; the second is whole
        List<AssetEntity> lots = lotsOf("HDFCBANK");
        MoneyAssert.assertMoney(1000.0, lots.get(0).getPrice());
        assertThat(lots.get(0).getQuantity()).isCloseTo(6.0, within(1e-9));
        assertThat(lots.get(1).getQuantity()).isCloseTo(10.0, within(1e-9));
    }
}
