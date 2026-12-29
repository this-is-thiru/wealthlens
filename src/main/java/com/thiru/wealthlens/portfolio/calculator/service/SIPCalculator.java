package com.thiru.wealthlens.portfolio.calculator.service;

import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.ZERO;
import static java.math.MathContext.DECIMAL128;

import com.thiru.wealthlens.portfolio.calculator.dto.SIPRefusal;
import com.thiru.wealthlens.portfolio.calculator.dto.SIPRefusal.Reason;
import com.thiru.wealthlens.portfolio.calculator.dto.SIPRequest;
import com.thiru.wealthlens.portfolio.calculator.dto.SIPResponse;
import com.thiru.wealthlens.portfolio.calculator.dto.SIPResponse.Year;
import com.thiru.wealthlens.shared.util.money.RupeeAmount;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/** Uses the same start-of-month cash flows for a projection and for sizing a goal contribution. */
@Service
public class SIPCalculator {

    /** A factor of two is 100% a month, the most a return is solved for, as a loan's rate is. */
    private static final BigDecimal HIGHEST_MONTHLY_FACTOR = BigDecimal.valueOf(2);
    private static final int MONTHS_IN_YEAR = 12;

    public SIPResponse calculate(SIPRequest request) {
        BigDecimal raise = request.stepUpPercent() == null ? ZERO : request.stepUpPercent();
        if (raise.signum() > 0 && request.stepUpFrequency() == null) {
            throw SIPRefusal.of(Reason.FIELD_MISSING, "stepUpFrequency", "Field 'stepUpFrequency' is required for a raise");
        }
        int interval = request.stepUpFrequency() == null ? MONTHS_IN_YEAR : request.stepUpFrequency().getValue();
        Contributions plan = new Contributions(request.months(), ONE.add(raise.movePointLeft(2)), interval);
        return switch (request.calculationType()) {
            case FUTURE_VALUE -> {
                BigDecimal percent = required(request.annualReturnPercent(), "annualReturnPercent");
                yield projection(plan, required(request.initialAmount(), "initialAmount"), monthlyFactor(percent), percent);
            }
            case MONTHLY_AMOUNT -> {
                BigDecimal percent = required(request.annualReturnPercent(), "annualReturnPercent");
                BigDecimal target = required(request.targetAmount(), "targetAmount");
                BigDecimal factor = monthlyFactor(percent);
                BigDecimal initial = RupeeAmount.roundedUpToRupee(target.divide(plan.futureValue(ONE, factor), DECIMAL128)).amount();
                yield projection(plan, initial, factor, percent);
            }
            case ANNUAL_RETURN -> {
                BigDecimal initial = required(request.initialAmount(), "initialAmount");
                BigDecimal factor = factorReaching(required(request.targetAmount(), "targetAmount"), plan, initial);
                yield projection(plan, initial, factor, factor.pow(MONTHS_IN_YEAR, DECIMAL128).subtract(ONE).movePointRight(2));
            }
        };
    }

    private static BigDecimal required(BigDecimal value, String field) {
        if (value == null) {
            throw SIPRefusal.of(Reason.FIELD_MISSING, field, "Field '" + field + "' is required");
        }
        return value;
    }

    private static SIPResponse projection(Contributions plan, BigDecimal initial, BigDecimal factor, BigDecimal annualPercent) {
        List<Year> years = plan.balances(initial, factor).stream().map(balance -> new Year(balance.month(), paise(balance.invested()),
                paise(balance.value().subtract(balance.invested())), paise(balance.value()))).toList();
        Year end = years.getLast();
        return new SIPResponse(initial, LoanTerms.quotedPercent(annualPercent), end.invested(), end.growth(), end.futureValue(), years);
    }

    /** The monthly growth factor that turns the contributions into {@code target}; a larger factor always gives more. */
    private static BigDecimal factorReaching(BigDecimal target, Contributions plan, BigDecimal initial) {
        if (plan.futureValue(initial, HIGHEST_MONTHLY_FACTOR).compareTo(target) < 0) {
            throw SIPRefusal.of(Reason.RETURN_TOO_HIGH, "targetAmount", "Reaching targetAmount would need a return above 100% a month");
        }
        BigDecimal low = ZERO;
        BigDecimal high = HIGHEST_MONTHLY_FACTOR;
        for (int step = 0; step < 160; step++) {
            BigDecimal middle = low.add(high).divide(BigDecimal.valueOf(2), DECIMAL128);
            BigDecimal value = plan.futureValue(initial, middle);
            if (value.subtract(target).abs().compareTo(target.scaleByPowerOfTen(-20)) <= 0) {
                return middle;
            }
            if (value.compareTo(target) > 0) {
                high = middle;
            } else {
                low = middle;
            }
        }
        throw SIPRefusal.of(Reason.RETURN_NOT_FOUND, "targetAmount", "The return that reaches targetAmount did not settle");
    }

    private static BigDecimal paise(BigDecimal amount) {
        return RupeeAmount.rounded(amount).amount();
    }

    private static BigDecimal monthlyFactor(BigDecimal percent) {
        BigDecimal annual = ONE.add(percent.movePointLeft(2));
        if (annual.compareTo(ONE) == 0) {
            return ONE;
        }
        BigDecimal low = ZERO;
        BigDecimal high = annual.max(ONE);
        for (int step = 0; step < 160; step++) {
            BigDecimal middle = low.add(high).divide(BigDecimal.valueOf(2), DECIMAL128);
            BigDecimal compounded = middle.pow(MONTHS_IN_YEAR, DECIMAL128);
            if (compounded.subtract(annual).abs().compareTo(annual.scaleByPowerOfTen(-30)) <= 0) {
                return middle;
            }
            if (compounded.compareTo(annual) > 0) {
                high = middle;
            } else {
                low = middle;
            }
        }
        throw SIPRefusal.of(Reason.RETURN_NOT_FOUND, "annualReturnPercent", "The monthly factor for annualReturnPercent did not settle");
    }

    /** What is put in at the start of each month, raised every {@code interval} months. */
    private record Contributions(int months, BigDecimal raise, int interval) {

        BigDecimal futureValue(BigDecimal initial, BigDecimal factor) {
            return balances(initial, factor).getLast().value();
        }

        /** Unrounded, at each anniversary and at the end. */
        List<Balance> balances(BigDecimal initial, BigDecimal factor) {
            BigDecimal contribution = initial;
            BigDecimal invested = ZERO;
            BigDecimal value = ZERO;
            List<Balance> balances = new ArrayList<>();
            for (int month = 1; month <= months; month++) {
                if (month > 1 && (month - 1) % interval == 0) {
                    contribution = contribution.multiply(raise, DECIMAL128);
                }
                invested = invested.add(contribution, DECIMAL128);
                value = value.add(contribution, DECIMAL128).multiply(factor, DECIMAL128);
                if (month % MONTHS_IN_YEAR == 0 || month == months) {
                    balances.add(new Balance(month, invested, value));
                }
            }
            return balances;
        }
    }

    private record Balance(int month, BigDecimal invested, BigDecimal value) {
    }
}
