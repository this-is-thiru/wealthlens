package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.workspace.EmployerYear;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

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
 * @param borneByEmployer the part of it the employer pays itself on non-monetary perquisites, on the last run's day: counted
 *     as deducted at source but never taken from pay, so a projected run spreads the deductible less it (W-458). A payslip's
 *     tax deducted is read as what came out of pay; each run's own share is {@link Run#borneByEmployer} (W-463)
 * @param startUpTaxDeferred the tax on the shares the employer allots that it defers, being an eligible start-up, on the last
 *     run's day (2025 s.392(3); W-459): outside the year's runs, so a projected run spreads the deductible less it too
 * @param deferral what 2025 s.289(3) counts the deferred tax's time from, where any is deferred
 * @param proofsDueBy the employer's cut-off for the evidence of claims, where entered (W-454d)
 * @param unproved what the cut-off costs, where something declared is not evidenced
 */
public record TdsProjection(String employmentId, String regime, List<Run> runs, Money deducted, Money projected,
        Money deductibleForYear, Money borneByEmployer,
        Money startUpTaxDeferred, Optional<Deferral> deferral, Optional<LocalDate> proofsDueBy, Optional<Unproved> unproved) {

    public TdsProjection {
        runs = List.copyOf(runs);
    }

    /**
     * When the deferred tax falls due (2025 s.289(3); 1961 s.156(2), s.192(1C); W-459, W-462): within the year's days to pay
     * of the earliest of the period's end (months after the tax year's end, from the year's rule), the first sale of the
     * shares and the person leaving this employer. A leaving after the tax year is not entered, so {@code dueBy} is the
     * latest the tax can fall due.
     *
     * @param taxYearEnds the end of the tax year the shares were allotted in
     * @param leftOn the day the person left this employer, where within the tax year
     * @param soldOn the first day any of the shares was sold, where entered
     * @param dueBy the last day to pay or deduct the tax
     * @param dueBecause which of the three came first; on a tie, the first in {@link Ending}'s order
     */
    public record Deferral(LocalDate taxYearEnds, Optional<LocalDate> leftOn, Optional<LocalDate> soldOn, LocalDate dueBy,
            Ending dueBecause) {

        /** What ended the deferral, in the order 2025 s.289(3) lists them. */
        public enum Ending {
            /** The months after the tax year's end ran out. */
            PERIOD_ENDS,
            /** The shares were sold. */
            SALE,
            /** The person left the employer that allotted them. */
            LEAVING
        }
    }

    /**
     * The headline of {@code DR 06} G4.4 as facts (W-454d): if the claims declared but not evidenced are not proved by
     * the cut-off, the runs after it deduct {@code ifNotProved} instead of {@code ifProved}. Deductions are to the paisa;
     * whether 2025 s.516's rounding reaches one run's deduction its words do not settle.
     *
     * @param amount what the declared claims the year's table reaches come to beyond what is evidenced
     * @param runs each run after the cut-off
     */
    public record Unproved(Money amount, List<Rise> runs) {

        public Unproved {
            runs = List.copyOf(runs);
        }
    }

    /**
     * One run after the cut-off.
     *
     * @param ifProved its deduction had every declared claim been proved
     * @param ifNotProved its deduction on what is evidenced, the projection's own
     */
    public record Rise(YearMonth month, Money ifProved, Money ifNotProved) {
    }

    /**
     * One monthly run. {@code changesKnownSince} and {@code particularsSince} are the facts that reached the employer
     * after the run before it, the reasons its estimate may have moved.
     *
     * @param on the payslip's day, else the month's last day or the leaving day where earlier
     * @param deductibleForYear the year's deductible on {@code on}
     * @param runsLeft this run and the ones after it
     * @param borneByEmployer the tax the employer pays itself on non-monetary perquisites at this run, never from pay (W-463):
     *     2025 s.392(2)(a) has it paid "at the time when such tax was deductible under sub-section (1)", so the year's figure
     *     on {@code on}, less what the runs before carried, is spread evenly over the runs left and never below nil, as the
     *     deduction is. Every run carries it, a paid one too, since a payslip shows only what came out of pay; the runs add up
     *     to the year's {@code borneByEmployer} unless that figure fell below what earlier runs already carried
     */
    public record Run(YearMonth month, LocalDate on, Source source, Money deductibleForYear, Money deductedBefore,
            int runsLeft, Money deduction, Money borneByEmployer, List<EmployerYear.PayChange> changesKnownSince,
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
