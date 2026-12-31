package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.RegimeComparison;
import com.thiru.wealthlens.tax.engine.api.RegimeElectionDue;
import com.thiru.wealthlens.tax.engine.api.TaxCalculator;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.api.TaxOptimiser;
import com.thiru.wealthlens.tax.engine.api.YearPlan;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.workspace.DraftEntryIds;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.OnboardingStep;
import java.time.Clock;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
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

    private final DraftService draftService;
    private final EngineInputsAssembler assembler;
    private final TaxCalculator taxCalculator;
    private final TaxOptimiser taxOptimiser;
    private final TaxLaw taxLaw;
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
        if (!owned.draft().getStatus().isEditable()) {
            return new DraftPlan(today, revision, standing(inputs, taxCalculator.compute(inputs).figures().bill()), List.of(),
                    Optional.empty(), Optional.empty(), List.of(), List.of(), List.of(), Optional.of(CLOSED), coarse, says, notIncluded);
        }
        YearPlan plan = taxOptimiser.planYear(inputs);
        Reading reading = new Reading(inputs, owned.entryIds(), regimeDeadlines(inputs));
        return new DraftPlan(today, revision, standing(inputs, plan.bill()), plan.steps().stream().map(step -> step(step, reading)).toList(),
                plan.withoutMoney().map(set -> set(set, reading)), plan.withMoney().map(set -> set(set, reading)),
                instalments(inputs, today), checkFirst(email, owned, inputs),
                PlanAssumptions.of(inputs.entered(), owned.inputs().onboarding().answered()), Optional.empty(), coarse, says, notIncluded);
    }

    /** What the engine's plan is read back with: the draft's ids and names, and the day each move of regime closes. */
    private record Reading(EngineInputs inputs, DraftEntryIds.EntryIds entries, Map<String, LocalDate> regimeDeadlines) {

        List<DraftElectionComparison.House> houses(List<Integer> positions) {
            return positions.stream().map(entries.houses()::get).map(house -> new DraftElectionComparison.House(house.id(), house.name())).toList();
        }

        Optional<LocalDate> moveBy(String regime) {
            return Optional.ofNullable(regimeDeadlines.get(regime));
        }
    }

    private Map<String, LocalDate> regimeDeadlines(EngineInputs inputs) {
        return taxCalculator.regimeElection(inputs).stream().filter(due -> due.by().isPresent())
                .collect(Collectors.toMap(RegimeElectionDue::regime, due -> due.by().orElseThrow()));
    }

    private DraftPlan.Today standing(EngineInputs inputs, Money bill) {
        return new DraftPlan.Today(inputs.regime().value(), regimeName(inputs, inputs.regime().value()), bill);
    }

    private DraftPlan.Step step(YearPlan.Step step, Reading reading) {
        EngineInputs inputs = reading.inputs();
        String movesTo = step.under().getFirst().regime();
        Optional<LocalDate> by = switch (step.kind()) {
            case REGIME -> reading.moveBy(movesTo);
            case PAYMENT -> Optional.of(inputs.temporal().taxYearEnd());
            case HOUSES, SET_OFF_ORDER -> Optional.empty();
        };
        String plainName = step.kind() == YearPlan.Kind.REGIME ? regimeName(inputs, movesTo) : taxLaw.ruleName(inputs.taxYear(), step.rule());
        return new DraftPlan.Step(step.kind(), step.rule(), plainName, step.moneyUse(), by, step.under().stream()
                .map(under -> new DraftPlan.Under(under.regime(), regimeName(inputs, under.regime()), under.amountToPay(), under.taxSaved(),
                        under.bill(), reading.houses(under.ownResidences()), under.absorptionOrder())).toList());
    }

    private DraftPlan.StepSet set(YearPlan.StepSet set, Reading reading) {
        EngineInputs inputs = reading.inputs();
        boolean moves = !set.regime().equals(inputs.regime().value());
        return new DraftPlan.StepSet(set.regime(), regimeName(inputs, set.regime()), moves,
                moves ? reading.moveBy(set.regime()) : Optional.empty(), set.ownResidences().map(reading::houses), set.absorptionOrder(),
                set.payments().stream().map(payment -> new DraftPlan.Payment(payment.rule(), taxLaw.ruleName(inputs.taxYear(), payment.rule()),
                        payment.amount(), inputs.temporal().taxYearEnd())).toList(),
                set.payments().stream().map(YearPlan.Payment::amount).reduce(Money.ZERO, Money::plus), set.bill(), set.taxSaved());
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
                        .map(item -> new DraftPlan.Check(regime, regimeName(inputs, regime), item)).toList())
                .filter(checks -> !checks.isEmpty()).findFirst().stream().flatMap(List::stream);
        Stream<DraftPlan.Check> income = completenessService.omittedIncome(inputs,
                        departmentFiguresService.confirmedAisItemsIfEnabled(email, owned.draft())).stream()
                .map(item -> new DraftPlan.Check(standing, regimeName(inputs, standing), item));
        return Stream.concat(rent, income).toList();
    }

    private String regimeName(EngineInputs inputs, String regime) {
        return taxLaw.regimeName(inputs.taxYear(), regime);
    }
}
