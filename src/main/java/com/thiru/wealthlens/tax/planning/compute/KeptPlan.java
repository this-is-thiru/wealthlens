package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.PlannedStep;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * What of a plan is kept to compare a later one with (W-945).
 *
 * @param turnedDown the steps it was worked out without
 * @param houses the draft's houses then, in the order its inputs hold them
 */
record KeptPlan(DraftPlan.Today today, Optional<DraftPlan.StepSet> withoutMoney, Optional<DraftPlan.StepSet> withMoney,
        Set<PlannedStep> turnedDown, List<DraftElectionComparison.House> houses) {

    KeptPlan {
        turnedDown = Set.copyOf(turnedDown);
        houses = List.copyOf(houses);
    }
}
