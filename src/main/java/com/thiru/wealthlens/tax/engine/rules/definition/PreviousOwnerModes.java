package com.thiru.wealthlens.tax.engine.rules.definition;

import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The modes of acquisition that cost a sold asset at its previous owner's cost and count that owner's holding and
 * improvements as the seller's (2025 s.73(1) Table Sl. 1, s.2(101)(c)(B)(I); 1961 s.49(1), s.2(42A) Explanation 1(i)(b);
 * W-226). Which modes these are is the law's, so a mode it adds or drops is a new version of the row, not code; the
 * modes are {@code portfolio}'s own names, passed through. A mode the law lists only for an asset received before a date
 * (1961 s.49(1)(iii)(b): a dissolution before 1-4-1987; W-453c) carries that date.
 *
 * @param modes the acquisition modes the previous owner's facts stand for; at least one
 * @param receivedBefore for a listed mode that stands only for an asset received before a date, that date; may be empty
 */
public record PreviousOwnerModes(Set<String> modes, Map<String, LocalDate> receivedBefore) implements RuleDefinition {

    public PreviousOwnerModes {
        if (modes == null || modes.isEmpty() || modes.stream().anyMatch(mode -> mode == null || mode.isBlank())) {
            throw new IllegalArgumentException("A previous-owner row must name at least one acquisition mode");
        }
        if (receivedBefore == null || !modes.containsAll(receivedBefore.keySet())
                || receivedBefore.values().stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("A previous-owner row dates only modes it lists, each with a date");
        }
        modes = Set.copyOf(modes);
        receivedBefore = Map.copyOf(receivedBefore);
    }

    /** Whether an asset acquired by {@code mode} on {@code receivedOn} is costed and held as its previous owner's. */
    public boolean isPreviousOwnersFor(String mode, LocalDate receivedOn) {
        return modes.contains(mode) && (!receivedBefore.containsKey(mode) || receivedOn.isBefore(receivedBefore.get(mode)));
    }
}
