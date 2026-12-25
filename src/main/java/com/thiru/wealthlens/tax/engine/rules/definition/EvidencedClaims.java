package com.thiru.wealthlens.tax.engine.rules.definition;

import java.util.Set;

/**
 * The claims an employer may require evidence for before counting them in the deduction from salary (2025 s.392(5)(b),
 * Income-tax Rules, 2026 r.205(2) Table; 1961 r.26C(2) Table; W-454d).
 *
 * <p>Data because the table is the Rules' and may gain or lose a row in any year; a claim not listed is taken on the
 * employee's word for the whole year.
 *
 * @param claims the table's rows in this version
 */
public record EvidencedClaims(Set<EvidencedClaim> claims) implements RuleDefinition {

    public EvidencedClaims {
        if (claims == null || claims.isEmpty()) {
            throw new IllegalArgumentException("The claims an employer may require evidence for list at least one");
        }
        claims = Set.copyOf(claims);
    }
}
