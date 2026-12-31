package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.planning.workspace.OnboardingStep;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** What a plan takes as nil because the person has neither entered it nor said there is none (W-943). */
final class PlanAssumptions {

    static final String NO_PAY = "Pay: taken as none";
    static final String NO_RENT = "Rent: taken as none";
    static final String NO_EMPLOYER_FUNDS = "What your employer pays into provident and pension funds: taken as none";
    static final String NO_INVESTMENTS = "Investments and other payments that count: only what your pay shows";
    static final String NO_HEALTH_COVER = "Health cover: taken as none";
    static final String NO_OTHER_INCOME = "Income beyond pay: only what the portfolio shows";
    static final String NO_PROPERTY = "Houses owned: taken as none";

    private PlanAssumptions() {
    }

    static List<DraftPlan.Assumed> of(EnteredFacts entered, Set<OnboardingStep> answered) {
        List<DraftPlan.Assumed> assumed = new ArrayList<>();
        if (entered.employments().isEmpty()) {
            assumed.add(new DraftPlan.Assumed(OnboardingStep.PAY, NO_PAY));
        }
        if (entered.tenancies().isEmpty()) {
            assumed.add(new DraftPlan.Assumed(OnboardingStep.PAY_STRUCTURE_AND_RENT, NO_RENT));
        }
        if (entered.employerContributions().isEmpty()) {
            assumed.add(new DraftPlan.Assumed(OnboardingStep.EMPLOYER_FUNDS, NO_EMPLOYER_FUNDS));
        }
        if (entered.qualifyingPayments().isEmpty() && entered.lifeInsurancePolicies().isEmpty()) {
            assumed.add(new DraftPlan.Assumed(OnboardingStep.INVESTMENTS_AND_INSURANCE, NO_INVESTMENTS));
        }
        if (entered.healthPayments().isEmpty()) {
            assumed.add(new DraftPlan.Assumed(OnboardingStep.INVESTMENTS_AND_INSURANCE, NO_HEALTH_COVER));
        }
        if (entered.otherSourceItems().isEmpty()) {
            assumed.add(new DraftPlan.Assumed(OnboardingStep.OTHER_INCOME_AND_PROPERTY, NO_OTHER_INCOME));
        }
        if (entered.houseProperties().isEmpty()) {
            assumed.add(new DraftPlan.Assumed(OnboardingStep.OTHER_INCOME_AND_PROPERTY, NO_PROPERTY));
        }
        return assumed.stream().filter(taken -> !answered.contains(taken.step())).toList();
    }
}
