package com.thiru.wealthlens.tax.planning.workspace.importing;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.util.Collection;
import java.util.List;

/**
 * Why a salary workbook was not read or imported, as facts beside the sentence (W-858).
 *
 * @param rows the sheet's rows in the way, in order, as the spreadsheet numbers them; empty where the reason is the whole sheet's
 */
public record SalaryImportRefusal(Reason reason, List<Integer> rows) implements RefusalFacts {

    /** What stands in the way. */
    public enum Reason {
        WORKBOOK_EMPTY,
        WORKBOOK_TOO_LARGE,
        WORKBOOK_NOT_READ,
        /** The rows are neither named as a pay component nor left out. */
        ROWS_UNDECIDED,
        ROWS_DECIDED_TWICE,
        /** A decision is given for rows that need none. */
        ROWS_NOT_ASKED,
        NOT_A_PAY_COMPONENT,
        ROW_WITHOUT_AMOUNT,
        /** Two rows are the same pay component. */
        SAME_COMPONENT_TWICE,
        EVERY_ROW_LEFT_OUT,
        /** The employment is sent with pay lines, which are the workbook's. */
        PAY_LINES_SENT
    }

    static ExplainedRefusalException of(Reason reason, String message) {
        return ofRows(reason, List.of(), message);
    }

    static ExplainedRefusalException ofRows(Reason reason, Collection<Integer> rows, String message) {
        return new ExplainedRefusalException(message, new SalaryImportRefusal(reason, rows.stream().sorted().toList()));
    }
}
