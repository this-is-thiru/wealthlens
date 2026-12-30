package com.thiru.wealthlens.identity.privacy;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;

/** Why a registration was refused, beside the sentence, so the page can show the notice again (W-844). */
public record RegistrationRefusal(Reason reason) implements RefusalFacts {

    /** An address that cannot be registered gives no code: its answer tells nothing about the address (W-358d2). */
    public enum Reason {
        /** The version sent is not that of the privacy notice now published. */
        PRIVACY_NOTICE_CHANGED
    }

    static ExplainedRefusalException of(Reason reason, String message) {
        return new ExplainedRefusalException(message, new RegistrationRefusal(reason));
    }
}
