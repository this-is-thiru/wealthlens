package com.thiru.wealthlens.portfolio.instrument.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

/**
 * Why a stock's code cannot be folded into or renamed to another, as facts beside the sentence (W-881). Each reason but the first is
 * something both codes have, of which one would be lost.
 *
 * @param taxYears the years both have, where years are the reason
 * @param days the days both have, where days are the reason
 */
public record StockMoveRefusal(Reason reason, String stockCode, String toStockCode, List<String> taxYears, List<LocalDate> days) implements RefusalFacts {

    /** What stands in the way. */
    public enum Reason {
        SAME_STOCK,
        BOTH_HAVE_ISIN,
        BOTH_HAVE_FUND_SHARES,
        BOTH_HAVE_VALUE,
        BOTH_HAVE_CHARGE_PROFILE,
        /** The two are on file with a fact stated differently, such as their type. */
        FACTS_DIFFER
    }

    public static ExplainedRefusalException of(Reason reason, String stockCode, String toStockCode, String message) {
        return new ExplainedRefusalException(message, new StockMoveRefusal(reason, stockCode, toStockCode, List.of(), List.of()));
    }

    public static ExplainedRefusalException ofYears(String stockCode, String toStockCode, Collection<String> taxYears, String message) {
        return new ExplainedRefusalException(message, new StockMoveRefusal(Reason.BOTH_HAVE_FUND_SHARES, stockCode, toStockCode,
                taxYears.stream().sorted().toList(), List.of()));
    }

    public static ExplainedRefusalException ofDays(Reason reason, String stockCode, String toStockCode, Collection<LocalDate> days,
                                                   String message) {
        return new ExplainedRefusalException(message,
                new StockMoveRefusal(reason, stockCode, toStockCode, List.of(), days.stream().sorted().toList()));
    }
}
