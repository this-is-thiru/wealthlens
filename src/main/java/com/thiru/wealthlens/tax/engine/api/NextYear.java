package com.thiru.wealthlens.tax.engine.api;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.input.IncomeOfAnother;
import com.thiru.wealthlens.tax.engine.input.Individual;
import com.thiru.wealthlens.tax.engine.input.LedgerSnapshot;
import com.thiru.wealthlens.tax.engine.input.UnusedCapitalLoss;
import com.thiru.wealthlens.tax.engine.node.ChildIncomePeriod;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePackProvider;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * The year after a person's, to compare a step made this year with the same step made next (W-963). Where no law ships for that year it is
 * worked out on the law on file, an estimate; {@link TaxLaw} and the {@link TaxCalculator} everything else uses go on refusing it.
 */
@Component
@RequiredArgsConstructor
public class NextYear {

    private final RulePackProvider rulePacks;

    public static TaxYearId after(TaxYearId year) {
        return TaxYearId.of(year.startYear() + 1);
    }

    /** Whether {@code year} has no law of its own on file yet. */
    public boolean isEstimated(TaxYearId year) {
        return !rulePacks.availableYears().contains(year);
    }

    /** A calculator that also takes the year after the last one shipped. */
    public TaxCalculator calculator() {
        return new TaxCalculator(new TaxLaw(rulePacks.withYearAhead()));
    }

    /**
     * The person's next year if their pay, homes, loans and payments stay as they are, under the same regime, with nothing yet paid.
     *
     * @param losses the capital losses this year leaves ({@link TaxCalculator#capitalLossesToCarry})
     * @param gains the next year's own sales
     * @throws IllegalArgumentException where the person has died, so there is no next year to compare
     */
    public EngineInputs inputs(EngineInputs thisYear, List<UnusedCapitalLoss> losses, CapitalGainsInput gains) {
        if (thisYear.assessee() instanceof Individual person && person.dateOfDeath().isPresent()) {
            throw new IllegalArgumentException("This taxpayer has died, so there is no next year to compare with");
        }
        TaxYearId next = after(thisYear.taxYear());
        LedgerSnapshot brought = thisYear.ledgers();
        LedgerSnapshot ledgers = new LedgerSnapshot(Map.of(), brought.deductionAllowedIn(), brought.retirementAllowedBefore(), Map.of(),
                brought.educationLoanInterestFirstYear(),
                losses.stream().collect(Collectors.toMap(UnusedCapitalLoss::arose, UnusedCapitalLoss::carried)), Map.of(), Map.of(),
                brought.regimeOptionsExercised());
        FilingFacts filing = new FilingFacts(thisYear.filing().dueDate().plusYears(1), Optional.empty(), List.of(), Money.ZERO, List.of(),
                thisYear.filing().declarations(), Optional.empty(), Optional.empty());
        return new EngineInputs(next, thisYear.regime(), TemporalContext.forTaxYear(next, next.startsOn()), carried(thisYear, next),
                thisYear.assessee(), thisYear.family(), ledgers, thisYear.elections(), gains, filing);
    }

    /** What the projection leaves out, including receipts that will belong to the adult child. */
    public List<String> heldOnce(EngineInputs thisYear) {
        List<String> omitted = thisYear.entered().heldOnce();
        if (thisYear.entered().incomeOfOthers().stream().noneMatch(entry -> entry.childMemberId().isPresent())
                || carried(thisYear, after(thisYear.taxYear())).incomeOfOthers().size() == thisYear.entered().incomeOfOthers().size()) {
            return omitted;
        }
        List<String> reasons = new ArrayList<>(omitted);
        reasons.add("A child's income from the day the child is an adult");
        return List.copyOf(reasons);
    }

    private EnteredFacts carried(EngineInputs thisYear, TaxYearId next) {
        EnteredFacts moved = thisYear.entered().aYearOn();
        if (moved.incomeOfOthers().stream().noneMatch(entry -> entry.childMemberId().isPresent())) {
            return moved;
        }
        RulePack pack = new TaxLaw(rulePacks.withYearAhead()).pack(next);
        RuleRow row = pack.rule(pack.ruleSet(RuleSetIds.RS_OS_MINOR_CHILD_AGE).members().getFirst());
        TemporalContext year = TemporalContext.forTaxYear(next, next.startsOn());
        List<IncomeOfAnother> kept = moved.incomeOfOthers().stream().filter(entry -> entry.childMemberId()
                .flatMap(thisYear.family()::member)
                .map(child -> !ChildIncomePeriod.of(row, year, child.dateOfBirth()).isAdultsIncome(entry.item().receivedOn()))
                .orElse(true)).toList();
        return moved.withIncomeOfOthers(kept);
    }
}
