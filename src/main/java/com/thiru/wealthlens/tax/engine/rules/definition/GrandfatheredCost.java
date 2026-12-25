package com.thiru.wealthlens.tax.engine.rules.definition;

import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Set;

/**
 * The date of a mandatory valuation, the capital-gains part whose disposals take it, the indexation bounds used
 * when the instrument was not listed on that date, and how exchange quotes are chosen (W-586d, W-599, W-590, D-1513).
 */
public record GrandfatheredCost(LocalDate valuedOn, CapitalGainsPart part, TaxYearId indexedToYear,
                                LocalDate indexedFromDate, Set<String> indexedAcquisitions,
                                AcrossExchanges acrossExchanges, boolean lastTradedBefore) implements RuleDefinition {

    public enum AcrossExchanges {
        HIGHEST
    }

    public GrandfatheredCost {
        Objects.requireNonNull(valuedOn);
        Objects.requireNonNull(part);
        Objects.requireNonNull(indexedToYear);
        Objects.requireNonNull(indexedFromDate);
        indexedAcquisitions = Set.copyOf(Objects.requireNonNull(indexedAcquisitions));
        Objects.requireNonNull(acrossExchanges);
    }
}
