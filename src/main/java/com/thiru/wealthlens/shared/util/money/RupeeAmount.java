package com.thiru.wealthlens.shared.util.money;

import com.fasterxml.jackson.annotation.JsonValue;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * An exact rupee amount, held as a {@link BigDecimal} at paise scale.
 *
 * <p>This is deliberately <b>not</b> {@link TMoney}: {@code TMoney} canonicalises a {@code double} so that
 * every route to ₹145.38 produces the same {@code double} (TL-8 Option B). A dated ledger needs more than
 * identity — a credit allocated across instalments must leave a real paise, so this holds the exact decimal.
 * The two representations sit in one package and must not be mixed; the chit calculator uses this one.
 *
 * <p>An amount is exact to paise: more than two decimals is refused, never rounded, so a mistyped entry
 * cannot silently become a different amount. Derivation boundaries round once, {@code HALF_UP}.
 *
 * @param amount the amount in rupees, at {@link #PAISE_SCALE}
 */
public record RupeeAmount(BigDecimal amount) {

    /** Indian currency resolves to paise; two places is the smallest unit that exists. */
    public static final int PAISE_SCALE = 2;

    /** Half up, which is how money rounds outside of banking. */
    private static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    /** The largest amount the calculator accepts: ₹99,99,99,99,999.99. A larger one is refused, not clamped. */
    private static final BigDecimal LIMIT = new BigDecimal("99999999999.99");

    public static final RupeeAmount ZERO = new RupeeAmount(BigDecimal.ZERO);

    public RupeeAmount {
        Objects.requireNonNull(amount, "A RupeeAmount needs an amount; pass RupeeAmount.ZERO for nothing");
        if (amount.signum() == 0) {
            amount = BigDecimal.ZERO.setScale(PAISE_SCALE);
        } else {
            if ((long) amount.precision() - amount.scale() > LIMIT.precision() - LIMIT.scale()) {
                throw new IllegalArgumentException("An amount is at most " + LIMIT.toPlainString() + ", but was "
                        + describe(amount));
            }
            if (amount.stripTrailingZeros().scale() > PAISE_SCALE) {
                throw new IllegalArgumentException("An amount is exact to paise, but was " + describe(amount)
                        + "; it has more than two decimals");
            }
            BigDecimal paise = amount.setScale(PAISE_SCALE, ROUNDING);
            if (paise.abs().compareTo(LIMIT) > 0) {
                throw new IllegalArgumentException("An amount is at most " + LIMIT.toPlainString() + ", but was "
                        + describe(paise));
            }
            amount = paise;
        }
    }

    /** A short form for an error: numeric text when small, scientific notation when the exponent or scale is huge. */
    private static String describe(BigDecimal amount) {
        return amount.precision() <= 30 && amount.scale() >= -30 && amount.scale() <= 30
                ? amount.toPlainString() : amount.toString();
    }

    /** An amount from text, as a request or a fixture writes it. */
    public static RupeeAmount of(String rupees) {
        return new RupeeAmount(new BigDecimal(rupees));
    }

    /** An amount from a value already read. */
    public static RupeeAmount of(BigDecimal rupees) {
        return new RupeeAmount(rupees);
    }

    /** An amount from a computed value (a present value), rounded once to paise {@code HALF_UP}. */
    public static RupeeAmount rounded(double value) {
        return rounded(BigDecimal.valueOf(value));
    }

    /** An amount from an unrounded decimal calculation. */
    public static RupeeAmount rounded(BigDecimal value) {
        return new RupeeAmount(value.setScale(PAISE_SCALE, ROUNDING));
    }

    /** An amount raised to the next whole rupee, so that a payment never falls short of what it must cover. */
    public static RupeeAmount roundedUpToRupee(BigDecimal value) {
        return new RupeeAmount(value.setScale(0, RoundingMode.CEILING));
    }

    public RupeeAmount plus(RupeeAmount other) {
        return new RupeeAmount(amount.add(other.amount));
    }

    public RupeeAmount minus(RupeeAmount other) {
        return new RupeeAmount(amount.subtract(other.amount));
    }

    public RupeeAmount negate() {
        return new RupeeAmount(amount.negate());
    }

    public RupeeAmount abs() {
        return new RupeeAmount(amount.abs());
    }

    /** The amount repeated a whole number of times; exact. */
    public RupeeAmount times(int multiplier) {
        return new RupeeAmount(amount.multiply(BigDecimal.valueOf(multiplier)));
    }

    /** The amount scaled by a fraction — a ticket share, a rate — rounded once to paise {@code HALF_UP}. */
    public RupeeAmount times(BigDecimal factor) {
        return new RupeeAmount(amount.multiply(factor).setScale(PAISE_SCALE, ROUNDING));
    }

    public boolean isZero() {
        return amount.signum() == 0;
    }

    public boolean isNegative() {
        return amount.signum() < 0;
    }

    public boolean isPositive() {
        return amount.signum() > 0;
    }

    public boolean isGreaterThan(RupeeAmount other) {
        return amount.compareTo(other.amount) > 0;
    }

    public boolean isLessThan(RupeeAmount other) {
        return amount.compareTo(other.amount) < 0;
    }

    /** The plain amount, as JSON writes it. */
    @JsonValue
    public BigDecimal json() {
        return amount;
    }

    @Override
    public String toString() {
        return amount.toPlainString();
    }
}
