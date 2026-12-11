package com.thiru.wealthlens.portfolio.service.rebuild;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.brokercharges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.brokercharges.entity.ChargeLine;
import com.thiru.wealthlens.brokercharges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Expected figures worked by hand in plans/W-540d1.md (Numbers): each row's buy value is price × quantity plus its share of the
 * buy charge; its sell value is price × quantity less its share of the sell charge.
 */
class HoldingReplayTest {

    private static final LocalDate APR_1 = LocalDate.of(2024, 4, 1);
    private static final LocalDate APR_2 = LocalDate.of(2024, 4, 2);
    private static final LocalDate APR_3 = LocalDate.of(2024, 4, 3);
    private static final LocalDate APR_5 = LocalDate.of(2024, 4, 5);

    @Test
    void replay_whenTwoBuysAndTwoSales_givesTheHandWorkedRows() {
        // Given
        TransactionEntity buyA = trade("buy-a", TransactionType.BUY, 10, 100, APR_1, TradeSegment.DELIVERY);
        TransactionEntity buyB = trade("buy-b", TransactionType.BUY, 5, 120, APR_2, TradeSegment.DELIVERY);
        TransactionEntity sellOne = trade("sell-1", TransactionType.SELL, 12, 130, APR_3, TradeSegment.DELIVERY);
        TransactionEntity sellTwo = trade("sell-2", TransactionType.SELL, 3, 110, APR_5, TradeSegment.DELIVERY);
        HoldingEntries entries = new HoldingEntries(List.of(buyA, buyB, sellOne, sellTwo), Map.of(
                "buy-a", charge("buy-a", "BROKERAGE", 10.00),
                "buy-b", charge("buy-b", "BROKERAGE", 6.00),
                "sell-1", charge("sell-1", "STT", 15.60)));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        List<TradeOutcomeContext> first = replayed.rowsBySale().get("sell-1");
        assertEquals(2, first.size());
        assertRow(first.get(0), 10, 10.00, 13.00, 1010.00, 1287.00, 277.00);
        assertRow(first.get(1), 2, 2.40, 2.60, 242.40, 257.40, 15.00);
        List<TradeOutcomeContext> second = replayed.rowsBySale().get("sell-2");
        assertEquals(1, second.size());
        assertRow(second.getFirst(), 3, 3.60, 0.00, 363.60, 330.00, -33.60);
        assertTrue(replayed.lots().stream().allMatch(lot -> lot.getQuantity() == 0.0), "every lot sold out");
        assertTrue(replayed.refusedSales().isEmpty());
    }

    @Test
    void replay_whenASaleExceedsWhatIsHeldOnItsDay_refusesItAndLeavesTheLots() {
        // Given: 10 + 5 = 15 held on 2 Apr
        HoldingEntries entries = new HoldingEntries(List.of(
                trade("buy-a", TransactionType.BUY, 10, 100, APR_1, TradeSegment.DELIVERY),
                trade("buy-b", TransactionType.BUY, 5, 120, APR_2, TradeSegment.DELIVERY),
                trade("sell-1", TransactionType.SELL, 16, 130, APR_2, TradeSegment.DELIVERY)), Map.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        assertTrue(replayed.refusedSales().containsKey("sell-1"));
        assertTrue(replayed.rowsBySale().isEmpty());
        assertEquals(List.of(10.0, 5.0), replayed.lots().stream().map(AssetEntity::getQuantity).toList());
    }

    @Test
    void replay_whenTheOnlyLotIsBoughtAfterTheSale_refusesTheSale() {
        // Given
        HoldingEntries entries = new HoldingEntries(List.of(
                trade("sell-1", TransactionType.SELL, 1, 130, APR_2, TradeSegment.DELIVERY),
                trade("buy-a", TransactionType.BUY, 10, 100, APR_3, TradeSegment.DELIVERY)), Map.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        assertTrue(replayed.refusedSales().containsKey("sell-1"));
    }

    @Test
    void replay_whenTheSaleIsIntraday_takesNoDeliveryLot() {
        // Given
        HoldingEntries entries = new HoldingEntries(List.of(
                trade("buy-a", TransactionType.BUY, 10, 100, APR_1, TradeSegment.DELIVERY),
                trade("sell-1", TransactionType.SELL, 5, 130, APR_1, TradeSegment.INTRADAY)), Map.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        assertTrue(replayed.refusedSales().containsKey("sell-1"));
        assertMoney(10.0, replayed.lots().getFirst().getQuantity());
    }

    @Test
    void replay_whenTheBuyHasNoRecordedCharge_theLotCostsTheChargeEntered() {
        // Given
        TransactionEntity buy = trade("buy-a", TransactionType.BUY, 10, 100, APR_1, TradeSegment.DELIVERY);
        buy.setBrokerCharges(7.00);

        // When
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(List.of(buy), Map.of()));

        // Then
        assertMoney(7.00, replayed.lots().getFirst().getBrokerCharges());
        assertEquals("buy-a", replayed.lots().getFirst().getId());
    }

    private static void assertRow(TradeOutcomeContext row, double quantity, double buyCharge, double sellCharge, double buyValue,
                                  double sellValue, double net) {
        assertMoney("quantity", quantity, row.getSellQuantity());
        assertMoney("buy charge", buyCharge, row.getBuyBrokerCharges());
        assertMoney("sell charge", sellCharge, row.getSellBrokerCharges());
        assertMoney("buy value", buyValue, row.getTotalBuyValue());
        assertMoney("sell value", sellValue, row.getTotalSellValue());
        assertMoney("net", net, row.getNetProfit());
    }

    private static TransactionEntity trade(String id, TransactionType side, double quantity, double price, LocalDate date,
                                           TradeSegment segment) {
        TransactionEntity trade = new TransactionEntity();
        trade.setId(id);
        trade.setEmail("replay@example.com");
        trade.setStockCode("INFY");
        trade.setBrokerName(BrokerName.ZERODHA);
        trade.setAccountHolderId("holder-1");
        trade.setTransactionType(side);
        trade.setQuantity(quantity);
        trade.setPrice(price);
        trade.setTransactionDate(date);
        trade.setSegment(segment);
        return trade;
    }

    private static UserChargeEntity charge(String transactionId, String code, double amount) {
        ChargeLine line = new ChargeLine();
        line.setCode(code);
        line.setAmount(amount);
        UserChargeEntity charge = new UserChargeEntity();
        charge.setTransactionId(transactionId);
        charge.setResolution(ChargeResolution.RESOLVED);
        charge.setLines(List.of(line));
        Map<String, Double> byCode = new LinkedHashMap<>();
        byCode.put(code, amount);
        charge.setAmountByCode(byCode);
        charge.setTotalCharges(amount);
        return charge;
    }
}
