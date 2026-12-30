package com.thiru.wealthlens.shared.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.util.List;

/**
 * Why a list cannot be downloaded as asked, as facts beside the sentence (W-902).
 *
 * @param unknown the names sent that are not known: the list's, or each column's; else empty
 * @param accepted the names that can be sent in their place; else empty
 */
public record ExportRefusal(Reason reason, List<String> unknown, List<String> accepted) implements RefusalFacts {

    /** What does not fit. */
    public enum Reason {
        /** The list to download is not named. */
        LIST_MISSING,
        LIST_NOT_KNOWN,
        COLUMN_NOT_KNOWN,
        /** The list is downloaded whole, so it takes no filters. */
        FILTERS_NOT_TAKEN
    }

    public ExportRefusal {
        unknown = List.copyOf(unknown);
        accepted = List.copyOf(accepted);
    }

    public static ExplainedRefusalException of(Reason reason, List<String> unknown, List<String> accepted, String message) {
        return new ExplainedRefusalException(message, new ExportRefusal(reason, unknown, accepted));
    }
}
