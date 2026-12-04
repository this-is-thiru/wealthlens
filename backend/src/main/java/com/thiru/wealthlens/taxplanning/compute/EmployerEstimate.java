package com.thiru.wealthlens.taxplanning.compute;

import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxplanning.workspace.EmployerYear;
import java.time.LocalDate;
import java.util.List;

/**
 * The tax for the year one employer should be deducting toward, on what it knew on a day (2025 s.392(1); 1961 s.192(1);
 * W-454b1, D-1223): its own salary only, as {@code EmployerView} reads it. What the person may tell the employer on Form No.
 * 122, and the limit on lowering the deduction, arrive with W-454b2; the monthly spread with W-454c. Chapter VIII claims are
 * taken as declared to the employer, so the figure may be below the employer's where they were not.
 *
 * @param employment the employment's position in the draft
 * @param asOf the day of the estimate
 * @param regime the regime the employer deducts under: the one recorded for it, else the year's default
 * @param salaryAsKnown the employment's pay as the employer reckoned it that day, its components summed
 * @param taxForYear the tax, surcharge and cess for the year on that view
 * @param changesKnown the pay changes in effect that day
 */
public record EmployerEstimate(int employment, LocalDate asOf, String regime, Money salaryAsKnown, Money taxForYear,
        List<EmployerYear.PayChange> changesKnown) {

    public EmployerEstimate {
        changesKnown = List.copyOf(changesKnown);
    }
}
