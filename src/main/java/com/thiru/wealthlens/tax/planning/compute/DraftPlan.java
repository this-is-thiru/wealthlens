package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.YearPlan;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.workspace.OnboardingStep;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * What the person can still do about a draft's year (W-940) and which of it works best together (W-941), worked out on every request and
 * stored nowhere.
 *
 * @param asOf the day it was worked out on; a step whose last day has passed is left out
 * @param revision the draft revision it read
 * @param today the year as the draft stands
 * @param steps each step that saves tax by itself, priced alone: their savings overlap and do not add up
 * @param withoutMoney the choices that together save most with no money put aside; empty where the draft is already best
 * @param withMoney the choices and payments that together save most, with the least money put aside; empty where putting money aside
 *     saves nothing more
 * @param decisions what the person decided about the steps, the earliest first; a step turned down is in neither set (W-944)
 * @param instalments the advance tax still to pay whose lateness would cost interest: interest avoided, never tax saved
 * @param checkFirst what the draft may be missing, to settle before acting on any figure here
 * @param assumed what the figures take as nil because the person has neither entered it nor said there is none; none once closed
 * @param closed why no step is offered, where the draft can no longer change
 * @param coarse whether any onboarding step is still unanswered
 * @param says while coarse, the year's sentence saying so
 * @param notIncluded what the plan does not take into account
 */
public record DraftPlan(LocalDate asOf, int revision, Today today, List<Step> steps, Optional<StepSet> withoutMoney,
        Optional<StepSet> withMoney, List<Decided> decisions, List<DraftCalendar.Entry> instalments, List<Check> checkFirst,
        List<Assumed> assumed, Optional<String> closed, boolean coarse, Optional<String> says, List<String> notIncluded) {

    public DraftPlan {
        steps = List.copyOf(steps);
        decisions = List.copyOf(decisions);
        instalments = List.copyOf(instalments);
        checkFirst = List.copyOf(checkFirst);
        assumed = List.copyOf(assumed);
        notIncluded = List.copyOf(notIncluded);
    }

    /**
     * What the person decided about a step.
     *
     * @param open whether the step still saves tax by itself; false once the draft shows it, or once it no longer helps
     * @param takingItBackSaves for a step turned down, how much lower the best bill would be with it allowed again; empty otherwise
     * @param says for a step marked done, that the draft does not show it yet
     */
    public record Decided(String id, YearPlan.Kind kind, String code, String plainName, PlanDecision.Choice decision, LocalDateTime decidedAt,
            boolean open, Optional<Money> takingItBackSaves, Optional<String> says) {
    }

    /**
     * A guess the figures rest on.
     *
     * @param step the part of the draft that settles it, by an entry or by marking it answered
     */
    public record Assumed(OnboardingStep step, String says) {
    }

    /** The regime the draft stands in and its bill, before anything already paid and before interest and fees. */
    public record Today(String regime, String regimeName, Money bill) {
    }

    /**
     * One step taken alone.
     *
     * @param code what a decision names the step by, with its kind
     * @param rule the row it turns on
     * @param plainName what a page calls it: that row, or for a change of regime the regime moved to
     * @param moneyUse for a payment, {@code PUT_ASIDE} or {@code SPENT}; empty where nothing is paid
     * @param by its last day; empty for a choice made in the return, which has no day of its own
     * @param under each regime it saves tax in
     */
    public record Step(YearPlan.Kind kind, String code, String rule, String plainName, Optional<String> moneyUse, Optional<LocalDate> by,
            List<Under> under) {

        public Step {
            under = List.copyOf(under);
        }
    }

    /**
     * A step in one regime.
     *
     * @param taxSaved the fall in that regime's bill, or for a change of regime the fall from today's
     * @param bill that regime's bill with the step taken, so a step in a regime dearer than today's shows itself
     * @param ownResidences for the houses, those to specify as own residences; otherwise empty
     * @param absorptionOrder for the set-off order, the heads by code; otherwise empty
     */
    public record Under(String regime, String regimeName, Money amountToPay, Money taxSaved, Money bill,
            List<DraftElectionComparison.House> ownResidences, List<String> absorptionOrder) {

        public Under {
            ownResidences = List.copyOf(ownResidences);
            absorptionOrder = List.copyOf(absorptionOrder);
        }
    }

    /**
     * Steps taken together.
     *
     * @param movesRegime whether the regime is another than today's
     * @param by the last day to move regime; empty where the regime stays, or the move has no day of its own
     * @param ownResidences the houses to specify; empty where they stay as entered
     * @param absorptionOrder the heads by code, in the order to set a loss off; empty where it stays as it is
     * @param putAside the payments added up
     * @param taxSaved today's bill less this one's
     */
    public record StepSet(String regime, String regimeName, boolean movesRegime, Optional<LocalDate> by,
            Optional<List<DraftElectionComparison.House>> ownResidences, Optional<List<String>> absorptionOrder, List<Payment> payments,
            Money putAside, Money bill, Money taxSaved) {

        public StepSet {
            payments = List.copyOf(payments);
        }
    }

    /**
     * Something the draft may be missing.
     *
     * @param regime the regime its worth is measured in: today's where it changes that bill, else the first other it changes
     */
    public record Check(String regime, String regimeName, DraftCompleteness.Item item) {
    }

    /** A sum to pay under a rule, and its last day. */
    public record Payment(String rule, String plainName, Money amount, LocalDate by) {
    }
}
