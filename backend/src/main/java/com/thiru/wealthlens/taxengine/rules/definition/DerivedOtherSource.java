package com.thiru.wealthlens.taxengine.rules.definition;

import com.thiru.wealthlens.taxengine.rules.money.Rate;

/** A disposal's rule-defined share charged under an other-sources kind. */
public record DerivedOtherSource(String kind, Rate percent) implements RuleDefinition {

    public DerivedOtherSource {
        if (kind == null || kind.isBlank() || percent == null || percent.compareTo(Rate.ZERO) < 0) {
            throw new IllegalArgumentException("A derived other-source income needs its kind and a non-negative percentage");
        }
    }
}
