package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.YearPlan;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * How a draft's plan differs from the one the person follows, and what caused it (W-945), worked out on every request.
 *
 * @param asOf the day it was worked out on
 * @param revision the draft revision it read
 * @param kept the plan followed; empty where none is kept
 * @param withoutMoney the two plans' sets that put no money aside, compared; empty where none is kept
 * @param withMoney the same for the sets that may put money aside
 * @param causes what moved the plan, each worked out by itself in this order; their figures add up to the whole change
 * @param says why there is nothing to compare, that nothing changed, or that the causes cannot be told; empty where the causes say it
 * @param notIncluded what the comparison does not take into account
 */
public record DraftPlanChanges(LocalDate asOf, int revision, Optional<Kept> kept, Optional<SetChange> withoutMoney,
        Optional<SetChange> withMoney, List<Cause> causes, Optional<String> says, List<String> notIncluded) {

    public DraftPlanChanges {
        causes = List.copyOf(causes);
        notIncluded = List.copyOf(notIncluded);
    }

    /** When the plan followed was kept, in UTC, and the draft revision it read. */
    public record Kept(LocalDateTime at, int revision) {
    }

    /**
     * One of a plan's sets, then and now.
     *
     * @param billThen the bill under the plan followed when it was kept; today's bill then, where it held no set
     * @param then the set; empty where the draft was already best
     */
    public record SetChange(Money billThen, Money billNow, Optional<DraftPlan.StepSet> then, Optional<DraftPlan.StepSet> now,
            List<StepChange> steps) {

        public SetChange {
            steps = List.copyOf(steps);
        }
    }

    /**
     * A step that differs.
     *
     * @param code as {@link DraftPlan.Step#code}; empty for the houses and the set-off order, whose choices the sets themselves show
     * @param plainName what a page calls it
     * @param before what was to be paid; empty for a step that is no payment
     */
    public record StepChange(YearPlan.Kind kind, Optional<String> code, String plainName, How how, Optional<Money> before,
            Optional<Money> after) {
    }

    /** How a step differs. */
    public enum How {
        ADDED,
        GONE,
        /** Another amount, regime, choice of houses or order. */
        CHANGED
    }

    /**
     * One cause, and what it did by itself.
     *
     * @param entries for {@code ENTRIES}, the parts of the draft that differ, as a patch names them; otherwise empty
     * @param asItStands how much it raised the bill of the draft as it stands; below nil where it lowered it
     * @param withoutMoney how much it raised the best bill with no money put aside
     * @param withMoney how much it raised the best bill where money may be put aside
     * @param steps the steps it changed where no money is put aside
     * @param stepsWithMoney the steps it changed where money may be
     */
    public record Cause(Kind kind, String says, List<String> entries, Money asItStands, Money withoutMoney, Money withMoney,
            List<StepChange> steps, List<StepChange> stepsWithMoney) {

        public Cause {
            entries = List.copyOf(entries);
            steps = List.copyOf(steps);
            stepsWithMoney = List.copyOf(stepsWithMoney);
        }
    }

    /** What can move a plan, in the order each is worked out. */
    public enum Kind {
        TAX_RULES,
        TRADES,
        PROFILE,
        ENTRIES,
        DECISIONS,
        DAYS_PASSED
    }
}
