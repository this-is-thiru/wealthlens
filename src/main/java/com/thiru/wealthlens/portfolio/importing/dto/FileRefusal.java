package com.thiru.wealthlens.portfolio.importing.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.util.Optional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Why a broker's file could not be read, as facts beside the sentence (W-823).
 *
 * @param sheet the workbook's sheet, where the file has several
 * @param row the row as a spreadsheet numbers it, where one row is the cause
 * @param column that row's column, by the file's own name for it
 */
public record FileRefusal(Reason reason, Optional<String> sheet, Optional<Integer> row, Optional<String> column) implements RefusalFacts {

    public enum Reason {
        /** The file holds nothing at all, not even a header (W-953). */
        FILE_EMPTY,
        /** The file's type, sheets, title or header are not those the chosen broker writes. */
        NOT_THIS_BROKERS_FILE,
        /** The header has no trade or holding below it. */
        NOTHING_IN_FILE,
        /** A row holds something the broker's files are not known to write. */
        ROW_NOT_READ,
        HOLDING_LISTED_TWICE,
        /** The sheets of one workbook give different dates or holdings. */
        SHEETS_DISAGREE,
        /** The file names no exchange, and none that is taken was sent with it. */
        EXCHANGE_NEEDED,
        /** An exchange was sent with a file whose rows name their own. */
        EXCHANGE_NOT_TAKEN
    }

    public static void requireContent(MultipartFile file) {
        if (file.isEmpty()) {
            throw of(Reason.FILE_EMPTY, "The file is empty; export it from the broker again");
        }
    }

    public static ExplainedRefusalException of(Reason reason, String message) {
        return refusal(message, reason, Optional.empty(), Optional.empty(), Optional.empty());
    }

    public static ExplainedRefusalException ofSheet(Reason reason, String sheet, String message) {
        return refusal(message, reason, Optional.of(sheet), Optional.empty(), Optional.empty());
    }

    public static ExplainedRefusalException atRow(Reason reason, int row, String message) {
        return refusal(message, reason, Optional.empty(), Optional.of(row), Optional.empty());
    }

    public static ExplainedRefusalException atCell(int row, String column, String message) {
        return refusal(message, Reason.ROW_NOT_READ, Optional.empty(), Optional.of(row), Optional.of(column));
    }

    /** The refusal of one row, with the sheet the row is on added to its words and its facts. */
    public static ExplainedRefusalException onSheet(String sheet, ExplainedRefusalException refused) {
        FileRefusal row = (FileRefusal) refused.getFacts();
        return refusal("Sheet " + sheet + ", " + refused.getMessage(), row.reason(), Optional.of(sheet), row.row(), row.column());
    }

    private static ExplainedRefusalException refusal(String message, Reason reason, Optional<String> sheet, Optional<Integer> row,
                                                     Optional<String> column) {
        return new ExplainedRefusalException(message, new FileRefusal(reason, sheet, row, column));
    }
}
