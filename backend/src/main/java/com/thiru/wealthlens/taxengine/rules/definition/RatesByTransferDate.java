package com.thiru.wealthlens.taxengine.rules.definition;

import com.thiru.wealthlens.taxengine.rules.condition.Condition;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxengine.rules.money.Rate;
import java.util.List;
import java.util.Optional;

/**
 * The flat rates of a year whose capital gains are taxed by the day of sale (Finance (No. 2) Act, 2024 ss.29 – 31; W-639).
 *
 * @param bands each group of gains with its rate, in the order a loss and the untaxed amount use them; a sale belongs to the first
 *     band it meets
 * @param exemptPart the part whose bands share the untaxed amount
 * @param exemptAmount how much of that part is untaxed, over its bands together
 */
public record RatesByTransferDate(List<Band> bands, CapitalGainsPart exemptPart, Money exemptAmount) implements RuleDefinition {

    public RatesByTransferDate {
        if (bands == null || bands.isEmpty() || exemptPart == null || exemptAmount == null) {
            throw new IllegalArgumentException("Rates by transfer date need at least one band, and the part and amount left untaxed");
        }
        bands = List.copyOf(bands);
    }

    /** How a band's gains are taxed. */
    public enum Basis {
        /** At the band's own rate. */
        PERCENT,
        /** With the rest of the person's income, so at no rate of its own. */
        SLAB,
        /** By a comparison a rate cannot state: a year with such a sale has no tax here. */
        NOT_WORKED_OUT
    }

    /**
     * One group of gains.
     *
     * @param name what the reader is shown
     * @param part the capital-gains part its sales fall in
     * @param when what else a sale must meet
     * @param percent the rate, exactly where the basis is {@link Basis#PERCENT}
     */
    public record Band(String name, CapitalGainsPart part, List<Condition> when, Basis basis, Optional<Rate> percent) {

        public Band {
            if (name == null || name.isBlank() || part == null || when == null || basis == null || percent == null) {
                throw new IllegalArgumentException("A band needs its name, part, conditions, basis and rate or none");
            }
            if (percent.isPresent() != (basis == Basis.PERCENT)) {
                throw new IllegalArgumentException("A band states a rate exactly when its basis is PERCENT, but " + name + " is " + basis
                        + " with " + percent);
            }
            when = List.copyOf(when);
        }
    }
}
