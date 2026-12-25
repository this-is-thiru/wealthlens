package com.thiru.wealthlens.tax.engine.rules.temporal;

import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import java.time.LocalDate;
import java.time.Period;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.modulith.NamedInterface;

/**
 * The temporal coordinate one computation carries. Assembled once, per computation.
 *
 * <p>{@code D-YEARKEY} — key everything on the tax year — is the common case, not the rule. s.197(3)
 * turns on whether land was acquired before 23 July 2024, so a computation made decades from now
 * still needs that date; loan-sanction windows turn on when the loan was sanctioned; late-filing
 * interest turns on when the return was filed. Each rule declares its {@link TemporalAxis}, and this
 * supplies the date for it.
 *
 * @param taxYear the year being computed
 * @param taxYearStart 1 April of that year
 * @param taxYearEnd 31 March following
 * @param asOfDate when this computation is being made — distinct from the year, and what makes a
 *     filing position date-dependent while the computation itself is not
 * @param axisDates per-fact dates supplied by the node that needs them
 */
@NamedInterface("input")
public record TemporalContext(
        TaxYearId taxYear,
        LocalDate taxYearStart,
        LocalDate taxYearEnd,
        LocalDate asOfDate,
        Map<TemporalAxis, LocalDate> axisDates) {

    public TemporalContext {
        if (taxYear == null || taxYearStart == null || taxYearEnd == null || asOfDate == null) {
            throw new IllegalArgumentException("A TemporalContext needs a year, its bounds and an as-of date");
        }
        if (axisDates == null) {
            throw new IllegalArgumentException("axisDates may not be null; pass an empty map instead");
        }
        if (!taxYearStart.isBefore(taxYearEnd)) {
            throw new IllegalArgumentException(
                    "Tax year " + taxYear + " starts " + taxYearStart + " and ends " + taxYearEnd);
        }
        axisDates = Map.copyOf(axisDates);
    }

    /** A year-keyed context, for the common case where no rule needs a per-fact date. */
    public static TemporalContext forTaxYear(TaxYearId taxYear, LocalDate asOfDate) {
        return new TemporalContext(
                taxYear, taxYear.startsOn(), taxYear.endsOn(), asOfDate, Map.of());
    }

    /**
     * The date to read a rule against.
     *
     * <p>A year-keyed rule reads at year end, which is when the year's law is settled. Every other
     * axis must have been supplied.
     *
     * @throws MissingTemporalCoordinateException if a non-year axis has no date — see that class
     */
    public LocalDate on(TemporalAxis axis) {
        if (axis == TemporalAxis.TAX_YEAR) {
            return taxYearEnd;
        }
        return Optional.ofNullable(axisDates.get(axis))
                .orElseThrow(() -> new MissingTemporalCoordinateException(axis));
    }

    /**
     * The highest age a person born on {@code born} reaches in this tax year: the completed years on the day after the
     * year ends, since an age is reached on the day before its anniversary. One born on 1 April is therefore 60 (or 80)
     * on 31 March, the year's last day.
     *
     * <p>Supreme Court, Prabhu Dayal Sesma v. State of Rajasthan, (1986) 4 SCC 59: "in the absence of any express
     * provision … he attains the specified age on the day preceding, the anniversary of his birthday"; CBDT Circular
     * No. 28/2016 applies it to the Act, and 2025 s.536(2)(j) keeps that circular in force. It is the rule for reckoning
     * an age, the same in every year; the ages a rule turns on stay rule data (W-439).
     */
    public int ageReached(LocalDate born) {
        return Period.between(born, taxYearEnd.plusDays(1)).getYears();
    }

    /** The same context with one axis date supplied. */
    public TemporalContext with(TemporalAxis axis, LocalDate date) {
        Map<TemporalAxis, LocalDate> merged = new EnumMap<>(TemporalAxis.class);
        merged.putAll(axisDates);
        merged.put(axis, date);
        return new TemporalContext(taxYear, taxYearStart, taxYearEnd, asOfDate, merged);
    }
}
