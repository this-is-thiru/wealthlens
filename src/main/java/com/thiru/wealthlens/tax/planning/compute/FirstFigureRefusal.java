package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;

/**
 * Why a first figure or its preview cannot be worked out, as facts beside the sentence (W-889).
 *
 * @param field the request's field to correct
 */
public record FirstFigureRefusal(Reason reason, String field) {

    /** What the field lacks. */
    public enum Reason {
        FIELD_MISSING,
        PAY_NOT_ABOVE_NIL
    }

    static ExplainedRefusalException of(Reason reason, String field, String message) {
        return new ExplainedRefusalException(message, new FirstFigureRefusal(reason, field));
    }
}
