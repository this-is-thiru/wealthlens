package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.ElectionComparison;
import com.thiru.wealthlens.tax.engine.api.RegimeStanding;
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
public record DraftElectionComparison(List<ElectionComparison.Resolved> elections, List<RegimeStanding> standings,
        boolean coarse, Optional<String> says) {

    public DraftElectionComparison {
        elections = List.copyOf(elections);
        standings = List.copyOf(standings);
    }
}
