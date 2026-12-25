package com.thiru.wealthlens.tax.engine.rules.definition;

/**
 * What a row of {@code RS-CG-TAXED-ON-RECEIPT} says: where the value of a property has been taxed as its receiver's income,
 * the value taken into account then is its cost of acquisition (2025 s.73(1) Table Sl. 17 with s.92(2)(m); 1961 s.49(4)
 * with s.56(2)(vii), (viia), (x); W-453b, D-1219).
 *
 * <p>The provision names no amount, date or class of its own, so the shape carries nothing: a year with the provision is a
 * year with a row, and one without it is a year without.
 */
public record TaxedOnReceipt() implements RuleDefinition {
}
