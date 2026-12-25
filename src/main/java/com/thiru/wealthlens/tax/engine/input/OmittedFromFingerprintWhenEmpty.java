package com.thiru.wealthlens.tax.engine.input;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a record component that {@link InputsFingerprint} leaves out while it is an empty collection, map or optional, so a component
 * added after fingerprints were stored does not change the fingerprint of an input that carries none of it (W-581).
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.RECORD_COMPONENT)
public @interface OmittedFromFingerprintWhenEmpty {
}
