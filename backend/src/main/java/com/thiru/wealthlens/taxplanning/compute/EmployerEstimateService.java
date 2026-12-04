package com.thiru.wealthlens.taxplanning.compute;

import com.thiru.wealthlens.taxengine.api.ComputedTax;
import com.thiru.wealthlens.taxengine.api.TaxCalculator;
import com.thiru.wealthlens.taxengine.api.TaxLaw;
import com.thiru.wealthlens.taxengine.input.EnteredFacts;
import com.thiru.wealthlens.taxengine.rules.definition.FurnishedParticular;
import com.thiru.wealthlens.taxengine.rules.id.RegimeCode;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxplanning.assemble.EmployerView;
import com.thiru.wealthlens.taxplanning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.taxplanning.workspace.DraftService;
import com.thiru.wealthlens.taxplanning.workspace.EmployerYear;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * One employer's estimate of the year, computed on every request and stored nowhere (W-454b1, W-454b2; D-1223 – D-1225).
 * Up to three computations: the employer's own salary, it with every told particular, and the floor's set where it differs.
 */
@Service
@Log4j2
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class EmployerEstimateService {

    private final DraftService draftService;
    private final EngineInputsAssembler assembler;
    private final TaxCalculator taxCalculator;
    private final TaxLaw taxLaw;
    private final Clock clock;

    /**
     * @param employment the employment's position in the draft
     * @param asOf the day of the estimate; today where absent
     * @throws IllegalArgumentException if the draft is not this account's, names no such employment, or the day falls
     *     outside its tax year
     */
    public EmployerEstimate estimate(String email, String draftId, int employment, Optional<LocalDate> asOf) {
        return estimate(email, draftService.ownedDraft(email, draftId), employment,
                asOf.orElseGet(() -> LocalDate.now(clock)));
    }

    /**
     * The estimate on a draft already read, so a projection reads it once for every run (W-454c).
     *
     * @throws IllegalArgumentException if the draft names no such employment, or the day falls outside its tax year
     */
    public EmployerEstimate estimate(String email, DraftService.OwnedDraft owned, int employment, LocalDate day) {
        TaxYearId year = TaxYearId.of(owned.draft().getTaxYearStart());
        if (!year.contains(day)) {
            throw new IllegalArgumentException("asOf must fall in the draft's tax year, " + year.startsOn() + " to "
                    + year.endsOn());
        }
        EnteredFacts entered = owned.inputs().entered() == null ? EnteredFacts.none() : owned.inputs().entered();
        if (employment < 0 || employment >= entered.employments().size()) {
            throw new IllegalArgumentException("employment names position " + employment + " but /entered/employments holds "
                    + entered.employments().size());
        }
        Optional<EmployerYear> employerYear = owned.inputs().employerYears().stream()
                .filter(candidate -> candidate.employment() == employment).findFirst();
        List<EmployerYear.PayChange> changes = employerYear.map(EmployerYear::changes).orElse(List.of());
        RegimeCode regime = employerYear.flatMap(EmployerYear::employerRegime).orElseGet(() -> taxLaw.defaultRegime(year));
        Bills bills = new Bills(email, owned, regime, day, entered, employment, changes);
        Money ownSalary = bills.of(Set.of());
        Optional<EmployerYear.Particulars> told = employerYear.flatMap(employerYearOf -> employerYearOf.particularsOn(day));
        Money beforeFloor = told.map(particulars -> bills.of(particulars.kinds()).minus(particulars.credits(particulars.kinds())))
                .orElse(ownSalary);
        Money floor = told.map(particulars -> lowest(particulars, bills, taxLaw.particularsLoweringSalaryDeduction(year),
                beforeFloor, ownSalary)).orElse(ownSalary);
        Money salaryAsKnown = EmployerView.salaryOf(EmployerView.of(entered, employment, changes, day, Set.of()), employment);
        return new EmployerEstimate(employment, day, regime.value(), salaryAsKnown, ownSalary, EmployerView.knownBy(changes, day),
                told, beforeFloor, floor, beforeFloor.isLessThan(floor) ? floor : beforeFloor);
    }

    /**
     * The floor (2025 s.392(4)(b); 1961 s.192(2B) proviso): the tax with only the told particulars the year lets lower the
     * deduction, less only their credits. Where every told particular may lower it, it is the figure before the floor.
     */
    private static Money lowest(EmployerYear.Particulars told, Bills bills, Set<FurnishedParticular> lowering, Money beforeFloor,
            Money ownSalary) {
        Set<FurnishedParticular> kinds = told.kinds().stream().filter(lowering::contains).collect(Collectors.toSet());
        if (kinds.equals(told.kinds())) {
            return beforeFloor;
        }
        return (kinds.isEmpty() ? ownSalary : bills.of(kinds)).minus(told.credits(kinds));
    }

    /** One employer's view computed with a set of told particulars, each set once. */
    @RequiredArgsConstructor
    private final class Bills {

        private final String email;
        private final DraftService.OwnedDraft owned;
        private final RegimeCode regime;
        private final LocalDate day;
        private final EnteredFacts entered;
        private final int employment;
        private final List<EmployerYear.PayChange> changes;

        Money of(Set<FurnishedParticular> told) {
            EnteredFacts view = EmployerView.of(entered, employment, changes, day, told);
            ComputedTax tax = taxCalculator.compute(assembler.forEmployer(email, owned, regime, day, view, told));
            return tax.figures().bill();
        }
    }
}
