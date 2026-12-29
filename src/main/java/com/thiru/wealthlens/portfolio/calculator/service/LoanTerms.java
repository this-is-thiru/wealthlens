package com.thiru.wealthlens.portfolio.calculator.service;

import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.ZERO;
import static java.math.BigDecimal.valueOf;
import static java.math.MathContext.DECIMAL128;
import static java.math.RoundingMode.HALF_UP;

import com.thiru.wealthlens.portfolio.calculator.dto.LoanRefusal;
import com.thiru.wealthlens.portfolio.calculator.dto.LoanRefusal.Reason;
import com.thiru.wealthlens.portfolio.calculator.dto.LoanRequest;
import com.thiru.wealthlens.portfolio.calculator.dto.LoanRequest.Question;
import com.thiru.wealthlens.shared.util.money.RupeeAmount;
import java.math.BigDecimal;
import java.math.MathContext;

/** Keeps full precision for inverse calculations until the contractual payment is fixed. */
record LoanTerms(BigDecimal principal, BigDecimal annualPercent, int months, BigDecimal payment) {
    // Guard digits keep small rates significant when subtracting the discount factor from one.
    private static final MathContext DISCOUNT_PRECISION = new MathContext(64);
    static final int MAX_MONTHS = 1200;
    private static final BigDecimal ANNUAL_PERCENT_FACTOR = valueOf(12 * 100);

    static LoanTerms solve(LoanRequest request) {
        Question question = request.calculationType();
        requireKnownFacts(request, question);
        BigDecimal principal = request.principalAmount();
        BigDecimal rate = request.rateOfInterest();
        if (question == Question.EMI) {
            return forLength(principal, rate, request.months());
        }
        if ((request.monthlyPayment() == null) == (request.totalRepaid() == null)) {
            throw LoanRefusal.of(Reason.PAYMENT_OR_TOTAL_NEEDED, "Give exactly one of 'monthlyPayment' and 'totalRepaid'");
        }
        if (question == Question.TIME_PERIOD) {
            if (request.totalRepaid() != null) {
                return forLength(principal, rate, monthsForTotal(principal, rate, request.totalRepaid()));
            }
            BigDecimal firstInterest = principal.multiply(monthlyRate(rate), DECIMAL128);
            if (request.monthlyPayment().compareTo(firstInterest) <= 0) {
                throw LoanRefusal.notAbove(Reason.PAYMENT_WITHIN_INTEREST, RupeeAmount.rounded(firstInterest).amount(),
                        "monthlyPayment must exceed the first month's interest");
            }
            return new LoanTerms(principal, rate, MAX_MONTHS, RupeeAmount.roundedUpToRupee(request.monthlyPayment()).amount());
        }
        int months = request.months();
        BigDecimal payment = request.totalRepaid() == null ? request.monthlyPayment()
                : request.totalRepaid().divide(valueOf(months), DECIMAL128);
        if (question == Question.PRINCIPAL_AMOUNT) {
            principal = payment.multiply(presentValueFactor(monthlyRate(rate), months), DECIMAL128);
        } else {
            rate = solveRate(principal, payment, months);
        }
        return new LoanTerms(principal, rate, months, RupeeAmount.roundedUpToRupee(payment).amount());
    }

    private static void requireKnownFacts(LoanRequest request, Question question) {
        if (question != Question.PRINCIPAL_AMOUNT && request.principalAmount() == null) {
            throw LoanRefusal.missing("principalAmount");
        }
        if (question != Question.RATE_OF_INTEREST && request.rateOfInterest() == null) {
            throw LoanRefusal.missing("rateOfInterest");
        }
        if (question != Question.TIME_PERIOD && request.months() == null) {
            throw LoanRefusal.missing("months");
        }
    }

    static LoanTerms forLength(BigDecimal principal, BigDecimal annualPercent, int months) {
        BigDecimal rate = monthlyRate(annualPercent);
        BigDecimal factor = presentValueFactor(rate, months);
        BigDecimal payment = RupeeAmount.roundedUpToRupee(principal.divide(factor, DECIMAL128)).amount();
        // Even if the discount is smaller than the working precision, some principal must be paid.
        if (payment.compareTo(principal.multiply(rate, DECIMAL128)) <= 0) {
            payment = payment.add(ONE);
        }
        return new LoanTerms(principal, annualPercent, months, payment);
    }

    BigDecimal monthlyRate() {
        return monthlyRate(annualPercent);
    }

    private static BigDecimal monthlyRate(BigDecimal annualPercent) {
        return annualPercent.divide(ANNUAL_PERCENT_FACTOR, DECIMAL128);
    }

    // Present value of one rupee paid at the end of each month.
    private static BigDecimal presentValueFactor(BigDecimal rate, int months) {
        if (rate.signum() == 0) {
            return valueOf(months);
        }
        return ONE.subtract(ONE.add(rate).pow(-months, DISCOUNT_PRECISION)).divide(rate, DISCOUNT_PRECISION);
    }

    /** A rate as answered: four decimals. A percentage is not money, so it does not round to paise. */
    static BigDecimal quotedPercent(BigDecimal annualPercent) {
        return annualPercent.divide(ONE, 4, HALF_UP);
    }

    static BigDecimal solveRate(BigDecimal principal, BigDecimal payment, int months) {
        if (principal.signum() <= 0 || payment.signum() <= 0 || months < 1 || months > 600) {
            throw new IllegalArgumentException("Give positive principalAmount and monthlyPayment and 1 to 600 months");
        }
        int comparison = payment.compareTo(principal.divide(valueOf(months), DECIMAL128));
        if (comparison < 0) {
            throw LoanRefusal.of(Reason.PAYMENTS_BELOW_PRINCIPAL, "The payments add up to less than principalAmount");
        }
        if (comparison == 0) {
            return ZERO;
        }
        BigDecimal low = ZERO;
        BigDecimal high = ONE;
        if (payment.multiply(presentValueFactor(high, months), DECIMAL128).compareTo(principal) > 0) {
            throw LoanRefusal.of(Reason.RATE_TOO_HIGH, "The rateOfInterest exceeds 100% a month");
        }
        for (int step = 0; step < 128; step++) {
            BigDecimal middle = low.add(high).divide(valueOf(2), DECIMAL128);
            BigDecimal value = payment.multiply(presentValueFactor(middle, months), DECIMAL128);
            if (value.subtract(principal).abs().compareTo(principal.scaleByPowerOfTen(-26)) <= 0) {
                return middle.multiply(ANNUAL_PERCENT_FACTOR);
            }
            if (value.compareTo(principal) > 0) {
                low = middle;
            } else {
                high = middle;
            }
        }
        throw new IllegalArgumentException("The rateOfInterest did not settle");
    }

    private static int monthsForTotal(BigDecimal principal, BigDecimal rate, BigDecimal total) {
        if (rate.signum() == 0) {
            if (total.compareTo(principal) != 0) {
                throw LoanRefusal.of(Reason.TOTAL_NOT_THE_PRINCIPAL, "Without interest, totalRepaid must equal principalAmount");
            }
            return 1;
        }
        if (total.compareTo(principal) <= 0) {
            throw LoanRefusal.notAbove(Reason.TOTAL_WITHOUT_INTEREST, principal, "With interest, totalRepaid must exceed principalAmount");
        }
        BigDecimal monthly = monthlyRate(rate);
        int low = 1;
        int high = MAX_MONTHS + 1;
        while (low < high) {
            int middle = (low + high) / 2;
            // Cross-multiply to avoid rounding the candidate payment to whole rupees.
            if (principal.multiply(valueOf(middle)).compareTo(total.multiply(presentValueFactor(monthly, middle), DECIMAL128)) >= 0) {
                high = middle;
            } else {
                low = middle + 1;
            }
        }
        if (low > MAX_MONTHS) {
            throw LoanRefusal.of(Reason.LOAN_TOO_LONG, "The loan would exceed 1200 months");
        }
        return low;
    }
}
