package com.thiru.wealthlens.shared.exception;

import java.util.List;

/**
 * Why a request could not be read, as facts beside the sentence (W-908).
 *
 * @param fields each field to correct; empty where the reason is the whole body's
 */
public record RequestRefusal(Reason reason, List<FieldFault> fields) implements RefusalFacts {

    /** What is wrong with the request. */
    public enum Reason {
        FIELDS_NOT_VALID,
        BODY_MISSING,
        /** Not JSON, or JSON of another shape than the route reads. */
        BODY_NOT_READABLE
    }

    static RequestRefusal of(Reason reason) {
        return new RequestRefusal(reason, List.of());
    }

    static RequestRefusal of(List<FieldFault> fields) {
        return new RequestRefusal(Reason.FIELDS_NOT_VALID, List.copyOf(fields));
    }

    /** @param part what the caller knows the field as, "Field" or "Parameter" */
    public static ExplainedRefusalException inField(String part, String field, FieldFault.Reason reason, String needs) {
        FieldFault fault = FieldFault.of(field, reason, needs);
        return new ExplainedRefusalException(fault.sentence(part), of(List.of(fault)));
    }
}
