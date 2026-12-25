package com.thiru.wealthlens.tax.engine.rules.definition;

import com.thiru.wealthlens.tax.engine.rules.condition.Condition;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;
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
        for (Band band : bands) {
            if (band.beforeIndexing().isPresent() && bands.stream().noneMatch(other -> other.name().equals(band.beforeIndexing().get())
                    && other.part().equals(band.part()) && other.percent().isPresent())) {
                throw new IllegalArgumentException(band.name() + " names " + band.beforeIndexing().get()
                        + " for its gains before indexation, which is no band of its part with a rate");
            }
        }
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
     * @param beforeIndexing the band that takes a sale's gain before indexation instead, where its tax there is less
     */
    public record Band(String name, CapitalGainsPart part, List<Condition> when, Basis basis, Optional<Rate> percent,
            Optional<String> beforeIndexing) {

        public Band {
            if (name == null || name.isBlank() || part == null || when == null || basis == null || percent == null
                    || beforeIndexing == null) {
                throw new IllegalArgumentException("A band needs its name, part, conditions, basis and rate or none");
            }
            if (percent.isPresent() != (basis == Basis.PERCENT)) {
                throw new IllegalArgumentException("A band states a rate exactly when its basis is PERCENT, but " + name + " is " + basis
                        + " with " + percent);
            }
            if (beforeIndexing.isPresent() && percent.isEmpty()) {
                throw new IllegalArgumentException(name + " compares its tax with that before indexation, so it needs a rate");
            }
            when = List.copyOf(when);
        }
    }
}
