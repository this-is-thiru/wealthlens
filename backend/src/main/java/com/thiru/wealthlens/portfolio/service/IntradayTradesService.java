package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.brokercharges.entity.UserChargeEntity;
import com.thiru.wealthlens.brokercharges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.dto.IntradayTradeDay;
import com.thiru.wealthlens.portfolio.dto.SideCharges;
import com.thiru.wealthlens.portfolio.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.shared.util.money.TMoney;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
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
public class IntradayTradesService {

    private final TransactionRepository transactionRepository;
    private final UserChargeService userChargeService;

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
        trades.forEach(trade -> requirePriced(trade, charges.get(trade.getId())));
        return trades.stream()
                .collect(Collectors.groupingBy(DayKey::of, LinkedHashMap::new, Collectors.toList()))
                .entrySet().stream()
                .map(day -> dayOf(day.getKey(), day.getValue(), charges))
                .toList();
    }

    /** A charge read as nil because no card priced it would overstate the profit silently, so the year is refused (W-615 C1a). */
    private static void requirePriced(TransactionEntity trade, UserChargeEntity charge) {
        if (charge == null || charge.getResolution() == null || charge.getResolution().isUnresolved()) {
            throw new IllegalArgumentException("The intraday " + trade.getTransactionType() + " of " + trade.getStockCode() + " on "
                    + trade.getTransactionDate() + " at " + trade.getBrokerName() + " has no complete charges ("
                    + (charge == null ? "none recorded" : charge.getResolution())
                    + "), so its profit for the year cannot be computed");
        }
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

    private record DayKey(String stockCode, BrokerName brokerName, LocalDate tradedOn) {

        static DayKey of(TransactionEntity trade) {
            return new DayKey(trade.getStockCode(), trade.getBrokerName(), trade.getTransactionDate());
        }
    }
}
