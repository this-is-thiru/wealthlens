package com.thiru.wealthlens.tax.engine.api;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.List;

/**
 * The year's elections resolved together on the same inputs (W-394, D-1147): the regime, which houses are specified as
 * self-occupied (2025 s.21(6), (7)(a); 1961 s.23(2), (4)) and the order the other heads absorb a loss (2025 s.109(1); 1961
 * s.71). For each, the choice that costs least and every choice priced, each at its best combination with the others
 * (D-236). Advice: the computation stays as entered, since these choices are the assessee's to make in the return.
 *
 * @param elections the regime, then the houses, then the set-off order
 * @param standings how every regime of the year stands for the person, a barred one with its reason (W-082e)
 */
public record ElectionComparison(List<Resolved> elections, List<RegimeStanding> standings) {

    public ElectionComparison {
        elections = List.copyOf(elections);
        standings = List.copyOf(standings);
    }

    /**
     * One election resolved.
     *
     * @param election what it chooses: {@code REGIME}, {@code HOUSES} or {@code SET_OFF_ORDER}
     * @param chosen the cheapest choice, described
     * @param mode how it was chosen, as the engine names it
     * @param priced every choice, described, with the net payable it gives
     */
    public record Resolved(String election, String chosen, String mode, List<Priced> priced) {

        public Resolved {
            priced = List.copyOf(priced);
        }
    }

    /**
     * One choice and the net payable it gives.
     *
     * @param ownResidences for {@code HOUSES}, the houses it specifies, by position in the entered facts from 0; otherwise empty
     * @param absorptionOrder for {@code SET_OFF_ORDER}, the heads in the order they absorb a loss, by code; otherwise empty
     */
    public record Priced(String choice, Money bill, List<Integer> ownResidences, List<String> absorptionOrder) {

        public Priced {
            ownResidences = List.copyOf(ownResidences);
            absorptionOrder = List.copyOf(absorptionOrder);
        }
    }
}
