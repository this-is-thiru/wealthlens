package com.thiru.wealthlens.taxengine.rules.definition;

import java.time.LocalDate;
import java.util.Objects;

/** The date of a mandatory valuation and the capital-gains part whose disposals take it. */
public record GrandfatheredCost(LocalDate valuedOn, CapitalGainsPart part) implements RuleDefinition {

    public GrandfatheredCost {
        Objects.requireNonNull(valuedOn);
        Objects.requireNonNull(part);
    }
}
