package com.thiru.wealthlens.tax.engine.rules.definition;

import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The gifts whose income stays the giver's (2025 s.99(1)(a)(ii), (b); 1961 s.64(1)(iv), (vi); W-968). Which relations these are is the
 * law's, so one it adds or drops is a new version of the row; the relations are {@code portfolio}'s own names, passed through.
 *
 * @param relationships what the receiver was to the giver on the day of the gift; at least one
 * @param givenFrom for a relation that counts only for an asset given from a day on, that day; may be empty
 */
public record GiverTaxedGifts(Set<String> relationships, Map<String, LocalDate> givenFrom) implements RuleDefinition {

    public GiverTaxedGifts {
        if (relationships == null || relationships.isEmpty() || relationships.stream().anyMatch(name -> name == null || name.isBlank())) {
            throw new IllegalArgumentException("A row of gifts taxed on their giver must name at least one relationship");
        }
        if (givenFrom == null || !relationships.containsAll(givenFrom.keySet()) || givenFrom.values().stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("A row of gifts taxed on their giver dates only relationships it lists, each with a date");
        }
        relationships = Set.copyOf(relationships);
        givenFrom = Map.copyOf(givenFrom);
    }

    /** Whether the income of what was given to a {@code relationship} on {@code givenOn} is the giver's. */
    public boolean isGiversIncome(String relationship, LocalDate givenOn) {
        return relationships.contains(relationship)
                && (!givenFrom.containsKey(relationship) || !givenOn.isBefore(givenFrom.get(relationship)));
    }
}
