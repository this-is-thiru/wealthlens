package com.thiru.wealthlens.tax.engine.api;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.input.Individual;
import com.thiru.wealthlens.tax.engine.input.LedgerSnapshot;
import com.thiru.wealthlens.tax.engine.input.UnusedCapitalLoss;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePackProvider;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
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
        return new EngineInputs(next, thisYear.regime(), TemporalContext.forTaxYear(next, next.startsOn()), thisYear.entered().aYearOn(),
                thisYear.assessee(), thisYear.family(), ledgers, thisYear.elections(), gains, filing);
    }
}
