package com.thiru.wealthlens.portfolio.charges.dto.context;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * One FIFO lot consumed by a disposal.
 *
 * <p>Charges that depend on how long a holding was held apply per lot, not per transaction. A
 * redemption spanning lots of different ages attracts a different exit load on each, and averaging
 * over the transaction can be wrong by the whole charge rather than by a rounding error.
 *
 * <p>{@code price} is the lot's acquisition price, a fact about the lot. No charge is computed from it: a per-lot
 * charge is priced on what the lot's units fetched at the sale's price (W-303, D-619 C2a).
 *
 * @param unitsAllotted what the lot held before any sale; absent, this disposal takes the whole of it
 * @param unitsSoldBefore what earlier disposals took from the lot; absent, none
 */
public record LotSlice(double quantity, LocalDate acquisitionDate, double price, Double unitsAllotted, Double unitsSoldBefore) {

    private static final int PERCENT = 2;

    public LotSlice {
        unitsAllotted = unitsAllotted == null ? quantity : unitsAllotted;
        unitsSoldBefore = unitsSoldBefore == null ? 0 : unitsSoldBefore;
    }

    /**
     * The units a charge applies to when a share of each allotment goes free: earlier disposals of the lot use the free units first,
     * as the scheme allows them "in respect of each purchase" (W-303b).
     */
    public double unitsCharged(double freeUnitsPercent) {
        BigDecimal free = BigDecimal.valueOf(unitsAllotted).multiply(BigDecimal.valueOf(freeUnitsPercent)).movePointLeft(PERCENT);
        BigDecimal freeLeft = free.subtract(BigDecimal.valueOf(unitsSoldBefore)).max(BigDecimal.ZERO);
        return BigDecimal.valueOf(quantity).subtract(freeLeft).max(BigDecimal.ZERO).doubleValue();
    }

    public long holdingDays(LocalDate disposalDate) {
        return ChronoUnit.DAYS.between(acquisitionDate, disposalDate);
    }

    /** Completed calendar months: units bought on 1 April reach 12 on the next 1 April, as the schemes' own examples count (W-303c). */
    public long holdingMonths(LocalDate disposalDate) {
        return ChronoUnit.MONTHS.between(acquisitionDate, disposalDate);
    }
}
