package com.thiru.wealthlens.tax.engine.input;

import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * A gratuity, a compensation on termination or a commuted pension received in one sum this year, with the earlier years'
 * figures Form No. 39 asks for — the receipt relieved at the earlier years' average rate under 2025 s.157(1) (Rules 2026
 * r.73(1) Table Sl. 2 – 5; Form No. 39 rows 4 – 7; W-089a1, D-1202).
 *
 * <p>The amount is the sum received, as the Table's "gratuity received in the relevant tax year" reads — not what is left
 * of it after an exemption (C1a). Which Table row takes it, and how many earlier years it needs, are the rows' (C2): this
 * record holds only the facts they read.
 *
 * @param nature what was received
 * @param amount the sum received this year; above nil
 * @param serviceYears completed years of past or continuous service, where a row reads them
 * @param unexpiredTermYears completed years of the term of employment left unexpired at termination, where a row reads them
 * @param voluntaryRetirementDeductionClaimed whether the relief for an amount received on voluntary retirement was claimed
 *     on this income, this year or any other — a deduction under 2025 s.19(1) Table Sl. 12, what s.157(2) bars relief on, or
 *     for TY 2025-26 an exemption under 1961 s.10(10C), what the s.89 proviso bars it on (W-089a2 C2a)
 * @param earlierYears each earlier year's total income and the tax on it as increased by its share of the receipt, one
 *     entry a year
 */
public record LumpSumReceipt(
        Nature nature,
        Money amount,
        Optional<Integer> serviceYears,
        Optional<Integer> unexpiredTermYears,
        boolean voluntaryRetirementDeductionClaimed,
        List<EarlierYear> earlierYears) {

    /** What was received — Form No. 39 row 8, "Nature of receipt". */
    public enum Nature {
        GRATUITY,
        TERMINATION_COMPENSATION,
        COMMUTED_PENSION
    }

    /**
     * One earlier year's line of Form No. 39 row 4(ii) – 7(ii): column B, the total income, and column D, the tax on it as
     * increased by the year's share of the receipt. The tax is entered, not computed: the year may be one no pack here
     * ships (C1a).
     *
     * @param year the earlier tax year
     * @param totalIncome column B: that year's total income; nil or more
     * @param taxOnEnhancedTotalIncome column D: the tax payable on that total income increased by the share; nil or more
     */
    public record EarlierYear(TaxYearId year, Money totalIncome, Money taxOnEnhancedTotalIncome) {

        public EarlierYear {
            if (year == null || totalIncome == null || taxOnEnhancedTotalIncome == null) {
                throw new IllegalArgumentException("An earlier year of a lump-sum receipt needs the year, its total"
                        + " income and the tax on it as increased by the receipt's share");
            }
            if (totalIncome.isLessThan(Money.ZERO) || taxOnEnhancedTotalIncome.isLessThan(Money.ZERO)) {
                throw new IllegalArgumentException(year.label() + "'s total income and tax may not be negative");
            }
        }
    }

    public LumpSumReceipt {
        if (nature == null || amount == null || serviceYears == null || unexpiredTermYears == null
                || earlierYears == null) {
            throw new IllegalArgumentException("A lump-sum receipt needs its nature, amount and earlier years; pass"
                    + " Optional.empty() for service or an unexpired term not entered");
        }
        if (!amount.isGreaterThan(Money.ZERO)) {
            throw new IllegalArgumentException("A lump-sum receipt must be above nil, not " + amount);
        }
        if (serviceYears.filter(years -> years < 0).isPresent()
                || unexpiredTermYears.filter(years -> years < 0).isPresent()) {
            throw new IllegalArgumentException("Years of service or of an unexpired term may not be negative");
        }
        earlierYears = List.copyOf(earlierYears);
        Set<TaxYearId> seen = new HashSet<>();
        earlierYears.forEach(earlier -> {
            if (!seen.add(earlier.year())) {
                throw new IllegalArgumentException("A lump-sum receipt lists " + earlier.year().label() + " twice");
            }
        });
    }
}
