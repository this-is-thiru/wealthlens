package com.thiru.wealthlens.portfolio.importing.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Why a broker's file that was read is not imported, as facts beside the sentence (W-824, W-825).
 *
 * @param row the file's row that stands in the way, where one does
 * @param stock its stock: the app's code, or the broker's own name for it where an IPO date is asked for or was sent
 * @param day the day the reason turns on: the row's, the import start's or the entry's made by hand
 * @param refusedStocks each stock, where every one was refused; else empty
 */
public record ImportRefusal(Reason reason, Optional<Integer> row, Optional<String> stock, Optional<LocalDate> day,
                            List<RefusedStock> refusedStocks) implements RefusalFacts {

    public ImportRefusal {
        refusedStocks = List.copyOf(refusedStocks);
    }

    public enum Reason {
        /** The day the IPO's shares reached the account is not given. */
        IPO_CREDIT_DATE_MISSING,
        /** An IPO date was sent for a stock that has no IPO row in the file. */
        IPO_CREDIT_DATE_NOT_USED,
        /** The holder has an IPO of the stock on file that no row matches. */
        IPO_CREDIT_NOT_IN_FILE,
        /** The IPO's shares are on file as a purchase entered by hand. */
        IPO_ENTERED_BY_HAND,
        ISIN_NOT_ON_FILE,
        /** The company's buyback is recorded first. */
        BUYBACK_NOT_ON_FILE,
        STOCK_RENAMED,
        IMPORT_START_NOT_SET,
        /** The import start is set once; another day is refused. */
        IMPORT_START_ALREADY_SET,
        /** The file starts before the import start, and an entry made by hand is dated before that start. */
        HAND_ENTRY_BEFORE_START,
        /** The stated period lacks a date, or ends before it starts. */
        PERIOD_NOT_VALID,
        TRADE_OUTSIDE_PERIOD,
        /** Every stock of the file was refused, each for its own reason. */
        EVERY_STOCK_REFUSED
    }

    public static ExplainedRefusalException of(Reason reason, String message) {
        return refusal(message, reason, Optional.empty(), Optional.empty(), Optional.empty());
    }

    public static ExplainedRefusalException onDay(Reason reason, LocalDate day, String message) {
        return refusal(message, reason, Optional.empty(), Optional.empty(), Optional.of(day));
    }

    public static ExplainedRefusalException ofStock(Reason reason, String stock, String message) {
        return refusal(message, reason, Optional.empty(), Optional.of(stock), Optional.empty());
    }

    public static ExplainedRefusalException atRow(Reason reason, int row, String stock, String message) {
        return refusal(message, reason, Optional.of(row), Optional.of(stock), Optional.empty());
    }

    public static ExplainedRefusalException atRow(Reason reason, int row, String stock, LocalDate day, String message) {
        return refusal(message, reason, Optional.of(row), Optional.of(stock), Optional.of(day));
    }

    public static ExplainedRefusalException outsidePeriod(int row, LocalDate day, String message) {
        return refusal(message, Reason.TRADE_OUTSIDE_PERIOD, Optional.of(row), Optional.empty(), Optional.of(day));
    }

    public static ExplainedRefusalException everyStock(List<RefusedStock> refusedStocks, String message) {
        return new ExplainedRefusalException(message, new ImportRefusal(Reason.EVERY_STOCK_REFUSED, Optional.empty(), Optional.empty(),
                Optional.empty(), refusedStocks));
    }

    private static ExplainedRefusalException refusal(String message, Reason reason, Optional<Integer> row, Optional<String> stock,
                                                     Optional<LocalDate> day) {
        return new ExplainedRefusalException(message, new ImportRefusal(reason, row, stock, day, List.of()));
    }
}
