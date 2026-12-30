package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.profitloss.dto.SideCharges;
import com.thiru.wealthlens.portfolio.profitloss.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.trade.dto.IntradayChargesRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.IntradayDayProfit;
import com.thiru.wealthlens.portfolio.trade.dto.IntradayTradeDay;
import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import com.thiru.wealthlens.shared.util.money.TMoney;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.modulith.NamedInterface;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publishes one holder's intraday trades of a financial year, a day at a time, for the tax side (W-615, D-1553). An intraday trade
 * makes no lot and no trade outcome, so {@link CapitalGainsSummaryService} never shows it; without this it would leave the year
 * without a word.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@NamedInterface(name = "gains", propagate = false)
public class IntradayTradesService {

    private final TransactionRepository transactionRepository;
    private final UserChargeService userChargeService;
    private final InstrumentService instrumentService;

    /**
     * Each stock's intraday trades by broker and day, oldest first; empty when the year has none.
     *
     * @param financialYear the year as {@link FinancialYear#label()} writes it, such as {@code 2026-2027}
     * @throws IllegalArgumentException if the year is malformed, or a trade's charges could not be fully priced
     */
    public List<IntradayTradeDay> tradesFor(String email, String financialYear, TradeHolder holder) {
        FinancialYear year = FinancialYear.parse(financialYear);
        List<TransactionEntity> trades = transactionRepository.findIntradayTrades(email, holder.accountHolderId(),
                year.startsOn(), year.endsOn());
        Map<String, UserChargeEntity> charges = userChargeService.findForTransactions(email,
                trades.stream().map(TransactionEntity::getId).toList());
        requirePriced(trades, charges);
        return trades.stream()
                .collect(Collectors.groupingBy(DayKey::of, LinkedHashMap::new, Collectors.toList()))
                .entrySet().stream()
                .map(day -> dayOf(day.getKey(), day.getValue(), charges))
                .toList();
    }

    /**
     * The profit of the day each intraday trade of {@code trades} belongs to, by the trade's id: sales less purchases less charges, to
     * the paisa (W-617). A trade no card priced bears the charge entered for it, as a delivery buy does. A day whose bought and sold
     * quantities differ has no entry: what is not squared off is neither a profit nor a loss.
     */
    public Map<String, Double> dayProfits(String email, List<TransactionEntity> trades) {
        List<TransactionEntity> intraday = trades.stream().filter(trade -> trade.getTradeNature() == TradeNature.INTRADAY).toList();
        if (intraday.isEmpty()) {
            return Map.of();
        }
        Map<DayKey, List<TransactionEntity>> days = liveTradesAround(email, intraday).stream()
                .collect(Collectors.groupingBy(DayKey::of));
        Map<String, UserChargeEntity> charges = userChargeService.findForTransactions(email,
                days.values().stream().flatMap(List::stream).map(TransactionEntity::getId).toList());
        Map<String, Double> profits = new HashMap<>();
        for (TransactionEntity trade : intraday) {
            profitOf(days.getOrDefault(DayKey.of(trade), List.of()), charges).ifPresent(profit -> profits.put(trade.getId(), profit));
        }
        return profits;
    }

    /** Each day of the intraday trades among {@code trades}, which hold every live trade of the days they touch (W-838). */
    public List<IntradayDayProfit> daysOf(String email, List<TransactionEntity> trades) {
        List<TransactionEntity> intraday = trades.stream().filter(trade -> trade.getTradeNature() == TradeNature.INTRADAY).toList();
        if (intraday.isEmpty()) {
            return List.of();
        }
        Map<String, UserChargeEntity> charges = userChargeService.findForTransactions(email,
                intraday.stream().map(TransactionEntity::getId).toList());
        return intraday.stream().collect(Collectors.groupingBy(DayKey::of)).entrySet().stream()
                .map(day -> new IntradayDayProfit(day.getKey().stockCode(), valueOf(day.getValue().stream()
                        .filter(trade -> trade.getTransactionType() == TransactionType.SELL).toList()), profitOf(day.getValue(), charges)))
                .toList();
    }

    /** Sales less purchases less charges; empty for a day that is not squared off. */
    private static Optional<Double> profitOf(List<TransactionEntity> day, Map<String, UserChargeEntity> charges) {
        return isSquaredOff(day) ? Optional.of(TMoney.sum(day.stream().map(row -> netOf(row, charges.get(row.getId()))).toList()))
                : Optional.empty();
    }

    /** Every live intraday trade of the holders of {@code trades} over the days they span: one query a holder, whatever the page. */
    private List<TransactionEntity> liveTradesAround(String email, List<TransactionEntity> trades) {
        return trades.stream().collect(Collectors.groupingBy(TransactionEntity::getAccountHolderId,
                        Collectors.mapping(TransactionEntity::getTransactionDate, Collectors.toCollection(TreeSet::new))))
                .entrySet().stream()
                .flatMap(holder -> transactionRepository.findIntradayTrades(email, holder.getKey(), holder.getValue().first(),
                        holder.getValue().last()).stream())
                .toList();
    }

    private static boolean isSquaredOff(List<TransactionEntity> day) {
        return !day.isEmpty() && DoubleUtil.equal(quantityOf(day, TransactionType.BUY), quantityOf(day, TransactionType.SELL));
    }

    private static double quantityOf(List<TransactionEntity> day, TransactionType side) {
        return quantityOf(day.stream().filter(trade -> trade.getTransactionType() == side).toList());
    }

    /** What one trade brought in or took out, its charges with it. */
    private static double netOf(TransactionEntity trade, UserChargeEntity charge) {
        double value = valueOf(List.of(trade));
        double paid = TMoney.add(charge != null && charge.hasFigure() ? charge.getTotalCharges() : trade.getBrokerCharges(),
                trade.getMiscCharges());
        return trade.getTransactionType() == TransactionType.SELL ? TMoney.add(value, -paid) : -TMoney.add(value, paid);
    }

    /** A charge read as nil because no card priced it would overstate the profit silently, so the year is refused (W-615 C1a). */
    private void requirePriced(List<TransactionEntity> trades, Map<String, UserChargeEntity> charges) {
        List<TransactionEntity> unpriced = trades.stream().filter(trade -> !isPriced(charges.get(trade.getId()))).toList();
        if (!unpriced.isEmpty()) {
            TransactionEntity trade = unpriced.getFirst();
            UserChargeEntity charge = charges.get(trade.getId());
            Map<String, String> names = instrumentService.namesOf(unpriced.stream().map(TransactionEntity::getStockCode).collect(Collectors.toSet()));
            throw IntradayChargesRefusal.of(unpriced.stream().map(row -> named(row, names.get(row.getStockCode()))).toList(), "The intraday " + trade.getTransactionType() + " of " + trade.getStockCode() + " on "
                    + trade.getTransactionDate() + " at " + trade.getBrokerName() + " has no complete charges ("
                    + (charge == null ? "none recorded" : charge.getResolution())
                    + "), so its profit for the year cannot be computed");
        }
    }

    private static boolean isPriced(UserChargeEntity charge) {
        return charge != null && charge.getResolution() != null && !charge.getResolution().isUnresolved();
    }

    private static IntradayChargesRefusal.UnpricedTrade named(TransactionEntity trade, String stockName) {
        return new IntradayChargesRefusal.UnpricedTrade(trade.getId(), trade.getStockCode(), trade.getTransactionDate(), trade.getBrokerName(),
                trade.getTransactionType(), stockName);
    }

    private static IntradayTradeDay dayOf(DayKey key, List<TransactionEntity> trades, Map<String, UserChargeEntity> charges) {
        Map<TransactionType, List<TransactionEntity>> sides = trades.stream()
                .collect(Collectors.groupingBy(TransactionEntity::getTransactionType));
        List<TransactionEntity> buys = sides.getOrDefault(TransactionType.BUY, List.of());
        List<TransactionEntity> sales = sides.getOrDefault(TransactionType.SELL, List.of());
        return new IntradayTradeDay(key.stockCode(), key.brokerName(), key.tradedOn(), quantityOf(buys), quantityOf(sales),
                valueOf(buys), valueOf(sales), chargesOf(buys, charges), chargesOf(sales, charges));
    }

    private static double quantityOf(List<TransactionEntity> side) {
        return side.stream().mapToDouble(TransactionEntity::getQuantity).sum();
    }

    /** Each trade's value to the paisa, as a contract note shows it, then summed. */
    private static double valueOf(List<TransactionEntity> side) {
        return TMoney.sum(side.stream().map(trade -> TMoney.scale(trade.getPrice() * trade.getQuantity())).toList());
    }

    private static SideCharges chargesOf(List<TransactionEntity> side, Map<String, UserChargeEntity> charges) {
        return side.stream()
                .map(trade -> new SideCharges(charges.get(trade.getId()).getAmountByCode(), trade.getMiscCharges()))
                .reduce(SideCharges.NONE, SideCharges::plus);
    }

    private record DayKey(String accountHolderId, String stockCode, BrokerName brokerName, LocalDate tradedOn) {

        static DayKey of(TransactionEntity trade) {
            return new DayKey(trade.getAccountHolderId(), trade.getStockCode(), trade.getBrokerName(), trade.getTransactionDate());
        }
    }
}
