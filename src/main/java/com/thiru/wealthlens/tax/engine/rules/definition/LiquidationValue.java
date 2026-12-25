package com.thiru.wealthlens.tax.engine.rules.definition;

/**
 * What a row of {@code RS-CG-LIQUIDATION-VALUE} says: where an asset became its seller's on the distribution of a
 * company's assets on its liquidation, and they were assessed under the head "Capital gains" on it then, its fair market
 * value on the date of distribution is its cost of acquisition (2025 s.90(9)(c) with s.68(2); 1961 s.55(2)(b)(iii) with
 * s.46(2); W-453c, D-1220).
 *
 * <p>The provision names no amount, date or class of its own, so the shape carries nothing: a year with the provision is a
 * year with a row, and one without it is a year without.
 */
public record LiquidationValue() implements RuleDefinition {
}
