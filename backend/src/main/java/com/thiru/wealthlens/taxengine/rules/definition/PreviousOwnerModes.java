package com.thiru.wealthlens.taxengine.rules.definition;

import java.util.Set;

/**
 * The modes of acquisition that cost a sold asset at its previous owner's cost and count that owner's holding and
 * improvements as the seller's (2025 s.73(1) Table Sl. 1, s.2(101)(c)(B)(I); 1961 s.49(1), s.2(42A) Explanation 1(i)(b);
 * W-226). Which modes these are is the law's, so a mode it adds or drops is a new version of the row, not code; the
 * modes are {@code portfolio}'s own names, passed through.
 *
 * @param modes the acquisition modes the previous owner's facts stand for; at least one
 */
public record PreviousOwnerModes(Set<String> modes) implements RuleDefinition {

    public PreviousOwnerModes {
        if (modes == null || modes.isEmpty() || modes.stream().anyMatch(mode -> mode == null || mode.isBlank())) {
            throw new IllegalArgumentException("A previous-owner row must name at least one acquisition mode");
        }
        modes = Set.copyOf(modes);
    }

    /** Whether an asset acquired by {@code mode} is costed and held as its previous owner's. */
    public boolean isPreviousOwnersFor(String mode) {
        return modes.contains(mode);
    }
}
