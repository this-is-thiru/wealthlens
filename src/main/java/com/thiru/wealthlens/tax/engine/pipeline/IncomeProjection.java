package com.thiru.wealthlens.tax.engine.pipeline;

import java.util.Set;

/** The input buckets left out of each head in a temporary recomputation; positions refer to the unchanged input list. */
public record IncomeProjection(Set<Integer> excludedCapitalGains, Set<Integer> excludedOtherSources) {

    public static final IncomeProjection ALL = new IncomeProjection(Set.of(), Set.of());

    public IncomeProjection {
        if (excludedCapitalGains == null || excludedOtherSources == null
                || excludedCapitalGains.stream().anyMatch(index -> index == null || index < 0)
                || excludedOtherSources.stream().anyMatch(index -> index == null || index < 0)) {
            throw new IllegalArgumentException("Income projection needs non-negative bucket positions for both heads");
        }
        excludedCapitalGains = Set.copyOf(excludedCapitalGains);
        excludedOtherSources = Set.copyOf(excludedOtherSources);
    }
}
