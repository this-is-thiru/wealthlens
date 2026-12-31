package com.thiru.wealthlens.tax.engine.api;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.List;
import java.util.Optional;

/**
 * A fact the entries do not settle, supposed true for the most that could count, and what that would do to the year's plan (W-942):
 * today's plan followed all the same, against the plan worked out again.
 *
 * @param rule the row it counts under, or the rows a payment fills, joined by {@code " + "}
 * @param supposed the sum supposed: the least that counts in full, or for income what was reported and not entered
 * @param location for house rent allowance with no home entered, the location supposed; empty otherwise
 * @param withoutMoney the plan that puts no money aside
 * @param withMoney the plan that may put money aside
 * @param putAsideForNothing what today's plan would have the person put aside beyond what the new one does
 * @param mistakes what people get wrong about it, as the year's claim catalogue words it; none for income
 */
public record WeighedFact(Kind kind, String rule, Money supposed, Optional<String> location, Outcome withoutMoney, Outcome withMoney,
        Money putAsideForNothing, List<String> mistakes) {

    public WeighedFact {
        mistakes = List.copyOf(mistakes);
    }

    /** What kind of fact it is. */
    public enum Kind {
        /** Rent paid for a home. */
        RENT,
        /** A payment already made. */
        PAYMENT,
        /** Income reported by somebody else. */
        INCOME
    }

    /**
     * One plan, were the fact true.
     *
     * @param regime the regime of the new plan
     * @param following the bill if today's plan is followed all the same
     * @param best the bill under the new plan
     * @param putAside what the new plan puts aside
     */
    public record Outcome(String regime, Money following, Money best, Money putAside) {

        public Money taxAtStake() {
            return following.minus(best);
        }
    }

    /** The most tax following today's plan could cost. */
    public Money taxAtStake() {
        return Money.max(withoutMoney.taxAtStake(), withMoney.taxAtStake());
    }

    public boolean changesThePlan() {
        return taxAtStake().isGreaterThan(Money.ZERO) || putAsideForNothing.isGreaterThan(Money.ZERO);
    }
}
