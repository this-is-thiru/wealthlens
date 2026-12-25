package com.thiru.wealthlens.tax.engine.input;

import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;

/**
 * The part of salary or family pension received in arrears or in advance this year that belongs to one other tax year, with
 * that year's tax as the person worked it out — one line of Form No. 39, Part B, row 3(i), for the relief under 2025 s.157(1)
 * (Rules 2026 r.73(1) Table Sl. 1; W-089a, D-1199).
 *
 * <p>The earlier year's tax is entered, not computed: the year it belongs to may be one no pack here ships, or one whose
 * facts this draft does not hold (C1a). The year of receipt's own side, C and D, the engine computes.
 *
 * @param relatesTo the tax year the share belongs to; never the year it was received
 * @param amount the share of the additional salary or family pension that belongs to {@code relatesTo}
 * @param taxOnTotalIncome G: the tax payable on that year's total income
 * @param taxOnEnhancedTotalIncome F: the tax payable on that year's total income increased by {@code amount}
 */
public record AdditionalSalaryShare(TaxYearId relatesTo, Money amount, Money taxOnTotalIncome, Money taxOnEnhancedTotalIncome) {

    public AdditionalSalaryShare {
        if (relatesTo == null || amount == null || taxOnTotalIncome == null || taxOnEnhancedTotalIncome == null) {
            throw new IllegalArgumentException("A share of additional salary needs the tax year it belongs to, its amount, and"
                    + " that year's tax on its total income without it and with it");
        }
        if (amount.isLessThanOrEqual(Money.ZERO)) {
            throw new IllegalArgumentException("A share of additional salary for " + relatesTo.label() + " must be above nil");
        }
        if (taxOnTotalIncome.isLessThan(Money.ZERO)) {
            throw new IllegalArgumentException("The tax on " + relatesTo.label() + "'s total income may not be negative");
        }
        if (taxOnEnhancedTotalIncome.isLessThan(taxOnTotalIncome)) {
            throw new IllegalArgumentException("The tax on " + relatesTo.label() + "'s total income with the share added"
                    + " may not be less than the tax without it");
        }
    }

    /** E: the tax on this share, had it been received in the year it belongs to (r.73(1) Table Sl. 1, Step 3). */
    public Money taxInItsOwnYear() {
        return taxOnEnhancedTotalIncome.minus(taxOnTotalIncome);
    }
}
