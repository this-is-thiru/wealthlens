package com.thiru.wealthlens.tax.engine.rules.money;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * An exact rupee amount.
 *
 * <p>The rest of this codebase holds money as a canonicalised {@code double} through
 * {@code TMoney}, and that decision (TL-8) is correct for a personal tracker. This module is the
 * case TL-8 section 7 names as its own trigger: <i>"a regulator or auditor requires exact decimal
 * storage &mdash; for a personal tracker this is remote; for anything filed on someone else's behalf
 * it is not."</i> This module produces figures a person files on.
 *
 * <p>The migration cost that made {@code BigDecimal} premature for the ledger &mdash; some 170
 * declarations and every stored document &mdash; does not exist here: this is a new module with no
 * data. The two representations meet at exactly one seam, {@code MoneyBridge}, and only inbound.
 *
 * <p>This is one of two packages permitted to call {@link BigDecimal#setScale(int, RoundingMode)};
 * see {@code ArchitectureTest.money_rounding_lives_in_one_place}.
 */
public record Money(BigDecimal amountInRupees) implements Comparable<Money> {

    /** Rupees and paise. The smallest unit that exists. */
    public static final int SCALE = 2;

    /**
     * Twelve digits for intermediates, so a percentage of salary is not rounded until it becomes a
     * {@code Money}. Rounding at every step and rounding once produce different answers, and only
     * one of them can be derived by hand from the rulebook.
     */
    public static final MathContext CALC = new MathContext(12, RoundingMode.HALF_UP);

    public static final Money ZERO = of("0");
    public static final Money TEN = of("10");

    public Money {
        if (amountInRupees == null) {
            throw new IllegalArgumentException("A money amount may not be null");
        }
        amountInRupees = amountInRupees.setScale(SCALE, RoundingMode.HALF_UP);
    }

    public static Money of(String rupees) {
        return new Money(new BigDecimal(rupees));
    }

    public static Money ofExact(BigDecimal raw) {
        return new Money(raw);
    }

    public Money plus(Money other) {
        return ofExact(amountInRupees.add(other.amountInRupees));
    }

    public Money minus(Money other) {
        return ofExact(amountInRupees.subtract(other.amountInRupees));
    }

    /**
     * An exact whole multiple — {@code ₹3,000 × 24 months} and the like.
     *
     * <p>Exact by construction, so unlike {@link Rate#of} there is nothing to round: an integer
     * multiple of a two-decimal amount is a two-decimal amount. It takes an {@code int} rather than
     * a {@code Money} or a {@code BigDecimal} precisely so that it cannot be used to scale by a
     * fraction, which is what {@link Rate} is for.
     *
     * @param multiplier a count — children, months, journeys — never a rate
     */
    public Money times(int multiplier) {
        return ofExact(amountInRupees.multiply(BigDecimal.valueOf(multiplier)));
    }

    /**
     * This amount's share for {@code part} units of {@code whole} — a year's figure for part of the year.
     *
     * <p>The one division proration needs (D-097): multiplied by the count, divided once at {@link #CALC}, and
     * rounded once to paise here. It takes counts, never a rate, so the only fraction it can express is one a
     * proration basis has counted; {@code ProrationBasis#apportion} is its caller.
     *
     * @param part the units the share covers, from 0 to {@code whole}
     * @param whole the units in the whole, more than 0
     */
    public Money apportioned(int part, int whole) {
        if (whole <= 0 || part < 0 || part > whole) {
            throw new IllegalArgumentException("A share needs 0 <= part <= whole and whole > 0; got " + part + " of " + whole);
        }
        return ofExact(amountInRupees.multiply(BigDecimal.valueOf(part)).divide(BigDecimal.valueOf(whole), CALC));
    }

    /**
     * This amount scaled by a ratio of two counts — one year's index over another's (D-115), which may exceed one.
     * Multiplied, divided once at {@link #CALC} and rounded once to paise, as {@link #apportioned} is.
     *
     * @param numerator the count above, 0 or more
     * @param denominator the count below, more than 0
     */
    public Money scaledBy(int numerator, int denominator) {
        if (denominator <= 0 || numerator < 0) {
            throw new IllegalArgumentException("A ratio needs numerator >= 0 and denominator > 0; got " + numerator
                    + " over " + denominator);
        }
        return ofExact(amountInRupees.multiply(BigDecimal.valueOf(numerator))
                .divide(BigDecimal.valueOf(denominator), CALC));
    }

    /**
     * This amount scaled by a ratio of two amounts — a fund's income over its balance (S4 r.16; D-127). Multiplied,
     * divided once at {@link #CALC} and rounded once to paise, as {@link #scaledBy(int, int)} is; a ratio of money
     * to money cannot be a {@link Rate}, which is a percentage the statute states.
     *
     * @param numerator the amount above, 0 or more
     * @param denominator the amount below, more than 0
     */
    public Money scaledBy(Money numerator, Money denominator) {
        if (!denominator.isGreaterThan(ZERO) || numerator.isLessThan(ZERO)) {
            throw new IllegalArgumentException("A ratio needs numerator >= 0 and denominator > 0; got " + numerator
                    + " over " + denominator);
        }
        return ofExact(amountInRupees.multiply(numerator.amountInRupees).divide(denominator.amountInRupees, CALC));
    }

    /**
     * The amount as a reader writes it, grouped the Indian way — thousands, then every two digits for lakhs and crores —
     * with paise only where there are any: what an explanation prints (W-116, D-671).
     */
    public String inIndianNotation() {
        BigDecimal absolute = amountInRupees.abs();
        BigDecimal whole = absolute.setScale(0, RoundingMode.DOWN);
        String digits = whole.toPlainString();
        StringBuilder grouped = new StringBuilder();
        int head = Math.max(0, digits.length() - 3);
        for (int i = 0; i < head; i++) {
            if (i > 0 && (head - i) % 2 == 0) {
                grouped.append(',');
            }
            grouped.append(digits.charAt(i));
        }
        if (head > 0) {
            grouped.append(',');
        }
        grouped.append(digits.substring(head));
        BigDecimal paise = absolute.subtract(whole);
        String fraction = paise.signum() == 0 ? "" : paise.setScale(2, RoundingMode.HALF_EVEN).toPlainString().substring(1);
        return (amountInRupees.signum() < 0 ? "-" : "") + "₹" + grouped + fraction;
    }

    /**
     * This amount raised to the next whole rupee, a whole amount left as it is (W-326b, D-697): what must be paid to
     * reach a figure, where paise short would fall short of it.
     */
    public Money upToWholeRupee() {
        return ofExact(amountInRupees.setScale(0, RoundingMode.CEILING));
    }

    /** Clamps a negative amount to zero. Named for what it does, not for what it guards against. */
    public Money floorAtZero() {
        return amountInRupees.signum() < 0 ? ZERO : this;
    }

    public boolean isLessThan(Money other) {
        return compareTo(other) < 0;
    }

    public boolean isLessThanOrEqual(Money other) {
        return compareTo(other) <= 0;
    }

    public boolean isGreaterThan(Money other) {
        return compareTo(other) > 0;
    }

    /** Whether the amount has no paise — a rounding step is stated in whole rupees (D-078). */
    public boolean isWholeRupees() {
        return amountInRupees.remainder(BigDecimal.ONE).signum() == 0;
    }

    public static Money min(Money left, Money right) {
        return left.isLessThan(right) ? left : right;
    }

    public static Money max(Money left, Money right) {
        return left.isLessThan(right) ? right : left;
    }

    /**
     * Rounds to a multiple of {@code step}: paise ignored, then up to the next multiple if what is left over is
     * {@code upFrom} or more, down otherwise — s.516's method when the step is ₹10 and the round-up point ₹5, which
     * the rounding row states (D-316). So with those, 1,234.99 rounds to 1,230, not to 1,240.
     *
     * <p>Applied to the magnitude with the sign restored. The section is written for a positive amount, and "increased
     * to the next higher" is ambiguous for a refund; rule ROUND-NEG-001 is recorded as STATUS UNCLEAR and this is the
     * reading it states.
     *
     * @param step a positive whole number of rupees
     * @param upFrom a positive whole number of rupees, at most {@code step}
     */
    public Money roundToMultiple(Money step, Money upFrom) {
        BigDecimal wholeRupees = amountInRupees.abs().setScale(0, RoundingMode.DOWN);
        BigDecimal leftOver = wholeRupees.remainder(step.amountInRupees);
        BigDecimal rounded = leftOver.compareTo(upFrom.amountInRupees) >= 0
                ? wholeRupees.subtract(leftOver).add(step.amountInRupees)
                : wholeRupees.subtract(leftOver);
        return new Money(amountInRupees.signum() < 0 ? rounded.negate() : rounded);
    }

    @Override
    public int compareTo(Money other) {
        return amountInRupees.compareTo(other.amountInRupees);
    }

    @Override
    public String toString() {
        return amountInRupees.toPlainString();
    }
}
