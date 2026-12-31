package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.PlannedStep;
import com.thiru.wealthlens.tax.engine.api.RegimeElectionDue;
import com.thiru.wealthlens.tax.engine.api.TaxCalculator;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.api.YearPlan;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Reads the engine's plan back in a draft's own words: its houses by id and name, and each regime and row by what a page calls it. */
@Component
@RequiredArgsConstructor
class PlanReader {

    private final TaxCalculator taxCalculator;
    private final TaxLaw taxLaw;

    /**
     * What a plan is read back with.
     *
     * @param houses the draft's houses, in the order the inputs hold them
     * @param regimeDeadlines the day each move of regime closes
     */
    record Reading(EngineInputs inputs, List<DraftElectionComparison.House> houses, Map<String, LocalDate> regimeDeadlines) {

        private List<DraftElectionComparison.House> named(List<Integer> positions) {
            return positions.stream().map(houses::get).toList();
        }

        private Optional<LocalDate> moveBy(String regime) {
            return Optional.ofNullable(regimeDeadlines.get(regime));
        }
    }

    Reading reading(EngineInputs inputs, List<DraftElectionComparison.House> houses) {
        return new Reading(inputs, houses, taxCalculator.regimeElection(inputs).stream().filter(due -> due.by().isPresent())
                .collect(Collectors.toMap(RegimeElectionDue::regime, due -> due.by().orElseThrow())));
    }

    static List<DraftElectionComparison.House> housesOf(DraftService.OwnedDraft owned) {
        return owned.entryIds().houses().stream().map(house -> new DraftElectionComparison.House(house.id(), house.name())).toList();
    }

    DraftPlan.Today standing(EngineInputs inputs, Money bill) {
        return new DraftPlan.Today(inputs.regime().value(), regimeName(inputs, inputs.regime().value()), bill);
    }

    DraftPlan.Step step(YearPlan.Step step, Reading reading) {
        EngineInputs inputs = reading.inputs();
        String movesTo = step.under().getFirst().regime();
        Optional<LocalDate> by = switch (step.kind()) {
            case REGIME -> reading.moveBy(movesTo);
            case PAYMENT -> Optional.of(inputs.temporal().taxYearEnd());
            case HOUSES, SET_OFF_ORDER -> Optional.empty();
        };
        String plainName = step.kind() == YearPlan.Kind.REGIME ? regimeName(inputs, movesTo) : taxLaw.ruleName(inputs.taxYear(), step.rule());
        return new DraftPlan.Step(step.kind(), step.planned().code(), step.rule(), plainName, step.moneyUse(), by, step.under().stream()
                .map(under -> new DraftPlan.Under(under.regime(), regimeName(inputs, under.regime()), under.amountToPay(), under.taxSaved(),
                        under.bill(), reading.named(under.ownResidences()), under.absorptionOrder())).toList());
    }

    DraftPlan.StepSet set(YearPlan.StepSet set, Reading reading) {
        EngineInputs inputs = reading.inputs();
        boolean moves = !set.regime().equals(inputs.regime().value());
        return new DraftPlan.StepSet(set.regime(), regimeName(inputs, set.regime()), moves,
                moves ? reading.moveBy(set.regime()) : Optional.empty(), set.ownResidences().map(reading::named), set.absorptionOrder(),
                set.payments().stream().map(payment -> new DraftPlan.Payment(payment.rule(), taxLaw.ruleName(inputs.taxYear(), payment.rule()),
                        payment.amount(), inputs.temporal().taxYearEnd())).toList(),
                set.payments().stream().map(YearPlan.Payment::amount).reduce(Money.ZERO, Money::plus), set.bill(), set.taxSaved());
    }

    KeptPlan kept(YearPlan.Best best, Set<PlannedStep> turnedDown, Reading reading) {
        return new KeptPlan(standing(reading.inputs(), best.bill()), best.withoutMoney().map(set -> set(set, reading)),
                best.withMoney().map(set -> set(set, reading)), turnedDown, reading.houses());
    }

    /** What a page calls the step. */
    String nameOf(EngineInputs inputs, PlannedStep step) {
        return step.kind() == YearPlan.Kind.REGIME ? regimeName(inputs, step.code()) : taxLaw.ruleName(inputs.taxYear(), step.code());
    }

    String regimeName(EngineInputs inputs, String regime) {
        return taxLaw.regimeName(inputs.taxYear(), regime);
    }
}
