package com.thiru.wealthlens.tax.engine.rules.definition;

import java.util.Set;

/**
 * The furnished particulars that may lower the tax an employer deducts from salary; any other may only raise it (2025
 * s.392(4)(b); 1961 s.192(2B) proviso as substituted by the Finance (No. 2) Act, 2024 s.50; W-454b2, D-1225).
 *
 * <p>Data because the list differs by year: under the 1961 Act the arrears relief of s.192(2A) sits outside the proviso,
 * and the 2025 Act names only the house-property loss and the tax deducted and collected.
 *
 * @param kinds the particulars that may lower the deduction in this version
 */
public record LoweringParticulars(Set<FurnishedParticular> kinds) implements RuleDefinition {

    public LoweringParticulars {
        if (kinds == null || kinds.isEmpty()) {
            throw new IllegalArgumentException("The particulars that may lower a salary deduction list at least one");
        }
        kinds = Set.copyOf(kinds);
    }
}
