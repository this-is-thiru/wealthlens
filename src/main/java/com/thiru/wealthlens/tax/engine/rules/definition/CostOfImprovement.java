package com.thiru.wealthlens.tax.engine.rules.definition;

import java.time.LocalDate;

/**
 * Which of a sold asset's improvements are a cost of improvement (2025 s.90(1)(b); 1961 s.55(1)(b)(2); W-088g7): spending
 * on or after the floor date. For an asset held before that date only later spending counts (sub-clause (i)); for one
 * acquired on or after it every improvement already falls after it (sub-clause (ii)), since none precedes the acquisition.
 * The date is the law's, so a change in it is a new version of the row, not code.
 *
 * @param floorDate the first day spending counts from
 */
public record CostOfImprovement(LocalDate floorDate) implements RuleDefinition {

    public CostOfImprovement {
        if (floorDate == null) {
            throw new IllegalArgumentException("A cost-of-improvement row must name the date spending counts from");
        }
    }

    /** Whether spending made on {@code improvedOn} is a cost of improvement: "on or after", so the floor date counts. */
    public boolean counts(LocalDate improvedOn) {
        return !improvedOn.isBefore(floorDate);
    }
}
