package com.thiru.wealthlens.identity.auth.dto;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;

/** Why a signed-in caller's password is not changed, beside the sentence (W-827). */
public record PasswordRefusal(Reason reason) implements RefusalFacts {

    public enum Reason {
        SAME_PASSWORD,
        CURRENT_PASSWORD_WRONG
    }

    public static ExplainedRefusalException of(Reason reason, String message) {
        return new ExplainedRefusalException(message, new PasswordRefusal(reason));
    }
}
