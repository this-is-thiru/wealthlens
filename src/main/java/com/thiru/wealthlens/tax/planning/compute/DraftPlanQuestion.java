package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.WeighedFact;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.workspace.OnboardingStep;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * The one missing fact that could change a draft's plan most (W-942), worked out on every request and stored nowhere.
 *
 * @param asOf the day it was worked out on
 * @param revision the draft revision it read
 * @param ask the question; empty where no answer that can be measured would change the plan
 * @param next where nothing is asked, the first unanswered part of the draft whose effect is not measured; empty once all are answered
 * @param says where nothing is asked, why
 * @param notIncluded what the question does not take into account
 */
public record DraftPlanQuestion(LocalDate asOf, int revision, Optional<Question> ask, Optional<OnboardingStep> next, Optional<String> says,
        List<String> notIncluded) {

    public DraftPlanQuestion {
        notIncluded = List.copyOf(notIncluded);
    }

    /**
     * What to ask, and what its answer could change: every figure is for the most that could count, so "up to".
     *
     * @param rule the row the fact counts under
     * @param plainName what a page calls that row
     * @param asks the question itself
     * @param step the part of the draft that answers it; marking that part answered stops the question, but for income reported by others
     * @param supposed the sum supposed
     * @param location for house rent allowance with no home entered, the location supposed; empty otherwise
     * @param taxAtStake the most tax that following today's plan could cost
     * @param putAsideForNothing what today's plan would have the person put aside without need
     * @param withoutMoney the plan that puts no money aside, were it true
     * @param withMoney the plan that may put money aside, were it true
     * @param mistakes what people get wrong about it
     */
    public record Question(WeighedFact.Kind kind, String rule, String plainName, String asks, OnboardingStep step, Money supposed,
            Optional<String> location, Money taxAtStake, Money putAsideForNothing, IfSo withoutMoney, IfSo withMoney,
            List<String> mistakes) {

        public Question {
            mistakes = List.copyOf(mistakes);
        }
    }

    /**
     * One plan, were the fact true.
     *
     * @param followingToday the bill if today's plan is followed all the same
     * @param bill the bill under the new plan, in {@code regime}
     * @param putAside what the new plan puts aside
     */
    public record IfSo(String regime, String regimeName, Money followingToday, Money bill, Money putAside) {
    }
}
