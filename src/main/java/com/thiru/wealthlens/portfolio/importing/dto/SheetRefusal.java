package com.thiru.wealthlens.portfolio.importing.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.util.List;
import java.util.Optional;

/**
 * Why a filled-in template was not recorded, as facts beside the sentence (W-859).
 *
 * @param row the row as the spreadsheet numbers it, its header being row 1; empty where the reason is the whole sheet's
 * @param column the column by its header, or by its letter where it has none
 * @param accepted the words the cell may hold, where it holds another or none
 * @param trade what the refused trade's own refusal says, where the trade was read and then refused
 */
public record SheetRefusal(Reason reason, Optional<Integer> row, Optional<String> column, List<String> accepted, Optional<Object> trade) implements RefusalFacts {

    /** What is wrong. */
    public enum Reason {
        /** The file holds nothing at all (W-953). */
        FILE_EMPTY,
        /** The file is not an Excel workbook that can be read. */
        NOT_A_WORKBOOK,
        QUARTER_NOT_KNOWN,
        /** The workbook has no sheet for the quarter. */
        QUARTER_SHEET_MISSING,
        COLUMN_MISSING,
        /** A column of an older template, whose values would be lost unseen. */
        COLUMN_NO_LONGER_READ,
        VALUE_WITHOUT_HEADER,
        CELL_MISSING,
        /** The cell holds another kind of value than its column's, such as a word for a price. */
        CELL_NOT_READ,
        WORD_NOT_KNOWN,
        PERSON_NOT_REGISTERED,
        TRADE_REFUSED
    }

    public static ExplainedRefusalException of(Reason reason, String message) {
        return refusal(message, reason, Optional.empty(), Optional.empty(), List.of());
    }

    public static ExplainedRefusalException ofColumn(Reason reason, String column, String message) {
        return refusal(message, reason, Optional.empty(), Optional.of(column), List.of());
    }

    public static ExplainedRefusalException atCell(Reason reason, int row, String column, String message) {
        return refusal(message, reason, Optional.of(row), Optional.of(column), List.of());
    }

    public static ExplainedRefusalException ofWord(Reason reason, int row, String column, List<String> accepted, String message) {
        return refusal(message, reason, Optional.of(row), Optional.of(column), accepted);
    }

    /** The refusal of one row's trade, keeping the facts it carries, if any. */
    public static ExplainedRefusalException ofTrade(int row, IllegalArgumentException refused) {
        Optional<Object> facts = refused instanceof ExplainedRefusalException explained
                ? Optional.ofNullable(explained.getFacts()) : Optional.empty();
        return new ExplainedRefusalException("Row " + row + ": " + refused.getMessage(),
                new SheetRefusal(Reason.TRADE_REFUSED, Optional.of(row), Optional.empty(), List.of(), facts));
    }

    private static ExplainedRefusalException refusal(String message, Reason reason, Optional<Integer> row, Optional<String> column,
                                                     List<String> accepted) {
        return new ExplainedRefusalException(message, new SheetRefusal(reason, row, column, List.copyOf(accepted), Optional.empty()));
    }
}
