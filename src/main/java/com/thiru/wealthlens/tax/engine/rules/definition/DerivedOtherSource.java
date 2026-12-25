package com.thiru.wealthlens.tax.engine.rules.definition;

import com.thiru.wealthlens.tax.engine.rules.money.Rate;

/** A disposal's rule-defined share charged under an other-sources kind. */
public record DerivedOtherSource(String kind, Rate percent) implements RuleDefinition {

    public DerivedOtherSource {
        if (kind == null || kind.isBlank() || percent == null || percent.compareTo(Rate.ZERO) < 0) {
            throw new IllegalArgumentException("A derived other-source income needs its kind and a non-negative percentage");
        }
    }
}
