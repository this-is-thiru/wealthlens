package com.thiru.wealthlens.portfolio.instrument.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Why what a fund holds, or a stock's value on a day, was not put on file, as facts beside the sentence (W-881).
 *
 * @param taxYear the year as it was written, for what a fund holds
 * @param valuedOn the day, for a value
 */
public record StockFactRefusal(Reason reason, Optional<String> stockCode, Optional<String> taxYear, Optional<LocalDate> valuedOn) implements RefusalFacts {

    /** What is wrong. */
    public enum Reason {
        LISTED_TWICE,
        /** Another figure is on file for the year or day, which a second entry never changes. */
        ANOTHER_ON_FILE,
        TAX_YEAR_NOT_READ,
        /** A share is below 0 or above 100%. */
        SHARE_OUT_OF_RANGE,
        EXCHANGE_NOT_ACCEPTED,
        VALUE_NEEDED,
        /** A stock that was not listed has no value. */
        VALUE_NOT_EXPECTED,
        VALUE_NOT_ABOVE_ZERO,
        /** The price was quoted after the day it is the value of. */
        QUOTED_TOO_LATE
    }

    public static ExplainedRefusalException ofYear(Reason reason, InstrumentFundSharesRequest fund, String message) {
        return new ExplainedRefusalException(message,
                new StockFactRefusal(reason, Optional.of(fund.stockCode()), Optional.of(fund.taxYear()), Optional.empty()));
    }

    /** The stock and the day may be null: a value is checked as it is read, before what it must have is. */
    static ExplainedRefusalException ofDay(Reason reason, String stockCode, LocalDate valuedOn, String message) {
        return new ExplainedRefusalException(message,
                new StockFactRefusal(reason, Optional.ofNullable(stockCode), Optional.empty(), Optional.ofNullable(valuedOn)));
    }

    public static ExplainedRefusalException ofValue(Reason reason, InstrumentValuation valuation, String message) {
        return ofDay(reason, valuation.stockCode(), valuation.valuedOn(), message);
    }
}
