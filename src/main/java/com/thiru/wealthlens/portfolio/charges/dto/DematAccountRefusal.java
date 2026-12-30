package com.thiru.wealthlens.portfolio.charges.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;

/** Why a demat account could not be added or changed, as facts beside the sentence (W-885). */
public record DematAccountRefusal(Reason reason) implements RefusalFacts {

    /** What stands in the way. */
    public enum Reason {
        /** The user has an account with that broker and number. */
        ALREADY_REGISTERED,
        /** The user has no such account. */
        NOT_ON_FILE
    }

    public static ExplainedRefusalException of(Reason reason, String message) {
        return new ExplainedRefusalException(message, new DematAccountRefusal(reason));
    }
}
