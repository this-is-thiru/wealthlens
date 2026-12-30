package com.thiru.wealthlens.shared.exception;

/**
 * What a refusal gives beside its sentence. Every kind of refusal names its reason by a code, which is what the log keeps of it:
 * the sentence can quote a person's own figures, the code never does (W-896).
 */
public interface RefusalFacts {

    Enum<?> reason();
}
