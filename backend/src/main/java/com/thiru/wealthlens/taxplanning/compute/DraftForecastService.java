package com.thiru.wealthlens.taxplanning.compute;

import com.thiru.wealthlens.taxengine.api.ComputedTax;
import com.thiru.wealthlens.taxengine.api.TaxCalculator;
import com.thiru.wealthlens.taxengine.api.TaxLaw;
import com.thiru.wealthlens.taxengine.input.EngineInputs;
import com.thiru.wealthlens.taxengine.input.FilingFacts;
import com.thiru.wealthlens.taxengine.rules.id.RegimeCode;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxplanning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.taxplanning.workspace.DraftInputs;
import com.thiru.wealthlens.taxplanning.workspace.DraftService;
import com.thiru.wealthlens.taxplanning.workspace.EmployerYear;
import com.thiru.wealthlens.taxplanning.workspace.FilingDraft;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A draft's forecast, computed on every request and stored nowhere (W-113, D-664 C2a): it moves with each input and with
 * the portfolio as it stands, so a stored copy would only be one more thing to keep fresh and to erase.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class DraftForecastService {

    /** Stated where the employer's part is not projected because some employment's year is not entered (D-664 C1a). */
    private static final String NO_EMPLOYER_YEAR = "A projection of what the employer will deduct: the employer's part is"
            + " the figure stated in the draft until each employment's year with its employer is entered";

    /** Stated where it is not projected because the draft does not split tax at source (W-465 C1a). */
    private static final String NO_STATED_PART = "The employer's projected deduction is not used: the draft does not say"
            + " which part of tax at source is the employer's (/filing/ofWhichByEmployer), which the projection replaces";

    /** Stated where it is projected (F12; W-454c). */
    private static final String PROJECTED = "The employer's runs still to come are projected, the year's deductible spread"
            + " evenly over the runs left; an employer may spread it otherwise";

    /** Every text a forecast states beyond what every computation states, one by where its employer's part came from. */
    static final List<String> NOT_INCLUDED = List.of(NO_EMPLOYER_YEAR, NO_STATED_PART, PROJECTED);

    private final DraftService draftService;
    private final EngineInputsAssembler assembler;
    private final TaxCalculator taxCalculator;
    private final TaxLaw taxLaw;
    private final EmployerEstimateService estimateService;
    private final TdsProjectionService tdsProjectionService;
    private final Clock clock;

    /**
     * @throws IllegalArgumentException if the draft is not this account's, states no due date, or elects a regime the
     *     year does not have
     */
    public DraftForecast forecast(String email, String draftId) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        RegimeCode regime = regimeOf(owned.draft(), taxLaw);
        LocalDate asOf = LocalDate.now(clock);
        EngineInputsAssembler.Assembled assembled = assembler.assemble(email, owned, regime, asOf);
        EmployerCredit credit = employerCredit(email, owned);
        EngineInputs inputs = credit.taxAtSource().map(total -> withTaxAtSource(assembled.inputs(), total))
                .orElse(assembled.inputs());
        ComputedTax tax = taxCalculator.compute(inputs);
        return forecastOf(tax, credit, inputs.filing().dueDate(), asOf, assembled.draft().getCurrentRevision(),
                concat(DraftComputationService.NOT_INCLUDED, List.of(credit.notIncluded())))
                .withDrivers(drivers(email, owned, tax));
    }

    /**
     * The employer's part of tax at source (W-465 C1a, C2a): projected where every employment's year with its employer is
     * entered and the person states the part, which the projection then replaces in the tax at source the engine reads;
     * else the stated part, so tax at source the person entered is never counted twice.
     */
    private EmployerCredit employerCredit(String email, DraftService.OwnedDraft owned) {
        DraftInputs.Filing filing = owned.inputs().filing();
        Optional<Money> stated = filing.byEmployer();
        int employments = owned.inputs().entered() == null ? 0 : owned.inputs().entered().employments().size();
        Set<Integer> withYear = owned.inputs().employerYears().stream().map(EmployerYear::employment)
                .collect(Collectors.toSet());
        if (employments == 0 || !IntStream.range(0, employments).allMatch(withYear::contains)) {
            return EmployerCredit.stated(stated, NO_EMPLOYER_YEAR);
        }
        if (stated.isEmpty()) {
            return EmployerCredit.stated(stated, NO_STATED_PART);
        }
        List<DraftForecast.EmployerPart> parts = IntStream.range(0, employments).mapToObj(employment ->
                new DraftForecast.EmployerPart(employment, fromRuns(tdsProjectionService.project(email,
                        owned.draft().getId(), employment)))).toList();
        Money projected = parts.stream().map(DraftForecast.EmployerPart::amount).reduce(Money.ZERO, Money::plus);
        Money taxAtSource = filing.taxAtSource() == null ? Money.ZERO : filing.taxAtSource();
        return new EmployerCredit(Optional.of(projected), Optional.of(DraftForecast.Basis.PROJECTED), parts,
                Optional.of(taxAtSource.minus(stated.get()).plus(projected)), PROJECTED);
    }

    /** What the runs take from pay, paid and projected, with the tax the employer bears, which counts as deducted. */
    private static Money fromRuns(TdsProjection projection) {
        return projection.runs().stream().map(run -> run.deduction().plus(run.borneByEmployer()))
                .reduce(Money.ZERO, Money::plus);
    }

    private static EngineInputs withTaxAtSource(EngineInputs inputs, Money taxAtSource) {
        FilingFacts filing = inputs.filing();
        FilingFacts projected = new FilingFacts(filing.dueDate(), filing.furnishedOn(), filing.advanceTaxPaid(), taxAtSource,
                filing.selfAssessmentPaid(), filing.declarations(), filing.refundGrantedOn());
        return new EngineInputs(inputs.taxYear(), inputs.regime(), inputs.temporal(), inputs.entered(), inputs.assessee(),
                inputs.family(), inputs.ledgers(), inputs.elections(), inputs.capitalGains(), projected);
    }

    /**
     * The employer's part, where it came from and each employment's share; {@code taxAtSource} is what the engine reads in
     * its place where projected.
     */
    record EmployerCredit(Optional<Money> amount, Optional<DraftForecast.Basis> basis, List<DraftForecast.EmployerPart> parts,
            Optional<Money> taxAtSource, String notIncluded) {

        static EmployerCredit stated(Optional<Money> stated, String notIncluded) {
            return new EmployerCredit(stated, stated.map(ignored -> DraftForecast.Basis.STATED), List.of(), Optional.empty(),
                    notIncluded);
        }
    }

    /** One ranking per employment, each employer's year-end view against the same return (W-113a C2a, C3a). */
    private List<DraftForecast.EmployerDrivers> drivers(String email, DraftService.OwnedDraft owned, ComputedTax onReturn) {
        int employments = owned.inputs().entered() == null ? 0 : owned.inputs().entered().employments().size();
        List<DraftForecast.EmployerDrivers> drivers = new ArrayList<>();
        for (int employment = 0; employment < employments; employment++) {
            ComputedTax inEmployersView = estimateService.yearEndView(email, owned, employment);
            drivers.add(new DraftForecast.EmployerDrivers(employment, inEmployersView.provenance().regime(),
                    onReturn.provenance().regime(), ForecastDrivers.ranked(onReturn, inEmployersView)));
        }
        return drivers;
    }

    /** The regime the draft elected when acted on, else the year's default (D-664 C3a; W-114 C6). */
    static RegimeCode regimeOf(FilingDraft draft, TaxLaw taxLaw) {
        String election = draft.getRegimeElection();
        return election == null || election.isBlank() ? taxLaw.defaultRegime(TaxYearId.of(draft.getTaxYearStart()))
                : new RegimeCode(election);
    }

    /** The figures from a computation; separate from {@link #forecast} so the arithmetic is tested without a pipeline. */
    static DraftForecast forecastOf(ComputedTax tax, EmployerCredit credit, LocalDate dueDate, LocalDate asOf,
            int revision, List<String> notIncluded) {
        Optional<Money> byEmployer = credit.amount();
        Money liability = tax.dues().interestAndFees().stream().map(ComputedTax.Owed::amount).reduce(tax.figures().bill(), Money::plus);
        Money otherCredits = tax.figures().credits().minus(byEmployer.orElse(Money.ZERO));
        Money unrounded = liability.minus(byEmployer.orElse(Money.ZERO)).minus(otherCredits);
        Money net = tax.figures().finalAmount();
        DraftForecast.Settlement settlement = net.isGreaterThan(Money.ZERO) ? DraftForecast.Settlement.PAYABLE_NOW
                : net.isLessThan(Money.ZERO) ? DraftForecast.Settlement.REFUND_AFTER_FILING : DraftForecast.Settlement.NIL;
        Optional<LocalDate> payableBy = settlement == DraftForecast.Settlement.PAYABLE_NOW
                ? Optional.of(nextInstalmentOwed(tax, asOf).orElse(dueDate))
                : Optional.empty();
        return new DraftForecast(liability, byEmployer, credit.basis(), credit.parts(), otherCredits, net.minus(unrounded),
                net, settlement, payableBy,
                tax.dues().interestOnRefund(), tax.provenance().regime(), asOf, revision, notIncluded, List.of());
    }

    private static Optional<LocalDate> nextInstalmentOwed(ComputedTax tax, LocalDate asOf) {
        return tax.dues().advanceTax().instalments().stream()
                .filter(instalment -> !instalment.dueOn().isBefore(asOf))
                .filter(instalment -> instalment.stillOwed().isGreaterThan(Money.ZERO))
                .map(ComputedTax.AdvanceTax.Instalment::dueOn)
                .min(LocalDate::compareTo);
    }

    private static List<String> concat(List<String> first, List<String> second) {
        return Stream.concat(first.stream(), second.stream()).toList();
    }
}
