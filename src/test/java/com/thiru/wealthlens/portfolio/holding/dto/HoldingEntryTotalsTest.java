package com.thiru.wealthlens.portfolio.holding.dto;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingEntry;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class HoldingEntryTotalsTest {

    @Test
    void of_whenTradesFallInTwoQuarters_addsEachSideInAllAndByQuarter() {
        // Given: 10 at 100 with 5 of charges, 4 at 150 with 2, and 1 at 50 on the next quarter's first day
        List<HoldingEntry> entries = List.of(trade(TransactionType.BUY, 10, 100, 5, LocalDate.of(2025, 4, 10)),
                trade(TransactionType.SELL, 4, 150, 2, LocalDate.of(2025, 6, 30)),
                trade(TransactionType.BUY, 1, 50, 0, LocalDate.of(2025, 7, 1)));

        // When
        HoldingEntryTotals totals = HoldingEntryTotals.of(entries);

        // Then: bought 1,000 + 50 = 1,050, sold 600, charges 5 + 2 = 7
        assertTotals(totals.boughtRupees(), totals.soldRupees(), totals.chargesRupees(), 1050, 600, 7);
        assertThat(totals.quarters()).hasSize(2);
        HoldingEntryTotals.QuarterTotals first = totals.quarters().getFirst();
        assertThat(first.from()).isEqualTo(LocalDate.of(2025, 4, 1));
        assertThat(first.to()).isEqualTo(LocalDate.of(2025, 6, 30));
        assertTotals(first.boughtRupees(), first.soldRupees(), first.chargesRupees(), 1000, 600, 7);
        HoldingEntryTotals.QuarterTotals second = totals.quarters().getLast();
        assertThat(second.from()).isEqualTo(LocalDate.of(2025, 7, 1));
        assertThat(second.to()).isEqualTo(LocalDate.of(2025, 9, 30));
        assertTotals(second.boughtRupees(), second.soldRupees(), second.chargesRupees(), 50, 0, 0);
    }

    @Test
    void of_whenSharesCameWithoutATrade_countsTheEntryAndNoMoney() {
        // Given: bonus shares at Zerodha, an allotment at Fyers, and a move from Zerodha to Upstox
        TransactionEntity bonus = row(TransactionType.BUY, 10, 100, 0, LocalDate.of(2025, 1, 5));
        bonus.setCorporateActionType(CorporateActionType.BONUS);
        SecurityMovementEntity allotted = new SecurityMovementEntity();
        allotted.setBrokerName(BrokerName.FYERS);
        allotted.setMovementDate(LocalDate.of(2025, 2, 1));
        CustodyTransferEntity moved = new CustodyTransferEntity();
        moved.setFromBroker(BrokerName.ZERODHA);
        moved.setToBroker(BrokerName.UPSTOX);
        moved.setTransferDate(LocalDate.of(2025, 3, 1));

        // When
        HoldingEntryTotals totals = HoldingEntryTotals.of(List.of(new HoldingEntry.Trade(bonus, Optional.empty()),
                new HoldingEntry.Movement(allotted), new HoldingEntry.Transfer(moved)));

        // Then
        assertThat(totals.entries()).isEqualTo(3);
        assertThat(totals.firstDate()).isEqualTo(LocalDate.of(2025, 1, 5));
        assertThat(totals.lastDate()).isEqualTo(LocalDate.of(2025, 3, 1));
        assertThat(totals.brokers()).containsExactlyInAnyOrder(BrokerName.ZERODHA, BrokerName.FYERS, BrokerName.UPSTOX);
        assertTotals(totals.boughtRupees(), totals.soldRupees(), totals.chargesRupees(), 0, 0, 0);
        assertThat(totals.quarters()).isEmpty();
    }

    @Test
    void of_whenADayHasTwoTrades_addsThemAndGivesEveryDayOldestFirst() {
        // Given: on 30 June 10 at 100 with 5 of charges and 4 sold at 150 with 2, and 1 at 50 on 10 April
        LocalDate june = LocalDate.of(2025, 6, 30);
        LocalDate april = LocalDate.of(2025, 4, 10);

        // When
        List<HoldingEntryTotals.DayTotals> days = HoldingEntryTotals.of(List.of(trade(TransactionType.BUY, 10, 100, 5, june),
                trade(TransactionType.SELL, 4, 150, 2, june), trade(TransactionType.BUY, 1, 50, 0, april))).days();

        // Then
        assertThat(days).extracting(HoldingEntryTotals.DayTotals::date).containsExactly(april, june);
        assertTotals(days.getFirst().boughtRupees(), days.getFirst().soldRupees(), days.getFirst().chargesRupees(), 50, 0, 0);
        assertTotals(days.getLast().boughtRupees(), days.getLast().soldRupees(), days.getLast().chargesRupees(), 1000, 600, 7);
    }

    @Test
    void of_whenThereIsNoEntry_hasNoDates() {
        // When
        HoldingEntryTotals totals = HoldingEntryTotals.of(List.of());

        // Then
        assertThat(totals.entries()).isZero();
        assertThat(totals.firstDate()).isNull();
        assertThat(totals.lastDate()).isNull();
    }

    private static void assertTotals(double bought, double sold, double charges, double wantedBought, double wantedSold,
            double wantedCharges) {
        assertMoney(wantedBought, bought);
        assertMoney(wantedSold, sold);
        assertMoney(wantedCharges, charges);
    }

    private static HoldingEntry trade(TransactionType side, double quantity, double price, double charges, LocalDate date) {
        return new HoldingEntry.Trade(row(side, quantity, price, charges, date), Optional.empty());
    }

    private static TransactionEntity row(TransactionType side, double quantity, double price, double charges, LocalDate date) {
        TransactionEntity row = new TransactionEntity();
        row.setBrokerName(BrokerName.ZERODHA);
        row.setTransactionType(side);
        row.setQuantity(quantity);
        row.setPrice(price);
        row.setBrokerCharges(charges);
        row.setTransactionDate(date);
        return row;
    }
}
