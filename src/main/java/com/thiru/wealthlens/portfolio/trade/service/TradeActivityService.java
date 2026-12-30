package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingEntry;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentGroup;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.StockRealisedProfit;
import com.thiru.wealthlens.portfolio.trade.dto.IntradayDayProfit;
import com.thiru.wealthlens.portfolio.trade.dto.analytics.IntradayStockProfit;
import com.thiru.wealthlens.portfolio.trade.dto.analytics.TradeActivityGroup;
import com.thiru.wealthlens.portfolio.trade.dto.analytics.TradeActivityResponse;
import com.thiru.wealthlens.portfolio.trade.dto.analytics.TradesByKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.shared.dto.DatePeriod;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Adds up a user's trades and what their sales earned, which a caller holding one page of trades cannot do (W-649). */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class TradeActivityService {

    private static final Comparator<TradeActivityGroup> LARGEST_FIRST = Comparator
            .comparingDouble((TradeActivityGroup group) -> group.boughtRupees() + group.soldRupees()).reversed()
            .thenComparing(TradeActivityGroup::name, Comparator.nullsLast(Comparator.naturalOrder()));
    private static final Comparator<TradeActivityGroup> OLDEST_FIRST = Comparator.comparing(TradeActivityGroup::name,
            Comparator.nullsLast(Comparator.naturalOrder()));

    private final HoldingLedger holdingLedger;
    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final AccountHolders accountHolders;
    private final InstrumentService instrumentService;
    private final IntradayTradesService intradayTradesService;

    /** Both dates included; both or neither. Every holder of the login, or the one named (W-708). */
    public TradeActivityResponse activity(UserMail userMail, Optional<String> holderId, LocalDate from, LocalDate to) {
        Optional<DatePeriod> period = DatePeriod.of(from, to);
        Optional<String> holder = accountHolders.narrowedTo(userMail.getEmail(), holderId);
        List<HoldingEntry.Trade> trades = holdingLedger.entriesOf(userMail.getEmail()).stream()
                .filter(entry -> covers(holder, entry.accountHolderId()))
                .filter(HoldingEntry.Trade.class::isInstance).map(HoldingEntry.Trade.class::cast)
                .filter(trade -> isIn(period, trade.date())).toList();
        // A property sale is not a market trade (W-227, D-1201)
        Map<String, List<TradeOutcomeEntity>> salesByStock = tradeOutcomeRepository.findByEmail(userMail.getEmail()).stream()
                .filter(sale -> covers(holder, sale.getAccountHolderId()))
                .filter(sale -> sale.getAssetType() != AssetType.LAND_OR_BUILDING)
                .filter(sale -> isIn(period, sale.getSellDate()))
                .collect(Collectors.groupingBy(TradeOutcomeEntity::getStockCode));

        List<String> withoutProfit = salesByStock.entrySet().stream().filter(stock -> hasUnknownCost(stock.getValue())).map(Map.Entry::getKey)
                .sorted().toList();
        List<IntradayDayProfit> intradayDays = intradayTradesService.daysOf(userMail.getEmail(),
                trades.stream().map(HoldingEntry.Trade::row).toList());
        List<String> notSquaredOff = intradayDays.stream().filter(day -> day.profitRupees().isEmpty()).map(IntradayDayProfit::stockCode)
                .distinct().sorted().toList();
        Map<String, String> names = instrumentService.namesOf(Stream.of(withoutProfit, intradayDays.stream()
                .map(IntradayDayProfit::stockCode).toList()).flatMap(List::stream).collect(Collectors.toSet()));
        Map<String, InstrumentKind> kinds = instrumentService.kindsOf(Stream.concat(trades.stream().map(HoldingEntry.Trade::stockCode),
                salesByStock.keySet().stream()).filter(Objects::nonNull).collect(Collectors.toSet()));
        TradeActivityGroup all = group(null, trades);
        return new TradeActivityResponse(all.buys(), all.sells(), all.boughtRupees(), all.soldRupees(),
                trades.stream().mapToDouble(HoldingEntry.Trade::charges).sum(),
                trades.stream().map(HoldingEntry.Trade::date).filter(Objects::nonNull).min(Comparator.naturalOrder()).orElse(null),
                groups(trades, trade -> nameOf(trade.row().getBrokerName()), LARGEST_FIRST),
                groups(trades, trade -> Optional.ofNullable(trade.row().getExchangeName()), LARGEST_FIRST),
                groups(trades, trade -> nameOf(trade.row().getAssetType()), LARGEST_FIRST), byKind(trades, kinds),
                groups(trades, trade -> Optional.ofNullable(trade.date()).map(YearMonth::from).map(YearMonth::toString), OLDEST_FIRST),
                salesByStock.values().stream().filter(sales -> !hasUnknownCost(sales)).map(sales -> profitOf(sales, kinds))
                        .sorted(Comparator.comparingDouble(StockRealisedProfit::profitRupees).reversed()
                                .thenComparing(StockRealisedProfit::stockCode)).toList(),
                withoutProfit, intradayProfits(intradayDays, names), notSquaredOff,
                Stream.of(withoutProfit, notSquaredOff).flatMap(List::stream).distinct().filter(names::containsKey)
                        .collect(Collectors.toMap(Function.identity(), names::get)));
    }

    private static List<IntradayStockProfit> intradayProfits(List<IntradayDayProfit> days, Map<String, String> names) {
        return days.stream().filter(day -> day.profitRupees().isPresent()).collect(Collectors.groupingBy(IntradayDayProfit::stockCode))
                .entrySet().stream().map(stock -> new IntradayStockProfit(stock.getKey(), names.get(stock.getKey()), stock.getValue().size(),
                        TMoney.sum(stock.getValue().stream().map(IntradayDayProfit::soldRupees).toList()),
                        TMoney.sum(stock.getValue().stream().map(day -> day.profitRupees().orElseThrow()).toList())))
                .sorted(Comparator.comparingDouble(IntradayStockProfit::profitRupees).reversed().thenComparing(IntradayStockProfit::stockCode))
                .toList();
    }

    private static List<TradesByKind> byKind(List<HoldingEntry.Trade> trades, Map<String, InstrumentKind> kinds) {
        return trades.stream().collect(Collectors.groupingBy(trade -> new InstrumentGroup(trade.row().getAssetType(),
                kinds.get(trade.stockCode())))).entrySet().stream().map(entry -> {
                    TradeActivityGroup totals = group(null, entry.getValue());
                    return new TradesByKind(entry.getKey().assetType(), entry.getKey().instrumentKind(), totals.buys(), totals.sells(),
                            totals.boughtRupees(), totals.soldRupees());
                }).sorted(Comparator.comparingDouble((TradesByKind row) -> row.boughtRupees() + row.soldRupees()).reversed()
                        .thenComparing(TradesByKind::assetType, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(TradesByKind::instrumentKind, Comparator.nullsLast(Comparator.naturalOrder()))).toList();
    }

    private static boolean covers(Optional<String> holder, String accountHolderId) {
        return holder.map(id -> id.equals(accountHolderId)).orElse(true);
    }

    private static boolean isIn(Optional<DatePeriod> period, LocalDate date) {
        return period.map(days -> days.contains(date)).orElse(true);
    }

    private static Optional<String> nameOf(Enum<?> value) {
        return Optional.ofNullable(value).map(Enum::name);
    }

    private static List<TradeActivityGroup> groups(List<HoldingEntry.Trade> trades, Function<HoldingEntry.Trade, Optional<String>> name,
            Comparator<TradeActivityGroup> order) {
        return trades.stream().collect(Collectors.groupingBy(name)).entrySet().stream()
                .map(named -> group(named.getKey().orElse(null), named.getValue())).sorted(order).toList();
    }

    private static TradeActivityGroup group(String name, List<HoldingEntry.Trade> trades) {
        Map<TransactionType, List<HoldingEntry.Trade>> bySide = trades.stream()
                .collect(Collectors.groupingBy(trade -> trade.row().getTransactionType()));
        List<HoldingEntry.Trade> buys = bySide.getOrDefault(TransactionType.BUY, List.of());
        List<HoldingEntry.Trade> sells = bySide.getOrDefault(TransactionType.SELL, List.of());
        return new TradeActivityGroup(name, buys.size(), sells.size(), moneyMoved(buys), moneyMoved(sells));
    }

    /** What changed hands before charges; an entry that moves no money, such as a demerger's share of a recorded cost, adds none. */
    private static double moneyMoved(List<HoldingEntry.Trade> trades) {
        return trades.stream().filter(trade -> trade.cash() instanceof HoldingEntry.Cash.Flow)
                .mapToDouble(trade -> trade.row().getTotalValue()).sum();
    }

    private static boolean hasUnknownCost(List<TradeOutcomeEntity> sales) {
        return sales.stream().anyMatch(sale -> sale.getCostEvidence() == CostEvidence.UNKNOWN_COST);
    }

    private static StockRealisedProfit profitOf(List<TradeOutcomeEntity> sales, Map<String, InstrumentKind> kinds) {
        TradeOutcomeEntity latest = sales.getLast();
        // One sale makes a row for each lot it took
        long count = sales.stream().map(TradeOutcomeEntity::saleId).distinct().count();
        return new StockRealisedProfit(latest.getStockCode(), latest.getStockName(), latest.getAssetType(), count,
                sales.stream().mapToDouble(TradeOutcomeEntity::getTotalSellValue).sum(),
                sales.stream().mapToDouble(TradeOutcomeEntity::getNetProfit).sum(), kinds.get(latest.getStockCode()));
    }
}
