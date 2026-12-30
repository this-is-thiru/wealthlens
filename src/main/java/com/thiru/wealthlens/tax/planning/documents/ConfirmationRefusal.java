package com.thiru.wealthlens.tax.planning.documents;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.util.Optional;

/**
 * Why a document's reading was not confirmed, as facts beside the sentence (W-893).
 *
 * @param line the path of the line in the way, as the reading names it; empty where the whole reading is refused
 */
public record ConfirmationRefusal(Reason reason, Optional<String> line) implements RefusalFacts {

    /** What stands in the way. */
    public enum Reason {
        /** The document was read again since. */
        NOT_THE_LATEST_READING,
        READING_FAILED,
        ALREADY_CONFIRMED,
        PAN_OF_ANOTHER,
        PAN_NOT_READ,
        /** The line holds nothing read, so it can be neither accepted nor rejected. */
        LINE_NOT_READ,
        /** The document has no such line for a person to write. */
        LINE_NOT_WRITABLE,
        ACCEPTED_AND_CORRECTED,
        NOT_AN_AMOUNT,
        NOT_A_PERIOD,
        NOT_YES_OR_NO
    }

    static ExplainedRefusalException of(Reason reason, String message) {
        return new ExplainedRefusalException(message, new ConfirmationRefusal(reason, Optional.empty()));
    }

    static ExplainedRefusalException at(String line, Reason reason, String message) {
        return new ExplainedRefusalException(message, new ConfirmationRefusal(reason, Optional.of(line)));
    }
}
