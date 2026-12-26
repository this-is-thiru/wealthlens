package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.ElectionComparison;
import com.thiru.wealthlens.tax.engine.api.RegimeStanding;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.workspace.DraftEntryIds;
import java.util.List;
import java.util.Optional;

/**
 * The regime, the houses specified as self-occupied and the set-off order priced together on a draft (W-394, D-1147), and
 * whether those figures are coarse — as {@link DraftRegimeComparison} labels the regimes alone. Advice: the draft is not
 * changed; the user enters the choice they make.
 *
 * @param elections each election with its cheapest choice and every choice priced
 * @param standings how every regime of the year stands for the person, a barred one with its reason (W-082e)
 * @param coarse whether any onboarding step is still unanswered
 * @param says while coarse, the year's sentence saying so
 */
public record DraftElectionComparison(List<Resolved> elections, List<RegimeStanding> standings,
        boolean coarse, Optional<String> says) {

    public DraftElectionComparison {
        elections = List.copyOf(elections);
        standings = List.copyOf(standings);
    }

    /** One election as the engine resolved it, its houses named as the draft names them (W-803). */
    public record Resolved(String election, String chosen, String mode, List<Priced> priced) {

        public Resolved {
            priced = List.copyOf(priced);
        }

        static Resolved of(ElectionComparison.Resolved resolved, DraftEntryIds.EntryIds entries) {
            return new Resolved(resolved.election(), resolved.chosen(), resolved.mode(),
                    resolved.priced().stream().map(priced -> Priced.of(priced, entries)).toList());
        }
    }

    /**
     * One choice and the net payable it gives.
     *
     * @param choice the choice in words; the cheapest one's equals {@code chosen}
     * @param ownResidences for {@code HOUSES}, the houses it specifies; otherwise empty
     * @param absorptionOrder for {@code SET_OFF_ORDER}, the heads in the order they absorb a loss, by code; otherwise empty
     */
    public record Priced(String choice, Money bill, List<House> ownResidences, List<String> absorptionOrder) {

        public Priced {
            ownResidences = List.copyOf(ownResidences);
            absorptionOrder = List.copyOf(absorptionOrder);
        }

        private static Priced of(ElectionComparison.Priced priced, DraftEntryIds.EntryIds entries) {
            return new Priced(priced.choice(), priced.bill(), priced.ownResidences().stream().map(entries.houses()::get)
                    .map(house -> new House(house.id(), house.name())).toList(), priced.absorptionOrder());
        }
    }

    /** A house property of the draft, by its id and the name the user gave it; no name where they gave none. */
    public record House(String id, Optional<String> name) {
    }
}
