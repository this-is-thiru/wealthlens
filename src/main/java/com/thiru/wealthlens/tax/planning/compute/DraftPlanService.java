package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.PlannedStep;
import com.thiru.wealthlens.tax.engine.api.RegimeComparison;
import com.thiru.wealthlens.tax.engine.api.TaxCalculator;
import com.thiru.wealthlens.tax.engine.api.TaxOptimiser;
import com.thiru.wealthlens.tax.engine.api.YearPlan;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.OnboardingStep;
import java.time.Clock;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A draft's plan: every step still open, and the steps that work best together (W-940, W-941). */
@Service
@Transactional
@RequiredArgsConstructor
public class DraftPlanService {

    /** Stated with every plan beyond what every computation states. */
    private static final List<String> NOT_INCLUDED = List.of(
            "Steps are priced one at a time and overlap, so their savings do not add up; each set is worked out as a whole",
            "With business income, a change of regime binds later years; only this year is priced",
            "A house loss carried to a later year is not priced, only this year's tax",
            "Money spent, such as on health cover, is priced as a step but is in neither set",
            "Moving pay between salary parts and selling shares or funds are not steps here",
            "The tax your employer deducts stays as entered; interest for paying late and fees for filing late are left out of every bill");

    static final String CLOSED = "This draft can no longer change, as it was filed or archived, so no step is offered";

    static final String DONE_NOT_SHOWN = "Marked done, but the draft does not show it yet, so the tax does not count it";

    private final DraftService draftService;
    private final EngineInputsAssembler assembler;
    private final TaxCalculator taxCalculator;
    private final TaxOptimiser taxOptimiser;
    private final PlanReader planReader;
    private final PlanDecisionRepository decisionRepository;
    private final DraftComputationService computationService;
    private final DraftCalendarService calendarService;
    private final DraftCompletenessService completenessService;
    private final DepartmentFiguresService departmentFiguresService;
    private final Clock clock;

    /**
     * @throws IllegalArgumentException if the draft is not this account's, is not ready to compute, or its year is not worked out
     */
    public DraftPlan plan(String email, String draftId) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        LocalDate today = LocalDate.now(clock);
        EngineInputs inputs = assembler.assembleAsItStands(email, owned, today).inputs();
        boolean coarse = !owned.inputs().onboarding().answered().containsAll(EnumSet.allOf(OnboardingStep.class));
        Optional<String> says = coarse
                ? Optional.of(computationService.coarseSentence(inputs.taxYear())) : Optional.empty();
        List<String> notIncluded = Stream.concat(NOT_INCLUDED.stream(), DraftComputationService.NOT_INCLUDED.stream()).toList();
        int revision = owned.draft().getCurrentRevision();
        List<PlanDecision> decided = decisionRepository.findByDraftIdOrderByDecidedAtAscIdAsc(draftId);
        if (!owned.draft().getStatus().isEditable()) {
            return new DraftPlan(today, revision, planReader.standing(inputs, taxCalculator.compute(inputs).figures().bill()), List.of(),
                    Optional.empty(), Optional.empty(), decisions(decided, inputs, Optional.empty()), List.of(), List.of(), List.of(),
                    Optional.of(CLOSED), coarse, says, notIncluded);
        }
        YearPlan plan = taxOptimiser.planYear(inputs, PlanDecision.turnedDown(decided));
        PlanReader.Reading reading = planReader.reading(inputs, PlanReader.housesOf(owned));
        return new DraftPlan(today, revision, planReader.standing(inputs, plan.bill()),
                plan.steps().stream().map(step -> planReader.step(step, reading)).toList(),
                plan.withoutMoney().map(set -> planReader.set(set, reading)), plan.withMoney().map(set -> planReader.set(set, reading)),
                decisions(decided, inputs, Optional.of(plan)), instalments(inputs, today), checkFirst(email, owned, inputs),
                PlanAssumptions.of(inputs.entered(), owned.inputs().onboarding().answered()), Optional.empty(), coarse, says, notIncluded);
    }

    /** Each decision, with where its step stands in {@code plan}; none where the draft can no longer change. */
    private List<DraftPlan.Decided> decisions(List<PlanDecision> decided, EngineInputs inputs, Optional<YearPlan> plan) {
        return decided.stream().map(decision -> {
            PlannedStep step = decision.step();
            boolean isOpen = plan.stream().flatMap(now -> now.steps().stream()).anyMatch(offered -> offered.planned().equals(step));
            Optional<Money> takingItBackSaves = plan.stream().flatMap(now -> now.turnedDown().stream())
                    .filter(turnedDown -> turnedDown.step().equals(step)).map(YearPlan.TurnedDown::takingItBackSaves).findFirst();
            Optional<String> says = isOpen && decision.getDecision() == PlanDecision.Choice.DONE ? Optional.of(DONE_NOT_SHOWN) : Optional.empty();
            return new DraftPlan.Decided(decision.getId(), step.kind(), step.code(), planReader.nameOf(inputs, step), decision.getDecision(),
                    decision.getDecidedAt(), isOpen, takingItBackSaves, says);
        }).toList();
    }

    /** The calendar's instalments not yet past whose lateness costs something, measured as the calendar measures them. */
    private List<DraftCalendar.Entry> instalments(EngineInputs inputs, LocalDate today) {
        LocalDate due = inputs.filing().dueDate();
        return calendarService.entries(inputs, due.isAfter(today) ? due : today).stream()
                .filter(entry -> entry.kind() == DraftCalendar.Kind.ADVANCE_TAX_INSTALMENT && !entry.on().isBefore(today)
                        && entry.costOfMissing().isGreaterThan(Money.ZERO)).toList();
    }

    /** Rent the draft does not reflect, which one regime may count and another not, and income the tax department shows that it lacks. */
    private List<DraftPlan.Check> checkFirst(String email, DraftService.OwnedDraft owned, EngineInputs inputs) {
        String standing = inputs.regime().value();
        Stream<DraftPlan.Check> rent = Stream.concat(Stream.of(standing), taxCalculator.compareRegimes(inputs).priced().stream()
                        .map(RegimeComparison.Priced::regime)).distinct()
                .map(regime -> completenessService.rentRoom(inputs.under(new RegimeCode(regime))).stream()
                        .map(item -> new DraftPlan.Check(regime, planReader.regimeName(inputs, regime), item)).toList())
                .filter(checks -> !checks.isEmpty()).findFirst().stream().flatMap(List::stream);
        Stream<DraftPlan.Check> income = completenessService.omittedIncome(inputs,
                        departmentFiguresService.confirmedAisItemsIfEnabled(email, owned.draft())).stream()
                .map(item -> new DraftPlan.Check(standing, planReader.regimeName(inputs, standing), item));
        return Stream.concat(rent, income).toList();
    }
}
