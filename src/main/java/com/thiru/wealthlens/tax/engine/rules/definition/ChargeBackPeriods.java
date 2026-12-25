package com.thiru.wealthlens.tax.engine.rules.definition;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * What a row of {@code RS-CG-CHARGEBACK} says of a house-reinvestment exemption charged back: for each event, the date its
 * period runs from and how many months it lasts (2025 s.86(6), (7); 1961 s.54F(2), (3); W-088i3).
 *
 * <p>The events, the dates they are counted from and the periods are the law's, so they are data: a change in any of them
 * is a new version of the row, not a code change. The event is the entered fact's own name, passed through.
 *
 * @param periods one period per event, none named twice
 */
public record ChargeBackPeriods(List<Period> periods) implements RuleDefinition {

    /** The date a period is counted from. */
    public enum Anchor {
        /** The original asset's transfer. */
        ORIGINAL_TRANSFER,
        /** The new house's purchase or construction. */
        NEW_HOUSE
    }

    /**
     * The period within which {@code event} charges the exemption back.
     *
     * @param event the event, as the entered fact names it
     * @param from the date the period is counted from
     * @param months how many calendar months it lasts
     */
    public record Period(String event, Anchor from, int months) {

        public Period {
            if (event == null || event.isBlank() || from == null || months <= 0) {
                throw new IllegalArgumentException("A charge-back period needs an event, the date it runs from and"
                        + " positive months, but was " + event + ", " + from + ", " + months);
            }
        }
    }

    public ChargeBackPeriods {
        if (periods == null || periods.isEmpty()) {
            throw new IllegalArgumentException("A charge-back row needs at least one period");
        }
        periods = List.copyOf(periods);
        Set<String> events = new HashSet<>();
        for (Period period : periods) {
            if (!events.add(period.event())) {
                throw new IllegalArgumentException("A charge-back row names the event " + period.event() + " twice");
            }
        }
    }

    /** The period {@code event} is charged back within; empty where the row gives none. */
    public Optional<Period> periodFor(String event) {
        return periods.stream().filter(period -> period.event().equals(event)).findFirst();
    }
}
