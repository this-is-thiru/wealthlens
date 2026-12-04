package com.thiru.wealthlens.taxplanning.compute;

import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxplanning.assemble.EmployerView;
import com.thiru.wealthlens.taxplanning.workspace.DraftService;
import com.thiru.wealthlens.taxplanning.workspace.EmployerYear;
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
 * Projects one employer's runs for the year (W-454c; D-1227), computed on every request and stored nowhere. The year is
 * re-estimated only when what the employer knows changes — the pay changes known and the particulars in effect — so a
 * request costs one estimate per such state, not one per run.
 */
@Service
@Log4j2
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class TdsProjectionService {

    private final DraftService draftService;
    private final EmployerEstimateService estimateService;

    /**
     * @param employment the employment's position in the draft
     * @throws IllegalArgumentException if the draft is not this account's or names no such employment
     */
    public TdsProjection project(String email, String draftId, int employment) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        TaxYearId year = TaxYearId.of(owned.draft().getTaxYearStart());
        Optional<EmployerYear> employerYear = owned.inputs().employerYears().stream()
                .filter(candidate -> candidate.employment() == employment).findFirst();
        List<EmployerYear.PayChange> changes = employerYear.map(EmployerYear::changes).orElse(List.of());
        List<EmployerYear.Particulars> particulars = employerYear.map(EmployerYear::particulars).orElse(List.of());
        Map<YearMonth, EmployerYear.Payslip> payslips = employerYear.map(EmployerYear::payslips).orElse(List.of()).stream()
                .collect(Collectors.toMap(payslip -> YearMonth.from(payslip.paidOn()), Function.identity()));
        Optional<YearMonth> lastPaid = payslips.keySet().stream().max(YearMonth::compareTo);
        LocalDate leaves = employerYear.flatMap(EmployerYear::leftOn).orElse(year.endsOn());
        List<YearMonth> months = months(employerYear.flatMap(EmployerYear::joinedOn).orElse(year.startsOn()), leaves);
        Map<State, EmployerEstimate> estimates = new HashMap<>();
        List<TdsProjection.Run> runs = new ArrayList<>();
        Money deductedBefore = Money.ZERO;
        LocalDate previous = year.startsOn().minusDays(1);
        EmployerEstimate estimate = null;
        for (int index = 0; index < months.size(); index++) {
            YearMonth month = months.get(index);
            EmployerYear.Payslip payslip = payslips.get(month);
            LocalDate on = payslip != null ? payslip.paidOn() : earlier(month.atEndOfMonth(), leaves);
            State state = new State(EmployerView.knownBy(changes, on), employerYear.flatMap(of -> of.particularsOn(on)));
            estimate = estimates.computeIfAbsent(state, ignored -> estimateService.estimate(email, owned, employment, on));
            int runsLeft = months.size() - index;
            TdsProjection.Run.Source source = source(payslip, month, lastPaid);
            Money deduction = switch (source) {
                case PAYSLIP -> payslip.taxDeducted();
                case NO_PAYSLIP -> Money.ZERO;
                case PROJECTED -> estimate.deductibleForYear().minus(deductedBefore).floorAtZero().apportioned(1, runsLeft);
            };
            runs.add(new TdsProjection.Run(month, on, source, estimate.deductibleForYear(), deductedBefore, runsLeft,
                    deduction, since(changes, EmployerYear.PayChange::knownOn, previous, on),
                    since(particulars, EmployerYear.Particulars::furnishedOn, previous, on)));
            deductedBefore = deductedBefore.plus(deduction);
            previous = on;
        }
        return answer(employment, runs, estimate);
    }

    private TdsProjection answer(int employment, List<TdsProjection.Run> runs, EmployerEstimate last) {
        Money deducted = total(runs, TdsProjection.Run.Source.PAYSLIP);
        Money projected = total(runs, TdsProjection.Run.Source.PROJECTED);
        return new TdsProjection(employment, last.regime(), runs, deducted, projected, last.deductibleForYear());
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

    /** What the employer knows on a day, the only inputs of the year's estimate that move during it. */
    private record State(List<EmployerYear.PayChange> changesKnown, Optional<EmployerYear.Particulars> particulars) {
    }
}
