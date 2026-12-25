package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.workspace.EmployerYear;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * What one employer should be deducting toward for the year, on what it knew on a day (2025 s.392(1), (4); 1961 s.192(1) –
 * (2B); W-454b1, W-454b2, D-1223 – D-1225): its own salary, as {@code EmployerView} reads it, and what the person told it on
 * Form No. 122, never below the floor of s.392(4)(b). The monthly spread arrives with W-454c. Chapter VIII claims are taken
 * as declared to the employer, and a particular's figures are the draft's on the day, so the figure may differ from the
 * employer's.
 *
 * @param employmentId the employment's id in the draft (W-504b)
 * @param asOf the day of the estimate
 * @param regime the regime the employer deducts under: the one recorded for it, else the year's default
 * @param salaryAsKnown the employment's pay as the employer reckoned it that day, its components summed
 * @param taxForYear the tax, surcharge and cess for the year on its own salary alone
 * @param changesKnown the pay changes in effect that day
 * @param particulars what the person had told the employer by that day, the latest furnishing; absent where nothing
 * @param deductibleBeforeFloor the tax on the salary with every particular told, less the tax deducted and collected told
 * @param lowestDeductible the floor: the same with only the particulars the year lets lower the deduction
 * @param deductibleForYear the greater of the two: what the employer should deduct for the year
 * @param perquisiteTaxBorne the part of it the employer pays itself on non-monetary perquisites, not deducted from pay (2025
 *     s.392(2); 1961 s.192(1A), (1B); W-458): its own computation's average rate on the value it covers, that value no more
 *     than the perquisites the computation values; nil where it covers none
 * @param startUpTaxDeferred the tax on the shares this employer allots that it defers, being an eligible start-up (2025
 *     s.392(3), s.289(3); 1961 s.192(1C); W-459): the bill of its own computation less the same without them, the return's
 *     Part B-TTI 8b; nil where it is not one or allots none
 */
public record EmployerEstimate(String employmentId, LocalDate asOf, String regime, Money salaryAsKnown, Money taxForYear,
        List<EmployerYear.PayChange> changesKnown, Optional<EmployerYear.Particulars> particulars, Money deductibleBeforeFloor,
        Money lowestDeductible, Money deductibleForYear, Money perquisiteTaxBorne,
        Money startUpTaxDeferred) {

    public EmployerEstimate {
        changesKnown = List.copyOf(changesKnown);
    }
}
