package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingEntry;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What a list of holding entries adds up to (W-715). Bought and sold are price times quantity, before charges, of the trades that moved
 * money: shares of a bonus or a demerger cost nothing new, and what was paid for an allotment, a gift or an opening is no trade.
 *
 * @param entries how many entries there are, of every kind
 * @param firstDate the earliest entry's day, absent when there is none
 * @param brokers every broker an entry names
 * @param quarters by three months from January, April, July and October, oldest first; one with no such trade is left out
 * @param days the same by day, for the money put in as it grew; a day with no such trade is left out (W-833)
 */
public record HoldingEntryTotals(int entries, LocalDate firstDate, LocalDate lastDate, List<BrokerName> brokers, double boughtRupees,
        double soldRupees, double chargesRupees, List<QuarterTotals> quarters, List<DayTotals> days) {

    /** @param from the quarter's first day, {@code to} its last */
    public record QuarterTotals(LocalDate from, LocalDate to, double boughtRupees, double soldRupees, double chargesRupees) {
    }

    public record DayTotals(LocalDate date, double boughtRupees, double soldRupees, double chargesRupees) {
    }

    public static HoldingEntryTotals of(List<HoldingEntry> entries) {
        List<LocalDate> dates = entries.stream().map(HoldingEntry::date).filter(Objects::nonNull).sorted().toList();
        List<HoldingEntry.Trade> trades = entries.stream().filter(HoldingEntry.Trade.class::isInstance).map(HoldingEntry.Trade.class::cast)
                .filter(trade -> trade.cash() instanceof HoldingEntry.Cash.Flow).toList();
        Map<LocalDate, List<HoldingEntry.Trade>> byQuarter = trades.stream()
                .collect(Collectors.groupingBy(trade -> quarterOf(trade.date()), TreeMap::new, Collectors.toList()));
        return new HoldingEntryTotals(entries.size(), dates.isEmpty() ? null : dates.getFirst(), dates.isEmpty() ? null : dates.getLast(),
                entries.stream().flatMap(HoldingEntryTotals::brokersOf).filter(Objects::nonNull).distinct().sorted().toList(),
                value(trades, TransactionType.BUY), value(trades, TransactionType.SELL), sum(trades, HoldingEntry.Trade::charges),
                byQuarter.entrySet().stream().map(quarter -> new QuarterTotals(quarter.getKey(), quarter.getKey().plusMonths(3).minusDays(1),
                        value(quarter.getValue(), TransactionType.BUY), value(quarter.getValue(), TransactionType.SELL),
                        sum(quarter.getValue(), HoldingEntry.Trade::charges))).toList(), daysOf(trades));
    }

    private static List<DayTotals> daysOf(List<HoldingEntry.Trade> trades) {
        return trades.stream().collect(Collectors.groupingBy(HoldingEntry.Trade::date, TreeMap::new, Collectors.toList())).entrySet().stream()
                .map(day -> new DayTotals(day.getKey(), value(day.getValue(), TransactionType.BUY), value(day.getValue(), TransactionType.SELL),
                        sum(day.getValue(), HoldingEntry.Trade::charges))).toList();
    }

    private static LocalDate quarterOf(LocalDate date) {
        return LocalDate.of(date.getYear(), date.getMonth().firstMonthOfQuarter(), 1);
    }

    private static Stream<BrokerName> brokersOf(HoldingEntry entry) {
        return switch (entry) {
            case HoldingEntry.Trade(var row, _) -> Stream.of(row.getBrokerName());
            case HoldingEntry.Movement(var row) -> Stream.of(row.getBrokerName());
            case HoldingEntry.Transfer(var row) -> Stream.of(row.getFromBroker(), row.getToBroker());
        };
    }

    private static double value(Collection<HoldingEntry.Trade> trades, TransactionType side) {
        return sum(trades.stream().filter(trade -> trade.row().getTransactionType() == side).toList(),
                trade -> trade.row().getPrice() * trade.row().getQuantity());
    }

    private static double sum(Collection<HoldingEntry.Trade> trades, ToDoubleFunction<HoldingEntry.Trade> amount) {
        return TMoney.sum(trades.stream().map(trade -> TMoney.scale(amount.applyAsDouble(trade))).toList());
    }
}
