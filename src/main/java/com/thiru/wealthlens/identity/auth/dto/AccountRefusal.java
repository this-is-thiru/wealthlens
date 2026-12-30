package com.thiru.wealthlens.identity.auth.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;

/** Why an admin's call about one person is refused before it is served, beside the sentence (W-873). */
public record AccountRefusal(Reason reason) implements RefusalFacts {

    public enum Reason {
        NO_SUCH_ACCOUNT
    }

    public static ExplainedRefusalException of(Reason reason, String message) {
        return new ExplainedRefusalException(message, new AccountRefusal(reason));
    }
}
