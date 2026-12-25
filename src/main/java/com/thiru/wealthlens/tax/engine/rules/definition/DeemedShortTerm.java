package com.thiru.wealthlens.tax.engine.rules.definition;

/**
 * What a row of {@code RS-CG-TERM} says of a capital asset the Acts treat as short-term whatever its holding: its gain is a
 * short-term capital gain irrespective of the holding period (1961 s.50AA; 2025 s.76(1); W-437a2, D-1073).
 *
 * <p>Which assets these are — such as a Specified Mutual Fund's unit acquired on or after 1-4-2023 — is the row's conditions,
 * so a change in the class or its date is a new version; the shape carries nothing, since the provision names no period.
 */
public record DeemedShortTerm() implements RuleDefinition {
}
