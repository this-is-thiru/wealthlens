package com.thiru.wealthlens.taxplanning.compute;

import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxplanning.workspace.EmployerYear;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * One employer's payroll runs for the year, each paid one as its payslip shows and each still to come projected (F12;
 * W-454c; D-1227): the year's deductible on the run's day less what was deducted before it, spread evenly over the runs
 * left. The spread is the product's reading of 2025 s.392(5)(c), which lets an employer increase or reduce a deduction
 * to make up an earlier excess or shortfall without saying over how many runs; an employer may spread it otherwise, so
 * this is a projection, not the deduction.
 *
 * @param deducted what the payslips show
 * @param projected what the runs still to come are projected to deduct
 * @param deductibleForYear the year's deductible on the last run's day
 */
public record TdsProjection(int employment, String regime, List<Run> runs, Money deducted, Money projected,
        Money deductibleForYear) {

    public TdsProjection {
        runs = List.copyOf(runs);
    }

    /**
     * One monthly run. {@code changesKnownSince} and {@code particularsSince} are the facts that reached the employer
     * after the run before it, the reasons its estimate may have moved.
     *
     * @param on the payslip's day, else the month's last day or the leaving day where earlier
     * @param deductibleForYear the year's deductible on {@code on}
     * @param runsLeft this run and the ones after it
     */
    public record Run(YearMonth month, LocalDate on, Source source, Money deductibleForYear, Money deductedBefore,
            int runsLeft, Money deduction, List<EmployerYear.PayChange> changesKnownSince,
            List<EmployerYear.Particulars> particularsSince) {

        public Run {
            changesKnownSince = List.copyOf(changesKnownSince);
            particularsSince = List.copyOf(particularsSince);
        }

        /** Where a run's deduction comes from. */
        public enum Source {
            /** The payslip's tax deducted. */
            PAYSLIP,
            /** A month before the latest payslip with none of its own: the payslips are the runs paid so far. */
            NO_PAYSLIP,
            /** A run still to come. */
            PROJECTED
        }
    }
}
