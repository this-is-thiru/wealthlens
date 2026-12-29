package com.thiru.wealthlens.tax.planning.workspace;

import com.thiru.wealthlens.tax.engine.input.Employment;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.SalaryComponent;
import com.thiru.wealthlens.tax.engine.rules.definition.FurnishedParticular;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.workspace.DraftEntryRefusal.Reason;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * One employment's year as its employer saw it ({@code DR 06} G4.1 – G4.2; W-454a, D-1221): the facts the salary TDS
 * projection (F12) re-estimates from at each payroll run. The annual computation reads none of them, so they are the
 * draft's, never handed to the engine; the year's pay stays in {@link Employment}'s components.
 *
 * <p>Payroll runs are taken as monthly — the employer's practice, not law, and the product's stated assumption.
 *
 * @param employmentId which entered employment this is, by the id the draft gave it in {@code /entered/employments} (W-504b)
 * @param joinedOn the day the person joined, where it falls in the tax year
 * @param leftOn the day the person left, where it falls in the tax year
 * @param payslips the runs paid so far, in date order, one per calendar month
 * @param changes what the employer reckoned a component's year at before a raise or a bonus was known
 * @param employerRegime the regime the employer deducts under (Form No. 130 row A states it), where known
 * @param particulars what the person told this employer on Form No. 122, each time they did, in date order (W-454b2)
 * @param perquisiteValueCovered the value of this employer's non-monetary perquisites on which it pays the tax itself, at its
 *     option, instead of deducting it (2025 s.392(2); 1961 s.192(1A), (1B); W-458); nil where it pays none
 * @param eligibleStartUp whether this employer is an eligible start-up (2025 s.140; 1961 s.80-IAC) and so defers the tax on the
 *     shares it allots to the time of 2025 s.289(3) (s.392(3); 1961 s.192(1C); W-459)
 * @param sharesFirstSoldOn the first day the person sold any of the shares this employer allotted in the year, which ends an
 *     eligible start-up's deferral early (2025 s.289(3)(b); 1961 s.156(2)(ii); W-462)
 * @param proofsDueBy the employer's own last day for the evidence of claims (Form No. 124), after which it counts only what
 *     is evidenced; no provision sets it (W-454d)
 */
public record EmployerYear(String employmentId, Optional<LocalDate> joinedOn, Optional<LocalDate> leftOn,
        List<Payslip> payslips, List<PayChange> changes, Optional<RegimeCode> employerRegime, List<Particulars> particulars,
        Money perquisiteValueCovered, Boolean eligibleStartUp, Optional<LocalDate> sharesFirstSoldOn,
        Optional<LocalDate> proofsDueBy) {

    public EmployerYear {
        requireEmploymentId(employmentId);
        joinedOn = joinedOn == null ? Optional.empty() : joinedOn;
        leftOn = leftOn == null ? Optional.empty() : leftOn;
        employerRegime = employerRegime == null ? Optional.empty() : employerRegime;
        payslips = payslips == null ? List.of() : List.copyOf(payslips);
        changes = changes == null ? List.of() : List.copyOf(changes);
        particulars = particulars == null ? List.of() : List.copyOf(particulars);
        proofsDueBy = proofsDueBy == null ? Optional.empty() : proofsDueBy;
        perquisiteValueCovered = perquisiteValueCovered == null ? Money.ZERO : perquisiteValueCovered;
        eligibleStartUp = Boolean.TRUE.equals(eligibleStartUp);
        sharesFirstSoldOn = sharesFirstSoldOn == null ? Optional.empty() : sharesFirstSoldOn;
        if (perquisiteValueCovered.isLessThan(Money.ZERO)) {
            throw DraftEntryRefusal.of(Reason.NEGATIVE, "/perquisiteValueCovered", "An employer year's perquisiteValueCovered may not be negative");
        }
        requireJoinedBeforeLeft(joinedOn, leftOn);
    }

    private static void requireEmploymentId(String employmentId) {
        if (employmentId == null || employmentId.isBlank()) {
            throw DraftEntryRefusal.of(Reason.VALUE_MISSING, "/employmentId",
                    "An employer's year names an employment by the id the draft gave it");
        }
    }

    private static void requireJoinedBeforeLeft(Optional<LocalDate> joinedOn, Optional<LocalDate> leftOn) {
        if (joinedOn.isPresent() && leftOn.isPresent() && joinedOn.get().isAfter(leftOn.get())) {
            throw DraftEntryRefusal.of(Reason.LEFT_BEFORE_JOINED, "/leftOn", "An employer's year cannot be left before it was joined");
        }
    }

    /**
     * One run paid: the day and the tax deducted from it. The pay itself is the employment's components.
     *
     * @param paidOn the day the run was paid
     * @param taxDeducted the tax the employer deducted from it
     */
    public record Payslip(LocalDate paidOn, Money taxDeducted) {

        public Payslip {
            if (paidOn == null || taxDeducted == null) {
                throw DraftEntryRefusal.of(Reason.VALUE_MISSING, paidOn == null ? "/paidOn" : "/taxDeducted",
                        "A payslip needs the day paid and the tax deducted");
            }
            if (taxDeducted.isLessThan(Money.ZERO)) {
                throw DraftEntryRefusal.of(Reason.NEGATIVE, "/taxDeducted", "A payslip's tax deducted may not be negative");
            }
        }
    }

    /**
     * Until {@code knownOn} the employer reckoned the component's year at {@code annualAmountBefore}; from then on at the
     * figure entered in the employment. A raise is a higher figure later, a bonus a change from nil.
     *
     * @param knownOn the day the employer came to know of the change
     * @param code the component that changed
     * @param annualAmountBefore the year's figure the employer used before
     */
    public record PayChange(LocalDate knownOn, ComponentCode code, Money annualAmountBefore) {

        public PayChange {
            if (knownOn == null || code == null || annualAmountBefore == null) {
                throw DraftEntryRefusal.of(Reason.VALUE_MISSING, knownOn == null ? "/knownOn" : code == null ? "/code" : "/annualAmountBefore",
                        "A pay change needs the day known, the component and the earlier figure");
            }
            if (annualAmountBefore.isLessThan(Money.ZERO)) {
                throw DraftEntryRefusal.of(Reason.NEGATIVE, "/annualAmountBefore", "A pay change's earlier figure may not be negative");
            }
        }
    }

    /**
     * What the person told the employer on one day (2025 s.392(4)(a); 1961 s.192(2) – (2B); W-454b2, D-1225): which
     * particulars, and the two that are credits as amounts. The income particulars' figures are the draft's own entries,
     * read on the day of an estimate; a later furnishing replaces an earlier one.
     *
     * @param furnishedOn the day the form was furnished
     * @param kinds the particulars furnished
     * @param taxDeducted the tax deducted at source told, another employer's included; nil unless {@code TAX_DEDUCTED}
     * @param taxCollected the tax collected at source told; nil unless {@code TAX_COLLECTED}
     */
    public record Particulars(LocalDate furnishedOn, Set<FurnishedParticular> kinds, Money taxDeducted, Money taxCollected) {

        public Particulars {
            if (furnishedOn == null || kinds == null || kinds.isEmpty()) {
                throw DraftEntryRefusal.of(Reason.VALUE_MISSING, furnishedOn == null ? "/furnishedOn" : "/kinds",
                        "Particulars need the day furnished and at least one kind");
            }
            kinds = Set.copyOf(kinds);
            taxDeducted = taxDeducted == null ? Money.ZERO : taxDeducted;
            taxCollected = taxCollected == null ? Money.ZERO : taxCollected;
            if (taxDeducted.isLessThan(Money.ZERO) || taxCollected.isLessThan(Money.ZERO)) {
                throw DraftEntryRefusal.of(Reason.NEGATIVE, taxDeducted.isLessThan(Money.ZERO) ? "/taxDeducted" : "/taxCollected",
                        "Particulars' tax deducted or collected may not be negative");
            }
        }

        /** The credits told among {@code of}: the tax deducted and collected, where their kinds are in it. */
        public Money credits(Set<FurnishedParticular> of) {
            Money deducted = of.contains(FurnishedParticular.TAX_DEDUCTED) ? taxDeducted : Money.ZERO;
            return of.contains(FurnishedParticular.TAX_COLLECTED) ? deducted.plus(taxCollected) : deducted;
        }
    }

    /** The particulars in effect on {@code day}: the latest furnished on or before it. */
    public Optional<Particulars> particularsOn(LocalDate day) {
        return particulars.stream().filter(told -> !told.furnishedOn().isAfter(day)).reduce((earlier, later) -> later);
    }

    /**
     * Refuses employer years that do not fit the draft: an id naming no entered employment, two for one employment,
     * a date outside the tax year or the period with the employer, payslips out of order or two in one month, or a change
     * to a component the employment does not have.
     *
     * @throws IllegalArgumentException naming the field
     */
    public static void requireFit(List<EmployerYear> years, EnteredFacts entered, DraftEntryIds.EntryIds entryIds,
            TaxYearId taxYear) {
        List<Employment> employments = entered.employments();
        Set<String> named = new HashSet<>();
        for (int i = 0; i < years.size(); i++) {
            EmployerYear year = years.get(i);
            String at = "/employerYears/" + i;
            int employment = entryIds.employmentIndex(year.employmentId());
            if (employment < 0) {
                throw DraftEntryRefusal.of(Reason.NOT_ENTERED, at + "/employmentId", at + "/employmentId " + year.employmentId()
                        + " is not one of /entered/employments");
            }
            if (!named.add(year.employmentId())) {
                throw DraftEntryRefusal.of(Reason.EMPLOYMENT_NAMED_TWICE, at + "/employmentId", at + "/employmentId " + year.employmentId()
                        + ", which an earlier employer year already names");
            }
            year.requireFits(at, employments.get(employment), taxYear);
            year.requireParticularsFit(at, employments.size(), taxYear);
        }
    }

    private void requireFits(String at, Employment of, TaxYearId taxYear) {
        sharesFirstSoldOn.filter(day -> day.isBefore(taxYear.startsOn())).ifPresent(day -> {
            throw DraftEntryRefusal.ofDay(Reason.DAY_OUTSIDE_TAX_YEAR, at + "/sharesFirstSoldOn", taxYear.startsOn(), Optional.empty(),
                    at + "/sharesFirstSoldOn cannot be before the tax year, " + taxYear.startsOn());
        });
        joinedOn.ifPresent(day -> requireInYear(at + "/joinedOn", day, taxYear));
        leftOn.ifPresent(day -> requireInYear(at + "/leftOn", day, taxYear));
        proofsDueBy.ifPresent(day -> requireWithEmployer(at + "/proofsDueBy", day, taxYear,
                at + "/proofsDueBy is outside the period with the employer"));
        requirePayslipsFit(at, taxYear);
        Set<ComponentCode> codes = new HashSet<>(of.components().stream().map(SalaryComponent::code).toList());
        for (int i = 0; i < changes.size(); i++) {
            String field = at + "/changes/" + i;
            requireInYear(field + "/knownOn", changes.get(i).knownOn(), taxYear);
            if (!codes.contains(changes.get(i).code())) {
                throw DraftEntryRefusal.of(Reason.NOT_ENTERED, field + "/code",
                        field + "/code is not a component of employment " + employmentId);
            }
        }
    }

    private void requirePayslipsFit(String at, TaxYearId taxYear) {
        YearMonth previous = null;
        for (int i = 0; i < payslips.size(); i++) {
            String field = at + "/payslips/" + i;
            LocalDate paidOn = payslips.get(i).paidOn();
            requireWithEmployer(field + "/paidOn", paidOn, taxYear, field + " is paid outside the period with the employer");
            YearMonth month = YearMonth.from(paidOn);
            if (previous != null && !month.isAfter(previous)) {
                throw DraftEntryRefusal.ofDay(Reason.PAYSLIP_NOT_IN_A_LATER_MONTH, field + "/paidOn", previous.plusMonths(1).atDay(1),
                        Optional.of(lastDay(taxYear)), field + " must fall in a later month than " + at + "/payslips/"
                        + (i - 1) + ": runs are monthly, one payslip each, in date order");
            }
            previous = month;
        }
    }

    private void requireParticularsFit(String at, int employmentCount, TaxYearId taxYear) {
        LocalDate previous = null;
        for (int i = 0; i < particulars.size(); i++) {
            String field = at + "/particulars/" + i;
            Particulars told = particulars.get(i);
            requireWithEmployer(field + "/furnishedOn", told.furnishedOn(), taxYear,
                    field + "/furnishedOn is outside the period with the employer");
            if (previous != null && !told.furnishedOn().isAfter(previous)) {
                throw DraftEntryRefusal.ofDay(Reason.DAY_NOT_AFTER_THE_LAST, field + "/furnishedOn", previous.plusDays(1),
                        Optional.of(lastDay(taxYear)), field + "/furnishedOn must be later than " + at + "/particulars/" + (i - 1));
            }
            previous = told.furnishedOn();
            requireCredit(field + "/taxDeducted", told.taxDeducted(), told.kinds().contains(FurnishedParticular.TAX_DEDUCTED));
            requireCredit(field + "/taxCollected", told.taxCollected(), told.kinds().contains(FurnishedParticular.TAX_COLLECTED));
            if (employmentCount < 2 && told.kinds().contains(FurnishedParticular.OTHER_EMPLOYER_SALARY)) {
                throw DraftEntryRefusal.of(Reason.NO_OTHER_EMPLOYMENT, field + "/kinds", field
                        + "/kinds tells another employer's salary, but /entered/employments holds no other employment");
            }
        }
    }

    private static void requireCredit(String field, Money amount, boolean told) {
        if (told != amount.isGreaterThan(Money.ZERO)) {
            throw DraftEntryRefusal.of(Reason.CREDIT_DOES_NOT_MATCH_ITS_KIND, field, field
                    + " is stated exactly when its kind is among the particulars, and is then more than nil");
        }
    }

    private static void requireInYear(String field, LocalDate day, TaxYearId taxYear) {
        requireInYear(field, day, taxYear, taxYear.startsOn(), taxYear.endsOn());
    }

    private static void requireInYear(String field, LocalDate day, TaxYearId taxYear, LocalDate first, LocalDate last) {
        if (!taxYear.contains(day)) {
            throw DraftEntryRefusal.ofDay(Reason.DAY_OUTSIDE_TAX_YEAR, field, first, Optional.of(last), field
                    + " must fall in the tax year, " + taxYear.startsOn() + " to " + taxYear.endsOn());
        }
    }

    /** Refuses a day outside the year, or outside the part of it the person was with the employer. */
    private void requireWithEmployer(String field, LocalDate day, TaxYearId taxYear, String outside) {
        LocalDate first = joinedOn.orElse(taxYear.startsOn());
        requireInYear(field, day, taxYear, first, lastDay(taxYear));
        if (day.isBefore(first) || day.isAfter(lastDay(taxYear))) {
            throw DraftEntryRefusal.ofDay(Reason.DAY_OUTSIDE_EMPLOYMENT, field, first, Optional.of(lastDay(taxYear)), outside);
        }
    }

    private LocalDate lastDay(TaxYearId taxYear) {
        return leftOn.orElse(taxYear.endsOn());
    }
}
