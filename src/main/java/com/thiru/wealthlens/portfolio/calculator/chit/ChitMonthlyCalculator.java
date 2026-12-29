package com.thiru.wealthlens.portfolio.calculator.chit;

import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.Credit;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.Deferred;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.Difference;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.MonthlyOverride;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.Offset;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyRequest.Payout;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyResponse.Receipt;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitMonthlyResponse.XnpvStatus;
import com.thiru.wealthlens.portfolio.calculator.chit.ChitRefusal.Reason;
import com.thiru.wealthlens.shared.util.money.RupeeAmount;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * The monthly chit projection (MVP): one full ticket, monthly INR instalments, a single payout, and an
 * optional explanation of the difference between the payout and the gross prize basis.
 *
 * <p>Cash amounts are exact to paise ({@link RupeeAmount}); discount factors are evaluated numerically.
 * The projection is built from the supplied assumptions and nothing is stored.
 */
@Service
public class ChitMonthlyCalculator {

    /** A monthly chit of at most one hundred years; a longer one is a mistyped entry. */
    private static final int MAX_INSTALMENTS = 1200;

    public ChitMonthlyResponse calculate(ChitMonthlyRequest request) {
        int instalments = instalmentCount(request);
        RupeeAmount gross = RupeeAmount.of(request.grossAmount());
        RupeeAmount defaultAmount = RupeeAmount.of(request.defaultMonthlyAmount());
        List<LocalDate> dates = monthlyDates(request.firstInstalmentDate(), instalments);
        List<RupeeAmount> planned = plannedAmounts(request, defaultAmount, instalments);

        Payout payout = request.payout();
        RupeeAmount payoutAmount = RupeeAmount.of(payout.amount());
        LocalDate payoutDate = payoutDate(payout, dates, instalments);

        Difference difference = request.difference();
        RupeeAmount auctionDiscount = amount(difference == null ? null : difference.auctionDiscount());
        Deferred deferred = difference == null ? null : difference.deferred();
        RupeeAmount deferredAmount = deferred == null ? RupeeAmount.ZERO : RupeeAmount.of(deferred.amount());
        List<Offset> offsets = difference == null || difference.offsets() == null ? List.of() : difference.offsets();
        Credit credit = difference == null ? null : difference.subscriberCredit();

        if (auctionDiscount.isNegative()) {
            throw new IllegalArgumentException("The auction discount must be non-negative");
        }
        if (deferred != null && !deferred.date().isAfter(payoutDate)) {
            throw ChitRefusal.of(Reason.DEFERRED_NOT_AFTER_PAYOUT, "difference.deferred.date",
                    "A deferred receipt must be dated after the primary payout");
        }
        requireWithinPrize(gross, payoutAmount, auctionDiscount, deferredAmount, offsets);

        List<RupeeAmount> credits = zeroes(instalments);
        List<RupeeAmount> offsetsByMonth = zeroes(instalments);
        applyCredit(credits, credit, planned, instalments);
        applyOffsets(offsetsByMonth, offsets, planned, credits, dates, payoutDate);
        List<RupeeAmount> cash = cashOutflows(planned, credits, offsetsByMonth);

        List<Receipt> receipts = receipts(payoutDate, payoutAmount, deferred, deferredAmount);
        List<ChitXirr.Flow> flows = flows(dates, cash, receipts);
        ChitMonthlyResponse.Totals totals = totals(cash, receipts, dates);
        ChitMonthlyResponse.PrizeGap prizeGap = prizeGap(gross, payoutAmount, auctionDiscount, deferredAmount,
                offsetsByMonth);
        boolean conditional = !prizeGap.unexplained().isZero();
        LocalDate valuationDate = request.valuationDate() != null ? request.valuationDate() : request.firstInstalmentDate();
        PresentValue presentValue = xnpv(flows, request.benchmark(), valuationDate, totals.nominalNet());
        return new ChitMonthlyResponse(payoutDate,
                rows(dates, planned, credits, offsetsByMonth, cash, receipts),
                receipts,
                totals,
                prizeGap,
                valuationDate,
                presentValue.amount(),
                presentValue.status(),
                conditional ? ChitXirr.Result.incompleteSettlement() : ChitXirr.solve(flows),
                warnings(prizeGap),
                conditional,
                Optional.ofNullable(request.mirrAssumptions())
                        .map(assumptions -> ChitMirr.calculate(flows, assumptions, conditional)));
    }

    /** The length as an instalment count; a count and a duration, if both given, must agree. */
    private static int instalmentCount(ChitMonthlyRequest request) {
        Integer count = request.instalmentCount();
        boolean hasDuration = request.durationYears() != null || request.durationMonths() != null;
        long fromDuration = (request.durationYears() == null ? 0L : request.durationYears().longValue()) * 12L
                + (request.durationMonths() == null ? 0L : request.durationMonths().longValue());
        if (count == null && !hasDuration) {
            throw ChitRefusal.of(Reason.LENGTH_MISSING, "instalmentCount",
                    "Give the chit's length as an instalment count, or as years and months");
        }
        if (count != null && hasDuration && count.longValue() != fromDuration) {
            throw ChitRefusal.of(Reason.LENGTHS_DIFFER, "instalmentCount", "The instalment count " + count + " does not agree with the duration "
                    + fromDuration + " months");
        }
        long length = count == null ? fromDuration : count.longValue();
        if (length < 1) {
            throw ChitRefusal.of(Reason.LENGTH_OUT_OF_RANGE, "instalmentCount",
                    "A chit needs at least one instalment, but the length is " + length);
        }
        if (length > MAX_INSTALMENTS) {
            throw ChitRefusal.of(Reason.LENGTH_OUT_OF_RANGE, "instalmentCount", "A chit has at most " + MAX_INSTALMENTS + " instalments, but the"
                    + " length is " + length);
        }
        return (int) length;
    }

    /** One date per month from the anchor; a day the month lacks is its last, and the anchor day returns after. */
    private static List<LocalDate> monthlyDates(LocalDate first, int count) {
        List<LocalDate> dates = new ArrayList<>(count);
        int anchorDay = first.getDayOfMonth();
        for (int month = 0; month < count; month++) {
            YearMonth target = YearMonth.from(first).plusMonths(month);
            dates.add(target.atDay(Math.min(anchorDay, target.lengthOfMonth())));
        }
        return dates;
    }

    /** Each instalment's planned amount: the override where one is given, else the default. */
    private static List<RupeeAmount> plannedAmounts(ChitMonthlyRequest request, RupeeAmount defaultAmount, int count) {
        List<RupeeAmount> planned = new ArrayList<>(Collections.nCopies(count, defaultAmount));
        if (request.overrides() == null) {
            return planned;
        }
        Set<Integer> seen = new HashSet<>();
        for (MonthlyOverride override : request.overrides()) {
            requireInstalment(override.instalmentNumber(), count, "overrides.instalmentNumber", "An override");
            if (!seen.add(override.instalmentNumber())) {
                throw ChitRefusal.ofInstalment(Reason.INSTALMENT_LISTED_TWICE, "overrides.instalmentNumber", override.instalmentNumber(),
                        "Instalment " + override.instalmentNumber()
                        + " has two overrides; keep one per instalment");
            }
            planned.set(override.instalmentNumber() - 1, RupeeAmount.of(override.amount()));
        }
        return planned;
    }

    private static LocalDate payoutDate(Payout payout, List<LocalDate> dates, int count) {
        boolean hasMonth = payout.monthNumber() != null;
        boolean hasDate = payout.date() != null;
        if (hasMonth == hasDate) {
            throw ChitRefusal.of(Reason.PAYOUT_DAY_NEEDED, "payout",
                    "The payout needs exactly one of a month number or an explicit date");
        }
        if (hasMonth) {
            requireInstalment(payout.monthNumber(), count, "payout.monthNumber", "The payout month");
            return dates.get(payout.monthNumber() - 1);
        }
        return payout.date();
    }

    /** The payout and its documented components may not exceed the prize basis. */
    private static void requireWithinPrize(RupeeAmount gross, RupeeAmount payout, RupeeAmount discount,
            RupeeAmount deferred, List<Offset> offsets) {
        RupeeAmount explained = payout.plus(discount).plus(deferred)
                .plus(offsets.stream().map(offset -> RupeeAmount.of(offset.amount())).reduce(RupeeAmount.ZERO,
                        RupeeAmount::plus));
        if (explained.isGreaterThan(gross)) {
            throw ChitRefusal.moreThanThePrize(gross, "The payout and its components (" + explained
                    + ") exceed the prize basis " + gross);
        }
    }

    private static void applyCredit(List<RupeeAmount> credits, Credit credit, List<RupeeAmount> planned, int count) {
        if (credit == null) {
            return;
        }
        requireInstalment(credit.month(), count, "difference.subscriberCredit.month", "The credit month");
        RupeeAmount amount = RupeeAmount.of(credit.amount());
        if (amount.isGreaterThan(planned.get(credit.month() - 1))) {
            throw ChitRefusal.moreThanTheInstalment("difference.subscriberCredit.amount", credit.month(),
                    planned.get(credit.month() - 1), "The credit " + amount + " on instalment " + credit.month()
                    + " exceeds its planned amount " + planned.get(credit.month() - 1));
        }
        credits.set(credit.month() - 1, amount);
    }

    private static void applyOffsets(List<RupeeAmount> offsetsByMonth, List<Offset> offsets, List<RupeeAmount> planned,
            List<RupeeAmount> credits, List<LocalDate> dates, LocalDate payoutDate) {
        Set<Integer> seen = new HashSet<>();
        for (Offset offset : offsets) {
            requireInstalment(offset.month(), dates.size(), "difference.offsets.month", "An offset month");
            if (dates.get(offset.month() - 1).isBefore(payoutDate)) {
                throw ChitRefusal.ofInstalment(Reason.OFFSET_BEFORE_PAYOUT, "difference.offsets.month", offset.month(),
                        "A prize offset cannot cover an instalment due before the primary payout");
            }
            if (!seen.add(offset.month())) {
                throw ChitRefusal.ofInstalment(Reason.INSTALMENT_LISTED_TWICE, "difference.offsets.month", offset.month(),
                        "Instalment " + offset.month()
                        + " has two offsets; keep one per instalment");
            }
            RupeeAmount amount = RupeeAmount.of(offset.amount());
            RupeeAmount stillDue = planned.get(offset.month() - 1).minus(credits.get(offset.month() - 1));
            if (amount.isGreaterThan(stillDue)) {
                throw ChitRefusal.moreThanTheInstalment("difference.offsets.amount", offset.month(), stillDue,
                        "The offset " + amount + " on instalment " + offset.month()
                        + " exceeds what is still due there (" + stillDue + ")");
            }
            offsetsByMonth.set(offset.month() - 1, amount);
        }
    }

    private static List<RupeeAmount> cashOutflows(List<RupeeAmount> planned, List<RupeeAmount> credits,
            List<RupeeAmount> offsets) {
        List<RupeeAmount> cash = new ArrayList<>(planned.size());
        for (int i = 0; i < planned.size(); i++) {
            cash.add(planned.get(i).minus(credits.get(i)).minus(offsets.get(i)));
        }
        return cash;
    }

    private static List<ChitMonthlyResponse.Row> rows(List<LocalDate> dates, List<RupeeAmount> planned,
            List<RupeeAmount> credits, List<RupeeAmount> offsets, List<RupeeAmount> cash, List<Receipt> receipts) {
        List<ChitMonthlyResponse.Row> rows = new ArrayList<>(dates.size());
        for (int i = 0; i < dates.size(); i++) {
            LocalDate date = dates.get(i);
            RupeeAmount payout = receipts.stream().filter(receipt -> receipt.date().equals(date))
                    .map(Receipt::amount).findFirst().orElse(RupeeAmount.ZERO);
            rows.add(new ChitMonthlyResponse.Row(i + 1, date, planned.get(i), credits.get(i), offsets.get(i),
                    cash.get(i), payout));
        }
        return rows;
    }

    private static ChitMonthlyResponse.Totals totals(List<RupeeAmount> cash, List<Receipt> receipts,
            List<LocalDate> dates) {
        RupeeAmount paid = cash.stream().reduce(RupeeAmount.ZERO, RupeeAmount::plus);
        RupeeAmount received = receipts.stream().map(Receipt::amount).reduce(RupeeAmount.ZERO, RupeeAmount::plus);
        LocalDate payoutDate = receipts.getFirst().date();
        RupeeAmount remaining = RupeeAmount.ZERO;
        for (int i = 0; i < dates.size(); i++) {
            if (dates.get(i).isAfter(payoutDate)) {
                remaining = remaining.plus(cash.get(i));
            }
        }
        return new ChitMonthlyResponse.Totals(paid, received, received.minus(paid), remaining);
    }

    private static ChitMonthlyResponse.PrizeGap prizeGap(RupeeAmount gross, RupeeAmount payout, RupeeAmount discount,
            RupeeAmount deferred, List<RupeeAmount> offsetsByMonth) {
        RupeeAmount offsetTotal = offsetsByMonth.stream().reduce(RupeeAmount.ZERO, RupeeAmount::plus);
        RupeeAmount explained = payout.plus(discount).plus(deferred).plus(offsetTotal);
        return new ChitMonthlyResponse.PrizeGap(gross, payout, discount, deferred, offsetTotal, gross.minus(explained));
    }

    private static List<Receipt> receipts(LocalDate payoutDate, RupeeAmount payoutAmount, Deferred deferred,
            RupeeAmount deferredAmount) {
        Receipt primary = new Receipt(payoutDate, payoutAmount);
        return deferred == null ? List.of(primary) : List.of(primary, new Receipt(deferred.date(), deferredAmount));
    }

    private static List<ChitXirr.Flow> flows(List<LocalDate> dates, List<RupeeAmount> cash, List<Receipt> receipts) {
        List<ChitXirr.Flow> flows = new ArrayList<>();
        for (int i = 0; i < dates.size(); i++) {
            if (cash.get(i).isPositive()) {
                flows.add(new ChitXirr.Flow(dates.get(i), cash.get(i).negate()));
            }
        }
        receipts.forEach(receipt -> flows.add(new ChitXirr.Flow(receipt.date(), receipt.amount())));
        return flows;
    }

    private record PresentValue(Optional<RupeeAmount> amount, XnpvStatus status) {

        private static PresentValue outsideRange() {
            return new PresentValue(Optional.empty(), XnpvStatus.OUTSIDE_NUMERICAL_RANGE);
        }
    }

    private static PresentValue xnpv(List<ChitXirr.Flow> flows, BigDecimal benchmark, LocalDate valuationDate,
            RupeeAmount nominalNet) {
        if (benchmark == null) {
            return new PresentValue(Optional.empty(), XnpvStatus.NOT_REQUESTED);
        }
        if (benchmark.compareTo(BigDecimal.ONE.negate()) <= 0) {
            throw ChitRefusal.of(Reason.BENCHMARK_TOO_LOW, "benchmark", "The benchmark must be above -100%, but was " + benchmark);
        }
        if (benchmark.signum() == 0) {
            return new PresentValue(Optional.of(nominalNet), XnpvStatus.AVAILABLE);
        }
        double logFactor = Math.log1p(benchmark.doubleValue());
        if (!Double.isFinite(logFactor)) {
            return PresentValue.outsideRange();
        }
        BigDecimal total = BigDecimal.ZERO;
        for (ChitXirr.Flow flow : flows) {
            long days = ChronoUnit.DAYS.between(valuationDate, flow.date());
            double discount = Math.exp(-logFactor * (days / 365.0));
            if (!Double.isFinite(discount)) {
                return PresentValue.outsideRange();
            }
            total = total.add(flow.amount().amount().multiply(BigDecimal.valueOf(discount)));
        }
        try {
            return new PresentValue(Optional.of(RupeeAmount.rounded(total)), XnpvStatus.AVAILABLE);
        } catch (IllegalArgumentException tooLarge) {
            return PresentValue.outsideRange();
        }
    }

    private static List<String> warnings(ChitMonthlyResponse.PrizeGap gap) {
        List<String> warnings = new ArrayList<>();
        if (!gap.unexplained().isZero()) {
            warnings.add("The entered components leave " + gap.unexplained() + " of the prize basis unexplained; the"
                    + " projection is conditional on the entered cash flows");
        }
        return warnings;
    }

    private static RupeeAmount amount(BigDecimal value) {
        return value == null ? RupeeAmount.ZERO : RupeeAmount.of(value);
    }

    private static List<RupeeAmount> zeroes(int count) {
        return new ArrayList<>(Collections.nCopies(count, RupeeAmount.ZERO));
    }

    private static void requireInstalment(int number, int count, String field, String what) {
        if (number < 1 || number > count) {
            throw ChitRefusal.ofInstalment(Reason.INSTALMENT_OUTSIDE_CHIT, field, number,
                    what + " names instalment " + number + ", which is outside 1.." + count);
        }
    }
}
