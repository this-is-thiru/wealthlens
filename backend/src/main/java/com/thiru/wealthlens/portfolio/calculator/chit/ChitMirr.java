package com.thiru.wealthlens.portfolio.calculator.chit;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.MirrAssumptions;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitXirr.Flow;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

/** Annualized return over the net cash-flow span at the subscriber's funding and reinvestment rates. */
public final class ChitMirr {

    private ChitMirr() {
    }

    public enum Status {
        AVAILABLE,
        INSUFFICIENT_DATA,
        INCOMPLETE_SETTLEMENT,
        OUTSIDE_NUMERICAL_RANGE
    }

    /** The scenario assumptions and, when available, its annual rate and cash-flow span. */
    public record Result(Status status, BigDecimal fundingRate, BigDecimal reinvestmentRate,
                         Optional<Double> annualRate,
                         @JsonFormat(pattern = TCollectionUtil.DATE_FORMAT) Optional<LocalDate> startDate,
                         @JsonFormat(pattern = TCollectionUtil.DATE_FORMAT) Optional<LocalDate> endDate) {
    }

    static Result calculate(List<Flow> flows, MirrAssumptions assumptions, boolean conditional) {
        if (conditional) {
            return unavailable(Status.INCOMPLETE_SETTLEMENT, assumptions);
        }
        List<Flow> netted = ChitXirr.netByDate(flows);
        if (netted.size() < 2) {
            return unavailable(Status.INSUFFICIENT_DATA, assumptions);
        }
        double funding = Math.log1p(assumptions.fundingRate().doubleValue());
        double reinvestment = Math.log1p(assumptions.reinvestmentRate().doubleValue());
        if (!Double.isFinite(funding) || !Double.isFinite(reinvestment)) {
            return unavailable(Status.OUTSIDE_NUMERICAL_RANGE, assumptions);
        }

        LocalDate start = netted.getFirst().date();
        LocalDate end = netted.getLast().date();
        double logPaymentValue = Double.NEGATIVE_INFINITY;
        double logReceiptValue = Double.NEGATIVE_INFINITY;
        for (Flow flow : netted) {
            double logAmount = Math.log(flow.amount().amount().abs().doubleValue());
            if (flow.amount().isNegative()) {
                double discounted = logAmount - funding * yearsBetween(start, flow.date());
                logPaymentValue = logSum(logPaymentValue, discounted);
            } else {
                double grown = logAmount + reinvestment * yearsBetween(flow.date(), end);
                logReceiptValue = logSum(logReceiptValue, grown);
            }
        }
        if (logPaymentValue == Double.NEGATIVE_INFINITY || logReceiptValue == Double.NEGATIVE_INFINITY) {
            return unavailable(Status.INSUFFICIENT_DATA, assumptions);
        }
        double rate = Math.expm1((logReceiptValue - logPaymentValue) / yearsBetween(start, end));
        if (!Double.isFinite(rate) || rate <= -1) {
            return unavailable(Status.OUTSIDE_NUMERICAL_RANGE, assumptions);
        }
        return new Result(Status.AVAILABLE, assumptions.fundingRate(), assumptions.reinvestmentRate(),
                Optional.of(rate), Optional.of(start), Optional.of(end));
    }

    private static double yearsBetween(LocalDate start, LocalDate end) {
        return ChronoUnit.DAYS.between(start, end) / 365.0;
    }

    // Adding in log space keeps long spans and large growth factors representable.
    private static double logSum(double left, double right) {
        double larger = Math.max(left, right);
        return larger + Math.log1p(Math.exp(Math.min(left, right) - larger));
    }

    private static Result unavailable(Status status, MirrAssumptions assumptions) {
        return new Result(status, assumptions.fundingRate(), assumptions.reinvestmentRate(),
                Optional.empty(), Optional.empty(), Optional.empty());
    }
}
