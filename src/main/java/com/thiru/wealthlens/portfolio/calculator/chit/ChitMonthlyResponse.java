package com.thiru.wealthlens.portfolio.calculator.chit;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import com.thiru.wealthlens.shared.util.money.RupeeAmount;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * The dated monthly chit projection (MVP): the schedule, the totals, the prize reconciliation, the present
 * value at the supplied benchmark and the rate with its status.
 *
 * @param payoutDate the date the primary payout lands
 * @param schedule one row per instalment, its cash outflow and any same-date payout
 * @param receipts all external prize receipts in date order, including those on instalment dates
 * @param totals cash paid, cash received, the nominal net and what is still payable after the payout
 * @param prizeGap the gross prize basis against its documented explanation and what is left unexplained
 * @param valuationDate the date used to value the cash flows if a benchmark is supplied
 * @param xnpv the present value at the benchmark when available
 * @param xnpvStatus whether the present value was calculated and, if absent, why
 * @param xirr the effective annual rate and its status
 * @param warnings what the person should know; a non-empty list makes the projection conditional
 * @param conditional true when an entered component is unexplained
 * @param mirr the scenario rate at the supplied funding and reinvestment rates
 */
public record ChitMonthlyResponse(
        @JsonFormat(pattern = TCollectionUtil.DATE_FORMAT) LocalDate payoutDate,
        List<Row> schedule,
        List<Receipt> receipts,
        Totals totals,
        PrizeGap prizeGap,
        @JsonFormat(pattern = TCollectionUtil.DATE_FORMAT) LocalDate valuationDate,
        Optional<RupeeAmount> xnpv,
        XnpvStatus xnpvStatus,
        ChitXirr.Result xirr,
        List<String> warnings,
        boolean conditional,
        @JsonInclude(JsonInclude.Include.NON_ABSENT) Optional<ChitMirr.Result> mirr) {

    public ChitMonthlyResponse {
        schedule = List.copyOf(schedule);
        receipts = List.copyOf(receipts);
        warnings = List.copyOf(warnings);
    }

    public enum XnpvStatus {
        AVAILABLE,
        NOT_REQUESTED,
        OUTSIDE_NUMERICAL_RANGE
    }

    public record Receipt(@JsonFormat(pattern = TCollectionUtil.DATE_FORMAT) LocalDate date, RupeeAmount amount) {
    }

    /**
     * @param plannedAmount the subscription before any credit or offset
     * @param cashOutflow the external cash paid after the credit and offset
     * @param payout a prize receipt also listed in receipts, zero for a day without a receipt
     */
    public record Row(int instalmentNumber, @JsonFormat(pattern = TCollectionUtil.DATE_FORMAT) LocalDate dueDate,
                      RupeeAmount plannedAmount, RupeeAmount credit, RupeeAmount offset, RupeeAmount cashOutflow,
                      RupeeAmount payout) {
    }

    /**
     * @param remainingAfterPayout scheduled cash strictly after the payout date
     */
    public record Totals(RupeeAmount totalCashPaid, RupeeAmount totalCashReceived, RupeeAmount nominalNet,
                         RupeeAmount remainingAfterPayout) {
    }

    /**
     * @param unexplained the prize basis less the payout and its documented components; a warning when non-zero
     */
    public record PrizeGap(RupeeAmount grossBasis, RupeeAmount primaryReceipt, RupeeAmount auctionDiscount,
                           RupeeAmount deferred, RupeeAmount offset, RupeeAmount unexplained) {
    }
}
