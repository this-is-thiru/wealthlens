package com.thiru.wealthlens.taxplanning.compute;

import com.thiru.wealthlens.taxengine.api.ComputedTax;
import com.thiru.wealthlens.taxengine.api.TaxCalculator;
import com.thiru.wealthlens.taxengine.api.TaxLaw;
import com.thiru.wealthlens.taxengine.input.EnteredFacts;
import com.thiru.wealthlens.taxengine.rules.id.RegimeCode;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxplanning.assemble.EmployerView;
import com.thiru.wealthlens.taxplanning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.taxplanning.workspace.DraftService;
import com.thiru.wealthlens.taxplanning.workspace.EmployerYear;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** One employer's estimate of the year, computed on every request and stored nowhere (W-454b1, D-1223). */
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
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        TaxYearId year = TaxYearId.of(owned.draft().getTaxYearStart());
        LocalDate day = asOf.orElseGet(() -> LocalDate.now(clock));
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
        EnteredFacts view = EmployerView.of(entered, employment, changes, day);
        ComputedTax tax = taxCalculator.compute(assembler.forEmployer(email, owned, regime, day, view));
        return new EmployerEstimate(employment, day, regime.value(), EmployerView.salaryOf(view, employment),
                tax.figures().bill(), EmployerView.knownBy(changes, day));
    }
}
