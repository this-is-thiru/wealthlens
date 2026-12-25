package com.thiru.wealthlens.tax.engine.rules.money;

import java.math.BigDecimal;
import java.util.List;

/**
 * An average rate of tax: the tax on a total income divided by that income — R1, R2 – R4 and RAvg of Rules 2026 r.73(1)
 * Table Sl. 2 – 5, column E and rows (iii) and (vi) of Form No. 39 rows 4 – 7 (W-089a1, D-1202).
 *
 * <p>Not a {@link Rate}: a rate is a percentage the statute states, and this one is worked out from two amounts. The Form
 * gives no rounding for it, so it is held at {@link Money#CALC}'s twelve digits, and the amount it yields is rounded to
 * paise once, when it is applied (W-089a1 C4).
 *
 * @param fraction the tax over the income, as a fraction
 */
public record AverageRate(BigDecimal fraction) {

    public static final AverageRate ZERO = new AverageRate(BigDecimal.ZERO);

    public AverageRate {
        if (fraction == null || fraction.signum() < 0) {
            throw new IllegalArgumentException("An average rate of tax must be nil or more, not " + fraction);
        }
    }

    /**
     * The tax over the income it is charged on. Nil tax is a nil rate whatever the income, so a year with no income and no
     * tax has a rate, as Form No. 39 needs one for every year it lists.
     *
     * @throws IllegalArgumentException if the tax is negative, or above nil on an income that is not
     */
    public static AverageRate of(Money tax, Money income) {
        if (tax.isLessThan(Money.ZERO)) {
            throw new IllegalArgumentException("Tax of " + tax + " cannot give an average rate");
        }
        if (tax.equals(Money.ZERO)) {
            return ZERO;
        }
        if (!income.isGreaterThan(Money.ZERO)) {
            throw new IllegalArgumentException("Tax of " + tax + " on an income of " + income + " has no average rate");
        }
        return new AverageRate(tax.amountInRupees().divide(income.amountInRupees(), Money.CALC));
    }

    /** The mean of the rates — RAvg, "(R2 + R3 + R4) / 3". */
    public static AverageRate mean(List<AverageRate> rates) {
        if (rates == null || rates.isEmpty()) {
            throw new IllegalArgumentException("A mean of average rates needs at least one rate");
        }
        BigDecimal total = rates.stream().map(AverageRate::fraction).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new AverageRate(total.divide(BigDecimal.valueOf(rates.size()), Money.CALC));
    }

    /** The amount at this rate, rounded to paise once (2025 s.392(2)(b): tax at the average rate of s.392(1); W-458). */
    public Money applyTo(Money amount) {
        return excessOver(ZERO, amount);
    }

    /**
     * The amount times this rate's excess over the lower one — "G x (R1 - RAvg), if R1 exceeds RAvg" — rounded to paise
     * once; nil where this rate does not exceed it.
     */
    public Money excessOver(AverageRate lower, Money amount) {
        BigDecimal excess = fraction.subtract(lower.fraction);
        if (excess.signum() <= 0) {
            return Money.ZERO;
        }
        return Money.ofExact(amount.amountInRupees().multiply(excess, Money.CALC));
    }
}
