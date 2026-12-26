package com.thiru.wealthlens.portfolio.calculator.service;

import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.ZERO;
import static java.math.MathContext.DECIMAL128;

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

    public SIPResponse calculate(SIPRequest request) {
        BigDecimal raise = request.stepUpPercent() == null ? ZERO : request.stepUpPercent();
        if (raise.signum() > 0 && request.stepUpFrequency() == null) {
            throw new IllegalArgumentException("Field 'stepUpFrequency' is required for a raise");
        }
        int interval = request.stepUpFrequency() == null ? 12 : request.stepUpFrequency().getValue();
        Projection projection = new Projection(request.months(), monthlyFactor(request.annualReturnPercent()),
                ONE.add(raise.movePointLeft(2)), interval);
        BigDecimal initial = switch (request.calculationType()) {
            case FUTURE_VALUE -> {
                if (request.initialAmount() == null) {
                    throw new IllegalArgumentException("Field 'initialAmount' is required");
                }
                yield request.initialAmount();
            }
            case MONTHLY_AMOUNT -> {
                if (request.targetAmount() == null) {
                    throw new IllegalArgumentException("Field 'targetAmount' is required");
                }
                yield RupeeAmount.roundedUpToRupee(
                        request.targetAmount().divide(projection.project(ONE, new ArrayList<>()), DECIMAL128)).amount();
            }
        };
        List<Year> years = new ArrayList<>();
        projection.project(initial, years);
        Year end = years.getLast();
        return new SIPResponse(initial, end.invested(), end.growth(), end.futureValue(), years);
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
            BigDecimal compounded = middle.pow(12, DECIMAL128);
            if (compounded.subtract(annual).abs().compareTo(annual.scaleByPowerOfTen(-30)) <= 0) {
                return middle;
            }
            if (compounded.compareTo(annual) > 0) {
                high = middle;
            } else {
                low = middle;
            }
        }
        throw new IllegalArgumentException("The monthly factor for annualReturnPercent did not settle");
    }

    private record Projection(int months, BigDecimal factor, BigDecimal raise, int interval) {
        BigDecimal project(BigDecimal contribution, List<Year> years) {
            BigDecimal invested = ZERO;
            BigDecimal balance = ZERO;
            for (int month = 1; month <= months; month++) {
                if (month > 1 && (month - 1) % interval == 0) {
                    contribution = contribution.multiply(raise, DECIMAL128);
                }
                invested = invested.add(contribution, DECIMAL128);
                balance = balance.add(contribution, DECIMAL128).multiply(factor, DECIMAL128);
                if (month % 12 == 0 || month == months) {
                    years.add(new Year(month, paise(invested), paise(balance.subtract(invested)), paise(balance)));
                }
            }
            return balance;
        }
    }
}
