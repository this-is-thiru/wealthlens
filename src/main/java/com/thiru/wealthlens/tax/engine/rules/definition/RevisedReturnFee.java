package com.thiru.wealthlens.tax.engine.rules.definition;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.MonthDay;
import java.util.Optional;

/**
 * The fee for a return revised long after the tax year (2025 s.428(b), as substituted by the Finance Act, 2026 s.96; 1961 s.234-I,
 * as inserted by its s.16; W-631): a lower fee where total income does not exceed an amount, the fee otherwise.
 *
 * @param from the first day, in the year after the tax year, a revision is charged on
 * @param incomeAtMost the total income up to which the lower fee applies: "does not exceed", so equal is lower
 * @param lowerFee the lower fee
 * @param fee the fee in any other case
 * @param reading what to tell the person where the section's words leave the first day open; empty where they do not
 */
public record RevisedReturnFee(MonthDay from, Money incomeAtMost, Money lowerFee, Money fee, Optional<String> reading)
        implements RuleDefinition {

    public RevisedReturnFee {
        if (from == null || incomeAtMost == null || lowerFee == null || fee == null || !lowerFee.isGreaterThan(Money.ZERO)
                || !fee.isGreaterThan(Money.ZERO)) {
            throw new IllegalArgumentException("A revised-return fee needs its first day, an income and two fees above nil, but was "
                    + from + ", " + incomeAtMost + ", " + lowerFee + " and " + fee);
        }
        if (reading == null || reading.filter(String::isBlank).isPresent()) {
            throw new IllegalArgumentException("A revised-return fee's reading is empty or says something");
        }
    }

    /** The fee on a total income of {@code totalIncome}. */
    public Money feeFor(Money totalIncome) {
        return totalIncome.isLessThanOrEqual(incomeAtMost) ? lowerFee : fee;
    }
}
