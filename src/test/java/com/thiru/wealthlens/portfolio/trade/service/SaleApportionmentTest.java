package com.thiru.wealthlens.portfolio.trade.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.trade.service.TradeOutcomeRecorder.MatchedLot;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class SaleApportionmentTest {

    @Test
    void match_whenTheSaleSpansTwoLots_takesTheFirstWholeAndPartOfTheSecond() {
        // Given: lots of 10 and 5; a sale of 12 takes all 10, then 2 of 5
        AssetEntity first = lot(10);
        AssetEntity second = lot(5);

        // When
        List<MatchedLot> matched = SaleApportionment.match(List.of(first, second), 12, "sell-1");

        // Then
        assertEquals(2, matched.size());
        assertSame(first, matched.get(0).asset());
        assertMoney(10, matched.get(0).quantity());
        assertMoney(10, matched.get(0).originalQuantity());
        assertMoney(2, matched.get(1).quantity());
        assertMoney(5, matched.get(1).originalQuantity());
        assertMoney(0, first.getQuantity());
        assertMoney(3, second.getQuantity());
        assertEquals(List.of("sell-1"), second.getSellTransactionIds());
    }

    @Test
    void match_whenTheSaleEndsInsideTheFirstLot_leavesTheSecondUntouched() {
        // Given
        AssetEntity first = lot(10);
        AssetEntity second = lot(5);

        // When
        List<MatchedLot> matched = SaleApportionment.match(List.of(first, second), 4, "sell-1");

        // Then
        assertEquals(1, matched.size());
        assertMoney(6, first.getQuantity());
        assertMoney(5, second.getQuantity());
        assertEquals(List.of(), second.getSellTransactionIds());
    }

    private static AssetEntity lot(double quantity) {
        AssetEntity lot = new AssetEntity();
        lot.setQuantity(quantity);
        lot.setTransactionDate(LocalDate.of(2024, 4, 1));
        return lot;
    }
}
