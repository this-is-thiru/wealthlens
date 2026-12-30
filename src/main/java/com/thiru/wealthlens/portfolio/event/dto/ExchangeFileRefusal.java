package com.thiru.wealthlens.portfolio.event.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.util.Optional;

/**
 * Why an exchange's list of company events could not be read, as facts beside the sentence (W-875).
 *
 * @param row the row as a spreadsheet numbers it, where one row is the cause
 * @param column that row's column, by the exchange's own name for it
 */
public record ExchangeFileRefusal(Reason reason, Optional<Integer> row, Optional<String> column) implements RefusalFacts {

    public enum Reason {
        EXCHANGE_NEEDED,
        /** The exchange sent is not one whose list is read. */
        EXCHANGE_NOT_KNOWN,
        /** The file is not text, or its header is not the one the chosen exchange writes. */
        NOT_THIS_EXCHANGES_FILE,
        NOTHING_IN_FILE,
        /** A row holds something the exchange's lists are not known to write. */
        ROW_NOT_READ
    }

    public static ExplainedRefusalException of(Reason reason, String message) {
        return refusal(message, reason, Optional.empty(), Optional.empty());
    }

    public static ExplainedRefusalException atRow(int row, String message) {
        return refusal(message, Reason.ROW_NOT_READ, Optional.of(row), Optional.empty());
    }

    public static ExplainedRefusalException atCell(int row, String column, String message) {
        return refusal(message, Reason.ROW_NOT_READ, Optional.of(row), Optional.of(column));
    }

    private static ExplainedRefusalException refusal(String message, Reason reason, Optional<Integer> row, Optional<String> column) {
        return new ExplainedRefusalException(message, new ExchangeFileRefusal(reason, row, column));
    }
}
