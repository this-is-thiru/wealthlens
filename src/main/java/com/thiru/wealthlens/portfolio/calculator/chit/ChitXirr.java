package com.thiru.wealthlens.portfolio.calculator.chit;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.thiru.wealthlens.shared.util.money.RupeeAmount;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * The MVP's effective annual rate: a bounded, residual-checked solve for a dated cash-flow sequence whose
 * same-day-netted flows change sign exactly once, and a structured status for every other shape. It never
 * selects a rate it cannot verify, and it never calls a mixed rate a loan APR.
 *
 * <p>The rate domain is {@code r > -1}; {@code XNPV(r) = sum(amount / (1 + r)^(days / 365))} with actual days
 * from the earliest flow.
 */
public final class ChitXirr {

    private static final double LOW = -0.999999999;
    private static final double HIGH_START = 1.0;
    private static final double RESIDUAL_TOLERANCE = 1e-10;
    private static final int BISECTIONS = 200;

    private ChitXirr() {
    }

    /** A dated external cash flow: positive received, negative paid. */
    public record Flow(LocalDate date, RupeeAmount amount) {
    }

    /** Role of a verified rate from the subscriber's cash-flow perspective. */
    public enum Interpretation {
        INVESTMENT_RETURN,
        FINANCING_COST
    }

    /**
     * The rate and its status.
     *
     * @param status one of {@code UNIQUE_RATE}, {@code MIXED_SIGN_CHANGES}, {@code NO_FINITE_RATE},
     *     {@code INSUFFICIENT_DATA}, {@code INCOMPLETE_SETTLEMENT}, {@code RATE_NOT_VERIFIED}
     * @param annualRate the effective annual rate as a decimal fraction, present only for {@code UNIQUE_RATE}
     * @param reason why no rate was returned, present for every other status
     * @param interpretation whether the verified rate measures an investment return or financing cost
     */
    public record Result(String status, Optional<Double> annualRate, Optional<String> reason,
                         @JsonInclude(JsonInclude.Include.NON_ABSENT) Optional<Interpretation> interpretation) {

        private static Result unique(double rate, Interpretation interpretation) {
            return new Result("UNIQUE_RATE", Optional.of(rate), Optional.empty(), Optional.of(interpretation));
        }

        private static Result mixed() {
            return unavailable("MIXED_SIGN_CHANGES", "the netted cash flows change sign"
                    + " more than once, so the MVP cannot verify a unique rate");
        }

        private static Result noFiniteRate() {
            return unavailable("NO_FINITE_RATE", "every non-zero net cash flow has the same sign, so no finite rate fits");
        }

        private static Result notEnoughData() {
            return unavailable("INSUFFICIENT_DATA", "fewer than two non-zero dated cash flows");
        }

        static Result incompleteSettlement() {
            return unavailable("INCOMPLETE_SETTLEMENT", "the unexplained prize balance may change the cash flows");
        }

        private static Result notVerified(String reason) {
            return unavailable("RATE_NOT_VERIFIED", reason);
        }

        private static Result unavailable(String status, String reason) {
            return new Result(status, Optional.empty(), Optional.of(reason), Optional.empty());
        }
    }

    /** The effective annual rate of the netted flows, or a status saying why none is verified. */
    public static Result solve(List<Flow> flows) {
        List<Flow> dated = netByDate(flows);
        if (dated.size() < 2) {
            return Result.notEnoughData();
        }
        LocalDate first = dated.getFirst().date();
        List<Net> netted = dated.stream()
                .map(flow -> new Net(ChronoUnit.DAYS.between(first, flow.date()), flow.amount().amount().doubleValue()))
                .toList();
        int changes = signChanges(netted);
        if (changes == 0) {
            return Result.noFiniteRate();
        }
        if (changes > 1) {
            return Result.mixed();
        }
        return bracketAndBisect(netted);
    }

    /** One day's net flow and its day offset from the earliest date. */
    private record Net(long day, double amount) {
    }

    static List<Flow> netByDate(List<Flow> flows) {
        Map<LocalDate, RupeeAmount> byDate = new TreeMap<>();
        flows.forEach(flow -> byDate.merge(flow.date(), flow.amount(), RupeeAmount::plus));
        List<Flow> netted = new ArrayList<>();
        byDate.forEach((date, amount) -> {
            if (!amount.isZero()) {
                netted.add(new Flow(date, amount));
            }
        });
        return netted;
    }

    private static int signChanges(List<Net> netted) {
        int changes = 0;
        for (int i = 1; i < netted.size(); i++) {
            if ((netted.get(i).amount > 0) != (netted.get(i - 1).amount > 0)) {
                changes++;
            }
        }
        return changes;
    }

    private static Result bracketAndBisect(List<Net> netted) {
        double low = LOW;
        double high = HIGH_START;
        double atLow = evaluate(netted, low).sum();
        double atHigh = evaluate(netted, high).sum();
        for (int i = 0; i < 60 && Math.signum(atLow) == Math.signum(atHigh) && atHigh != 0; i++) {
            high = high * 2 + 1;
            atHigh = evaluate(netted, high).sum();
        }
        if (atLow == 0) {
            return verified(netted, low);
        }
        if (atHigh == 0) {
            return verified(netted, high);
        }
        if ((atLow > 0) == (atHigh > 0)) {
            return Result.notVerified("no sign change of XNPV was found in the searched range");
        }
        for (int i = 0; i < BISECTIONS; i++) {
            double mid = (low + high) / 2;
            double atMid = evaluate(netted, mid).sum();
            if (atMid == 0) {
                return verified(netted, mid);
            }
            if ((atMid > 0) == (atLow > 0)) {
                low = mid;
                atLow = atMid;
            } else {
                high = mid;
            }
        }
        return verified(netted, (low + high) / 2);
    }

    private static Result verified(List<Net> netted, double rate) {
        Evaluation value = evaluate(netted, rate);
        double residual = Math.abs(value.sum()) / value.absolute();
        if (!Double.isFinite(residual) || residual > RESIDUAL_TOLERANCE) {
            return Result.notVerified("the solve did not reach a small enough residual (" + residual + ")");
        }
        Interpretation interpretation = netted.getFirst().amount() < 0
                ? Interpretation.INVESTMENT_RETURN : Interpretation.FINANCING_COST;
        return Result.unique(rate, interpretation);
    }

    private record Evaluation(double sum, double absolute) {
    }

    private static Evaluation evaluate(List<Net> netted, double rate) {
        double logFactor = Math.log1p(rate);
        // Scaling by the largest discount factor keeps every exponential at most one without moving a root.
        long anchor = rate < 0 ? netted.getLast().day() : netted.getFirst().day();
        double sum = 0;
        double absolute = 0;
        for (Net flow : netted) {
            double value = flow.amount * Math.exp(-logFactor * ((flow.day - anchor) / 365.0));
            sum += value;
            absolute += Math.abs(value);
        }
        return new Evaluation(sum, absolute);
    }
}
