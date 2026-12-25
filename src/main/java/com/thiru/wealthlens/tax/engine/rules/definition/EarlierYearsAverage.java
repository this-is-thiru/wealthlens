package com.thiru.wealthlens.tax.engine.rules.definition;

/**
 * How a receipt is spread over earlier years for relief at their average rate (2025 s.157(1); Rules 2026 r.73(1) Table
 * Sl. 2 – 5; W-089a1, D-1202): the tax years immediately preceding the year of receipt whose average rates are averaged,
 * and the share of the receipt each such year's total income is increased by — "as increased by one-half of the gratuity
 * received" over two years, one-third over three.
 *
 * <p>Both are the law's, so they are a row's: a change in either is a new version, not new code (C2).
 *
 * @param years how many tax years immediately preceding the year of receipt are averaged; positive
 * @param shareOneOver the share of the receipt added to each such year's total income, as one over this; positive
 */
public record EarlierYearsAverage(int years, int shareOneOver) implements RuleDefinition {

    public EarlierYearsAverage {
        if (years <= 0 || shareOneOver <= 0) {
            throw new IllegalArgumentException("An earlier-years average must name a positive number of years and a"
                    + " positive share, not " + years + " years at one over " + shareOneOver);
        }
    }
}
