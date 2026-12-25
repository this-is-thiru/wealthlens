package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.rules.definition.DeferredTaxPeriod;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.assemble.EmployerView;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.EmployerYear;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Projects one employer's runs for the year (W-454c, W-454d; D-1227), computed on every request and stored nowhere. The
 * year is re-estimated only when what the employer knows changes — the pay changes known, the particulars in effect and
 * whether its cut-off for the evidence of claims has passed — so a request costs one estimate per such state, not one per
 * run. Where a cut-off is entered and something declared is not evidenced, the runs are projected a second time as if
 * every claim were proved, for the headline.
 */
@Service
@Log4j2
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class TdsProjectionService {

    private final DraftService draftService;
    private final EmployerEstimateService estimateService;
    private final TaxLaw taxLaw;

    /**
     * @param employmentId the employment's id in the draft (W-504b)
     * @throws IllegalArgumentException if the draft is not this account's or names no such employment
     */
    public TdsProjection project(String email, String draftId, String employmentId) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        int employment = EmployerEstimateService.employment(owned, employmentId);
        TaxYearId year = TaxYearId.of(owned.draft().getTaxYearStart());
        EmployerYear employerYear = owned.inputs().employerYears().stream()
                .filter(candidate -> candidate.employmentId().equals(employmentId)).findFirst()
                .orElseGet(() -> new EmployerYear(employmentId, Optional.empty(), Optional.empty(), List.of(), List.of(),
                        Optional.empty(), List.of(), Money.ZERO, false, Optional.empty(), Optional.empty()));
        Optional<LocalDate> proofsDueBy = employerYear.proofsDueBy();
        Map<State, EmployerEstimate> estimates = new HashMap<>();
        Function<LocalDate, EmployerEstimate> estimateOn = on -> estimates.computeIfAbsent(
                state(employerYear, on, proofsDueBy.filter(on::isAfter).isPresent()),
                ignored -> estimateService.estimate(email, owned, employment, on));
        List<TdsProjection.Run> runs = runs(year, employerYear, estimateOn);
        Optional<TdsProjection.Unproved> unproved = proofsDueBy.flatMap(cutOff -> {
            Money amount = estimateService.unprovedClaims(email, owned, employment, cutOff);
            if (!amount.isGreaterThan(Money.ZERO)) {
                return Optional.empty();
            }
            List<TdsProjection.Run> asDeclared = runs(year, employerYear, on -> estimates.computeIfAbsent(
                    state(employerYear, on, false), ignored -> estimateService.estimateAsDeclared(email, owned, employment, on)));
            return Optional.of(new TdsProjection.Unproved(amount, rises(runs, asDeclared, cutOff)));
        });
        TdsProjection.Run last = runs.getLast();
        EmployerEstimate lastEstimate = estimateOn.apply(last.on());
        Money deferred = lastEstimate.startUpTaxDeferred();
        Optional<TdsProjection.Deferral> deferral = deferred.isGreaterThan(Money.ZERO)
                ? Optional.of(deferral(year, employerYear)) : Optional.empty();
        return new TdsProjection(employmentId, estimates.values().iterator().next().regime(), runs,
                total(runs, TdsProjection.Run.Source.PAYSLIP), total(runs, TdsProjection.Run.Source.PROJECTED),
                last.deductibleForYear(), lastEstimate.perquisiteTaxBorne(), deferred, deferral, proofsDueBy, unproved);
    }

    private static List<TdsProjection.Run> runs(TaxYearId year, EmployerYear employerYear,
            Function<LocalDate, EmployerEstimate> estimateOn) {
        Map<YearMonth, EmployerYear.Payslip> payslips = employerYear.payslips().stream()
                .collect(Collectors.toMap(payslip -> YearMonth.from(payslip.paidOn()), Function.identity()));
        Optional<YearMonth> lastPaid = payslips.keySet().stream().max(YearMonth::compareTo);
        LocalDate leaves = employerYear.leftOn().orElse(year.endsOn());
        List<YearMonth> months = months(employerYear.joinedOn().orElse(year.startsOn()), leaves);
        List<TdsProjection.Run> runs = new ArrayList<>();
        Money deductedBefore = Money.ZERO;
        Money borneBefore = Money.ZERO;
        LocalDate previous = year.startsOn().minusDays(1);
        for (int index = 0; index < months.size(); index++) {
            YearMonth month = months.get(index);
            EmployerYear.Payslip payslip = payslips.get(month);
            LocalDate on = payslip != null ? payslip.paidOn() : earlier(month.atEndOfMonth(), leaves);
            EmployerEstimate estimate = estimateOn.apply(on);
            Money deductible = estimate.deductibleForYear();
            int runsLeft = months.size() - index;
            TdsProjection.Run.Source source = source(payslip, month, lastPaid);
            Money deduction = switch (source) {
                case PAYSLIP -> payslip.taxDeducted();
                case NO_PAYSLIP -> Money.ZERO;
                case PROJECTED -> deductible.minus(estimate.perquisiteTaxBorne()).minus(estimate.startUpTaxDeferred())
                        .minus(deductedBefore).floorAtZero().apportioned(1, runsLeft);
            };
            Money borne = estimate.perquisiteTaxBorne().minus(borneBefore).floorAtZero().apportioned(1, runsLeft);
            runs.add(new TdsProjection.Run(month, on, source, deductible, deductedBefore, runsLeft, deduction, borne,
                    since(employerYear.changes(), EmployerYear.PayChange::knownOn, previous, on),
                    since(employerYear.particulars(), EmployerYear.Particulars::furnishedOn, previous, on)));
            deductedBefore = deductedBefore.plus(deduction);
            borneBefore = borneBefore.plus(borne);
            previous = on;
        }
        return runs;
    }

    /** The earliest of the period's end, the sale and the leaving, the period first on a tie, then the days to pay (W-462). */
    private TdsProjection.Deferral deferral(TaxYearId year, EmployerYear employerYear) {
        DeferredTaxPeriod period = taxLaw.startUpDeferralPeriod(year);
        LocalDate ends = year.endsOn().plusMonths(period.monthsAfterTaxYearEnd());
        TdsProjection.Deferral.Ending because = TdsProjection.Deferral.Ending.PERIOD_ENDS;
        if (employerYear.sharesFirstSoldOn().filter(ends::isAfter).isPresent()) {
            ends = employerYear.sharesFirstSoldOn().get();
            because = TdsProjection.Deferral.Ending.SALE;
        }
        if (employerYear.leftOn().filter(ends::isAfter).isPresent()) {
            ends = employerYear.leftOn().get();
            because = TdsProjection.Deferral.Ending.LEAVING;
        }
        return new TdsProjection.Deferral(year.endsOn(), employerYear.leftOn(), employerYear.sharesFirstSoldOn(),
                ends.plusDays(period.daysToPay()), because);
    }

    private static List<TdsProjection.Rise> rises(List<TdsProjection.Run> runs, List<TdsProjection.Run> asDeclared,
            LocalDate cutOff) {
        List<TdsProjection.Rise> rises = new ArrayList<>();
        for (int index = 0; index < runs.size(); index++) {
            TdsProjection.Run run = runs.get(index);
            if (run.on().isAfter(cutOff)) {
                rises.add(new TdsProjection.Rise(run.month(), asDeclared.get(index).deduction(), run.deduction()));
            }
        }
        return rises;
    }

    private static State state(EmployerYear employerYear, LocalDate on, boolean cutToEvidence) {
        return new State(EmployerView.knownBy(employerYear.changes(), on), employerYear.particularsOn(on), cutToEvidence);
    }

    private static Money total(List<TdsProjection.Run> runs, TdsProjection.Run.Source source) {
        return runs.stream().filter(run -> run.source() == source).map(TdsProjection.Run::deduction)
                .reduce(Money.ZERO, Money::plus);
    }

    private static List<YearMonth> months(LocalDate joins, LocalDate leaves) {
        List<YearMonth> months = new ArrayList<>();
        for (YearMonth month = YearMonth.from(joins); !month.isAfter(YearMonth.from(leaves)); month = month.plusMonths(1)) {
            months.add(month);
        }
        return months;
    }

    private static TdsProjection.Run.Source source(EmployerYear.Payslip payslip, YearMonth month, Optional<YearMonth> lastPaid) {
        if (payslip != null) {
            return TdsProjection.Run.Source.PAYSLIP;
        }
        return lastPaid.filter(month::isBefore).isPresent() ? TdsProjection.Run.Source.NO_PAYSLIP
                : TdsProjection.Run.Source.PROJECTED;
    }

    private static LocalDate earlier(LocalDate left, LocalDate right) {
        return left.isBefore(right) ? left : right;
    }

    /** The facts dated after {@code previous} and on or before {@code on}. */
    private static <T> List<T> since(List<T> facts, Function<T, LocalDate> dated, LocalDate previous, LocalDate on) {
        return facts.stream().filter(fact -> dated.apply(fact).isAfter(previous) && !dated.apply(fact).isAfter(on)).toList();
    }

    /**
     * What the employer knows on a day, the only inputs of the year's estimate that move during it: the changes known, the
     * particulars in effect, and whether the claims are cut to their evidence.
     */
    private record State(List<EmployerYear.PayChange> changesKnown, Optional<EmployerYear.Particulars> particulars,
            boolean cutToEvidence) {
    }
}
