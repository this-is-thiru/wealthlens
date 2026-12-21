package com.thiru.wealthlens.taxengine.rules.definition;

import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Set;

/**
 * The date of a mandatory valuation, the capital-gains part whose disposals take it, and the indexation bounds used
 * when the instrument was not listed on that date (W-586d, W-599, D-1494).
 */
public record GrandfatheredCost(LocalDate valuedOn, CapitalGainsPart part, TaxYearId indexedToYear,
                                LocalDate indexedFromDate, Set<String> indexedAcquisitions) implements RuleDefinition {

    public GrandfatheredCost {
        Objects.requireNonNull(valuedOn);
        Objects.requireNonNull(part);
        Objects.requireNonNull(indexedToYear);
        Objects.requireNonNull(indexedFromDate);
        indexedAcquisitions = Set.copyOf(Objects.requireNonNull(indexedAcquisitions));
    }
}
