package com.thiru.wealthlens.tax.engine.api;

import com.thiru.wealthlens.tax.engine.rules.money.Money;

/**
 * The first part of a kind of capital gain that bears no tax in a year, and what the year's gains have not used of it (W-967).
 *
 * @param rule the row that charges the gain
 * @param limit the gain of the year that bears no tax
 * @param left what of it is still unused
 */
public record TaxFreeGain(String rule, Money limit, Money left) {
}
