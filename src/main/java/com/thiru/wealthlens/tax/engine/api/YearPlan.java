package com.thiru.wealthlens.tax.engine.api;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.List;
import java.util.Optional;

/**
 * What the person can still do about the year's tax (W-940), and which of it works best together (W-941): each a full computation
 * against the inputs as they stand, never savings added up.
 *
 * @param bill the bill as the inputs stand, before credits, interest and fees
 * @param steps each step that saves tax by itself in some regime: the regime, the houses, the set-off order, then the payments
 * @param withoutMoney the choices that together save most with no money put aside; empty where none saves
 * @param withMoney the choices and payments that together save most, with the least money put aside that does; empty where putting money
 *     aside saves nothing more
 * @param turnedDown the steps the person will not take, which are in neither set
 */
public record YearPlan(Money bill, List<Step> steps, Optional<StepSet> withoutMoney, Optional<StepSet> withMoney,
        List<TurnedDown> turnedDown) {

    public YearPlan {
        steps = List.copyOf(steps);
        turnedDown = List.copyOf(turnedDown);
    }

    /** What works best together, without the steps priced alone (W-945). */
    public record Best(Money bill, Optional<StepSet> withoutMoney, Optional<StepSet> withMoney) {
    }

    /**
     * A step the person will not take (W-944).
     *
     * @param takingItBackSaves how much lower the best bill would be were this one step allowed again, the others still turned down
     */
    public record TurnedDown(PlannedStep step, Money takingItBackSaves) {
    }

    /**
     * One step taken alone.
     *
     * @param rule the row it turns on, or the rows a payment fills, joined by {@code " + "}
     * @param moneyUse for a payment, what it does with the money, as the year's claim catalogue names it; empty where none is paid
     * @param under the regimes it saves tax in
     */
    public record Step(Kind kind, String rule, Optional<String> moneyUse, List<Under> under) {

        public Step {
            under = List.copyOf(under);
        }

        public PlannedStep planned() {
            return new PlannedStep(kind, kind == Kind.REGIME ? under.getFirst().regime() : rule);
        }
    }

    /** What a step changes. */
    public enum Kind {
        /** The regime the tax is computed under. */
        REGIME,
        /** Which houses are specified as the person's own residences. */
        HOUSES,
        /** The order in which the other heads absorb a loss. */
        SET_OFF_ORDER,
        /** A sum paid by the year's last day. */
        PAYMENT
    }

    /**
     * A step in one regime.
     *
     * @param regime the regime; for a change of regime, the one moved to
     * @param amountToPay what is paid; nil where nothing is
     * @param taxSaved the fall in that regime's bill; for a change of regime, the fall from the bill as the inputs stand
     * @param bill that regime's bill with the step taken
     * @param ownResidences for the houses, those specified, by position in the entered facts from 0; otherwise empty
     * @param absorptionOrder for the set-off order, the heads by code; otherwise empty
     */
    public record Under(String regime, Money amountToPay, Money taxSaved, Money bill, List<Integer> ownResidences,
            List<String> absorptionOrder) {

        public Under {
            ownResidences = List.copyOf(ownResidences);
            absorptionOrder = List.copyOf(absorptionOrder);
        }
    }

    /**
     * Steps taken together.
     *
     * @param regime the regime they are worked out in
     * @param ownResidences the houses to specify, by position from 0; empty where they stay as entered
     * @param absorptionOrder the order to set a loss off in; empty where it stays as it is
     * @param payments what is paid, each above nil
     * @param bill the bill with every step taken
     * @param taxSaved the fall from the bill as the inputs stand
     */
    public record StepSet(String regime, Optional<List<Integer>> ownResidences, Optional<List<String>> absorptionOrder,
            List<Payment> payments, Money bill, Money taxSaved) {

        public StepSet {
            payments = List.copyOf(payments);
        }
    }

    /** A sum paid under a rule. */
    public record Payment(String rule, Money amount) {
    }
}
