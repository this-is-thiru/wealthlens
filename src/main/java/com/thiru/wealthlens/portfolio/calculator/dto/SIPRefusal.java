package com.thiru.wealthlens.portfolio.calculator.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;

/**
 * Why a SIP cannot be worked out, beside the sentence (W-878).
 *
 * @param field the field of the request that is missing, or the one no answer was found for
 */
public record SIPRefusal(Reason reason, String field) implements RefusalFacts {

    /** What does not fit. */
    public enum Reason {
        FIELD_MISSING,
        /** The goal needs a return above the most that is solved for, 100% a month. */
        RETURN_TOO_HIGH,
        /** The search for the return ended without one. */
        RETURN_NOT_FOUND
    }

    public static ExplainedRefusalException of(Reason reason, String field, String message) {
        return new ExplainedRefusalException(message, new SIPRefusal(reason, field));
    }
}
