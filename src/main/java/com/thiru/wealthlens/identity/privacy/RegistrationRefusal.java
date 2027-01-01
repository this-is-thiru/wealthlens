package com.thiru.wealthlens.identity.privacy;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;

/** Why a registration was refused, beside the sentence, so the page can show the notice again or ask for another address (W-844, W-903). */
public record RegistrationRefusal(Reason reason) implements RefusalFacts {

    public enum Reason {
        /** New accounts are disabled regardless of the address or notice version. */
        REGISTRATION_CLOSED,
        /** The version sent is not that of the privacy notice now published. */
        PRIVACY_NOTICE_CHANGED,
        /** One code for a taken address and one held for erasure, so the answer does not tell which (W-358d2). */
        EMAIL_NOT_ACCEPTED
    }

    public static ExplainedRefusalException of(Reason reason, String message) {
        return new ExplainedRefusalException(message, new RegistrationRefusal(reason));
    }
}
