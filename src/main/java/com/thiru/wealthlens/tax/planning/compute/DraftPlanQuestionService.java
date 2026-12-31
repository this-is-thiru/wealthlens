package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.api.TaxOptimiser;
import com.thiru.wealthlens.tax.engine.api.WeighedFact;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.OnboardingStep;
import java.time.Clock;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Asks for the one missing fact that could change a draft's plan most (W-942). */
@Service
@Transactional
@RequiredArgsConstructor
public class DraftPlanQuestionService {

    static final String ASKS_RENT = "Did you pay rent this year for a home that is not entered here?";

    static final String ASKS_PAYMENT = "Have you already paid anything this year that counts as “%s” and is not entered here?";

    static final String ASKS_INCOME = "The tax department shows income under “%s” that is not entered here. Is it yours?";

    static final String NOTHING_CHANGES_THE_PLAN = "No missing fact that can be measured would change the plan";

    static final String PAY_COMES_FIRST = "Your pay comes first: without it nothing else can be measured";

    /** Stated with every question beyond what every computation states. */
    private static final List<String> NOT_INCLUDED = List.of(
            "Each fact is supposed by itself, for the most that could count; a smaller sum, or two facts together, can change the plan"
                    + " otherwise",
            "Income nobody reported and home-loan interest have no upper figure, so what they would change is not measured",
            "Interest for paying late and fees for filing late are left out of every bill");

    /** The parts whose missing facts are weighed. */
    private static final Set<OnboardingStep> WEIGHED = EnumSet.of(OnboardingStep.PAY_STRUCTURE_AND_RENT,
            OnboardingStep.INVESTMENTS_AND_INSURANCE);

    private final DraftService draftService;
    private final EngineInputsAssembler assembler;
    private final TaxOptimiser taxOptimiser;
    private final TaxLaw taxLaw;
    private final DraftCompletenessService completenessService;
    private final DepartmentFiguresService departmentFiguresService;
    private final PlanDecisionRepository decisionRepository;
    private final Clock clock;

    /**
     * @throws IllegalArgumentException if the draft is not this account's, is not ready to compute, or its year is not worked out
     */
    public DraftPlanQuestion question(String email, String draftId) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        LocalDate today = LocalDate.now(clock);
        EngineInputs inputs = assembler.assembleAsItStands(email, owned, today).inputs();
        int revision = owned.draft().getCurrentRevision();
        if (!owned.draft().getStatus().isEditable()) {
            return nothing(today, revision, Optional.empty(), DraftPlanService.CLOSED);
        }
        Set<OnboardingStep> answered = owned.inputs().onboarding().answered();
        if (inputs.entered().employments().isEmpty() && !answered.contains(OnboardingStep.PAY)) {
            return nothing(today, revision, Optional.of(OnboardingStep.PAY), PAY_COMES_FIRST);
        }
        List<WeighedFact> facts = taxOptimiser.weighFacts(inputs,
                PlanDecision.turnedDown(decisionRepository.findByDraftIdOrderByDecidedAtAscIdAsc(draftId)), DraftOnboardingService.openFamilies(answered),
                completenessService.reportedNotEntered(inputs, departmentFiguresService.confirmedAisItemsIfEnabled(email, owned.draft())));
        if (facts.isEmpty()) {
            return nothing(today, revision, EnumSet.complementOf(EnumSet.copyOf(WEIGHED)).stream()
                    .filter(step -> !answered.contains(step)).findFirst(), NOTHING_CHANGES_THE_PLAN);
        }
        return new DraftPlanQuestion(today, revision, Optional.of(asked(inputs, facts.getFirst())), Optional.empty(), Optional.empty(),
                notIncluded());
    }

    private static DraftPlanQuestion nothing(LocalDate today, int revision, Optional<OnboardingStep> next, String says) {
        return new DraftPlanQuestion(today, revision, Optional.empty(), next, Optional.of(says), notIncluded());
    }

    private static List<String> notIncluded() {
        return Stream.concat(NOT_INCLUDED.stream(), DraftComputationService.NOT_INCLUDED.stream()).toList();
    }

    private DraftPlanQuestion.Question asked(EngineInputs inputs, WeighedFact fact) {
        String plainName = taxLaw.ruleName(inputs.taxYear(), fact.rule());
        String asks = switch (fact.kind()) {
            case RENT -> ASKS_RENT;
            case PAYMENT -> ASKS_PAYMENT.formatted(plainName);
            case INCOME -> ASKS_INCOME.formatted(plainName);
        };
        OnboardingStep step = switch (fact.kind()) {
            case RENT -> OnboardingStep.PAY_STRUCTURE_AND_RENT;
            case PAYMENT -> OnboardingStep.INVESTMENTS_AND_INSURANCE;
            case INCOME -> OnboardingStep.OTHER_INCOME_AND_PROPERTY;
        };
        return new DraftPlanQuestion.Question(fact.kind(), fact.rule(), plainName, asks, step, fact.supposed(), fact.location(),
                fact.taxAtStake(), fact.putAsideForNothing(), ifSo(inputs, fact.withoutMoney()), ifSo(inputs, fact.withMoney()),
                fact.mistakes());
    }

    private DraftPlanQuestion.IfSo ifSo(EngineInputs inputs, WeighedFact.Outcome outcome) {
        return new DraftPlanQuestion.IfSo(outcome.regime(), taxLaw.regimeName(inputs.taxYear(), outcome.regime()), outcome.following(),
                outcome.best(), outcome.putAside());
    }
}
