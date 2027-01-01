package com.thiru.wealthlens.tax.engine.rules.definition;

import java.time.LocalDate;

/** The anniversary from which a child's income belongs to the child. */
public record AgeOfMajority(int years) implements RuleDefinition {
    public AgeOfMajority {
        if (years <= 0) {
            throw new IllegalArgumentException("The age of majority must be positive.");
        }
    }

    public LocalDate attainedOn(LocalDate dateOfBirth) {
        LocalDate anniversary = dateOfBirth.plusYears(years);
        // plusYears rolls a missing leap day back, but the full years end only after that day.
        return anniversary.getDayOfMonth() == dateOfBirth.getDayOfMonth() ? anniversary : anniversary.plusDays(1);
    }
}
