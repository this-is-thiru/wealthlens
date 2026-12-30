package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.time.LocalDate;

/**
 * Why a holdings statement opens no position at all, as facts beside the sentence (W-826).
 *
 * @param day the statement's day, or the import start's where that is the reason
 */
public record OpeningRefusal(Reason reason, LocalDate day) implements RefusalFacts {

    public enum Reason {
        /** Only a statement of today can open positions. */
        STATEMENT_NOT_OF_TODAY,
        /** The day the shares were bought by is after the statement's. */
        ACQUIRED_AFTER_STATEMENT,
        /** Trades of this broker and person are imported from the statement's day or before it, so shares would count twice. */
        IMPORT_START_ALREADY_SET
    }

    public static ExplainedRefusalException of(Reason reason, LocalDate day, String message) {
        return new ExplainedRefusalException(message, new OpeningRefusal(reason, day));
    }
}
