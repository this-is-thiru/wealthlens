package com.thiru.wealthlens.shared.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.util.List;
import java.util.Optional;

/**
 * Why a list cannot be narrowed as asked, as facts beside the sentence (W-910).
 *
 * @param field the parameter or the filter's field to correct; empty where the reason is not one field's
 * @param accepted the values the field takes, where it takes only some; else empty
 */
public record FilterRefusal(Reason reason, Optional<String> field, List<String> accepted) implements RefusalFacts {

    /** What does not fit. */
    public enum Reason {
        /** A range of days has no first or no last day; the refusal names the one missing. */
        DAY_MISSING,
        /** The first day is after the last. */
        DAYS_REVERSED,
        FIELD_NOT_FILTERED,
        OPERATION_MISSING,
        VALUE_MISSING,
        /** The value is not one the field takes; the refusal lists those that are. */
        VALUE_NOT_ACCEPTED,
        NOT_A_DATE,
        /** A search by text is asked of a date. */
        TEXT_ASKED_OF_DATE,
        /** The filters are not joined as a search takes them: all by AND, with one level of groups. */
        GROUP_NOT_VALID
    }

    public static ExplainedRefusalException of(Reason reason, String message) {
        return new ExplainedRefusalException(message, new FilterRefusal(reason, Optional.empty(), List.of()));
    }

    /** @param field the caller's own name for it, or null where the filter names none */
    public static ExplainedRefusalException inField(Reason reason, String field, String message) {
        return new ExplainedRefusalException(message, new FilterRefusal(reason, Optional.ofNullable(field), List.of()));
    }

    public static ExplainedRefusalException notAccepted(String field, List<String> accepted, String message) {
        return new ExplainedRefusalException(message, new FilterRefusal(Reason.VALUE_NOT_ACCEPTED, Optional.of(field), List.copyOf(accepted)));
    }
}
