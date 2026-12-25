package com.thiru.wealthlens.tax.engine.input;

import com.thiru.wealthlens.tax.engine.rules.money.Money;

/**
 * A loss from intraday share trades carried forward from the tax year it arose, as earlier years left it (2025 s.113; 1961
 * s.73; W-620). Consumed, never remaining, as {@link CarriedCapitalLoss} is.
 *
 * @param loss the loss carried forward from that year
 * @param absorbedSince how much of it later years have already set off
 * @param determinedInReturnFiledInTime whether the loss was determined in a return filed under 2025 s.263(1) / 1961
 *     s.139(3); a loss that was not is not carried forward at all (2025 s.121; 1961 s.80)
 */
public record CarriedSpeculationLoss(Money loss, Money absorbedSince, boolean determinedInReturnFiledInTime) {

    public CarriedSpeculationLoss {
        if (loss == null || absorbedSince == null || loss.isLessThan(Money.ZERO) || absorbedSince.isLessThan(Money.ZERO)
                || absorbedSince.isGreaterThan(loss)) {
            throw new IllegalArgumentException("A carried intraday loss needs the loss and what later years set off of it, neither"
                    + " negative and the second at most the first; enter 0 where nil, but was " + loss + " and " + absorbedSince);
        }
    }

    /** The loss still to be set off. */
    public Money remaining() {
        return loss.minus(absorbedSince);
    }
}
