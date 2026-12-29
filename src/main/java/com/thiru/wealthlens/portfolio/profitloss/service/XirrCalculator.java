package com.thiru.wealthlens.portfolio.profitloss.service;

import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.CashFlow;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.OptionalDouble;

public final class XirrCalculator {

    private static final double EPSILON = 1e-7;
    private static final int MAX_ITERATIONS = 100;
    private static final double INITIAL_GUESS = 0.1;

    private XirrCalculator() {}

    /**
     * The yearly rate at which the cash flows cancel out, or none where the search meets no such rate: every flow on one day, or a loss too
     * steep to say by the year (W-871). Neither the end of the range searched nor a rate below -100%, which the sums can also meet, is
     * answered as if it were the rate.
     */
    public static OptionalDouble calculate(List<CashFlow> cashFlows) {
        if (cashFlows.size() < 2) {
            throw new IllegalArgumentException("At least 2 cash flows are required for XIRR calculation");
        }

        if (!flowsBothWays(cashFlows)) {
            throw new IllegalArgumentException("XIRR requires at least one positive and one negative cash flow");
        }

        LocalDate baseDate = cashFlows.get(0).getDate();
        if (cashFlows.stream().allMatch(cf -> cf.getDate().equals(baseDate))) {
            return OptionalDouble.empty();
        }
        double r = INITIAL_GUESS;

        for (int i = 0; i < MAX_ITERATIONS; i++) {
            double npv = npv(cashFlows, baseDate, r);
            if (Math.abs(npv) < EPSILON && r > -1) {
                return OptionalDouble.of(r);
            }
            double derivative = npvDerivative(cashFlows, baseDate, r);
            if (Math.abs(derivative) < EPSILON) {
                return fallbackToBisection(cashFlows, baseDate);
            }
            r = r - npv / derivative;
        }

        return fallbackToBisection(cashFlows, baseDate);
    }

    /** Whether money both went in and came out, without which no rate exists. */
    static boolean flowsBothWays(List<CashFlow> cashFlows) {
        return cashFlows.stream().anyMatch(cf -> cf.getAmount() > 0) && cashFlows.stream().anyMatch(cf -> cf.getAmount() < 0);
    }

    private static double npv(List<CashFlow> cashFlows, LocalDate baseDate, double r) {
        return cashFlows.stream()
            .mapToDouble(cf -> cf.getAmount() / Math.pow(1 + r, daysBetween(baseDate, cf.getDate()) / 365.0))
            .sum();
    }

    private static double npvDerivative(List<CashFlow> cashFlows, LocalDate baseDate, double r) {
        return cashFlows.stream()
            .mapToDouble(cf -> {
                double days = daysBetween(baseDate, cf.getDate()) / 365.0;
                return -days * cf.getAmount() / Math.pow(1 + r, days + 1);
            })
            .sum();
    }

    private static OptionalDouble fallbackToBisection(List<CashFlow> cashFlows, LocalDate baseDate) {
        double low = -0.9999;
        double high = 10.0;
        double mid = 0.0;
        if (npv(cashFlows, baseDate, low) * npv(cashFlows, baseDate, high) > 0) {
            return OptionalDouble.empty();
        }

        for (int i = 0; i < 100; i++) {
            mid = (low + high) / 2.0;
            double npvMid = npv(cashFlows, baseDate, mid);

            if (Math.abs(npvMid) < EPSILON) {
                return OptionalDouble.of(mid);
            }

            double npvLow = npv(cashFlows, baseDate, low);
            if (npvMid * npvLow < 0) {
                high = mid;
            } else {
                low = mid;
            }
        }

        return OptionalDouble.of(mid);
    }

    private static double daysBetween(LocalDate from, LocalDate to) {
        return ChronoUnit.DAYS.between(from, to);
    }
}
