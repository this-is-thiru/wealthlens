package com.thiru.wealthlens.testsupport;

import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;

/** The facts a refusal carries beside its sentence, for a test to compare whole. */
public final class RefusalFacts {

    private RefusalFacts() {
    }

    public static Object of(ThrowingCallable refused) {
        return catchThrowableOfType(ExplainedRefusalException.class, refused).getFacts();
    }
}
