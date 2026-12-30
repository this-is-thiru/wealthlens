package com.thiru.wealthlens.portfolio.instrument.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.util.Optional;

/**
 * Why an exchange's or AMFI's list of stocks could not be read, as facts beside the sentence (W-880).
 *
 * @param row the row as a spreadsheet numbers it, where one row is the cause
 */
public record InstrumentListRefusal(Reason reason, String fileName, Optional<Integer> row) implements RefusalFacts {

    /** What is wrong with the file. */
    public enum Reason {
        /** Its first line is not that of a list known here. */
        NOT_A_KNOWN_LIST,
        ROW_NOT_READ,
        /** Daily prices of another exchange than BSE. */
        ANOTHER_EXCHANGES_PRICES
    }

    public static ExplainedRefusalException of(Reason reason, String fileName, String message) {
        return new ExplainedRefusalException(message, new InstrumentListRefusal(reason, fileName, Optional.empty()));
    }

    public static ExplainedRefusalException atRow(String fileName, int row, String message) {
        return new ExplainedRefusalException(message, new InstrumentListRefusal(Reason.ROW_NOT_READ, fileName, Optional.of(row)));
    }
}
