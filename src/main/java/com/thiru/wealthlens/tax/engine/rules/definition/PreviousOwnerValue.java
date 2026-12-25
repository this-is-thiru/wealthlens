package com.thiru.wealthlens.tax.engine.rules.definition;

/**
 * What a row of {@code RS-CG-PREVIOUS-OWNER-VALUE} says: where the cost for which a previous owner acquired an asset cannot
 * be ascertained, the fair market value on the day they acquired it is their cost of acquisition (2025 s.90(11); 1961
 * s.55(3); W-453a, D-1218).
 *
 * <p>The provision names no amount, date or class of its own, so the shape carries nothing: a year with the provision is a
 * year with a row, and one without it is a year without.
 */
public record PreviousOwnerValue() implements RuleDefinition {
}
