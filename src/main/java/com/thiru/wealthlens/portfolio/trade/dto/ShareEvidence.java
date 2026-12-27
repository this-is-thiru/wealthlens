package com.thiru.wealthlens.portfolio.trade.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.LocalDate;

/** A seller's documented IPO offer or the history and cost choice of the original acquisition, per share. */
public record ShareEvidence(@Valid Offer offer, @Valid AcquisitionHistory acquisition) {

    public ShareEvidence {
        if ((offer == null) == (acquisition == null)) {
            throw new IllegalArgumentException("Supply either the seller's offer or the acquisition history");
        }
    }

    /** The value is the prescribed transfer-date value evidenced by the seller, in rupees per share. */
    public record Offer(@NotNull LocalDate transferredOn, @NotNull LocalDate listedOn, @NotBlank String listingExchange,
                        @NotNull LocalDate valuedOn, @NotNull @Positive BigDecimal valuePerUnitRupees) {
        public Offer {
            if (transferredOn != null && (!transferredOn.equals(valuedOn) || listedOn == null || !listedOn.isAfter(transferredOn))) {
                throw new IllegalArgumentException("An IPO offer needs a transfer-day valuation and a later listing");
            }
        }
    }

    public enum Choice {
        ACTUAL_COST, FAIR_MARKET_VALUE
    }

    /** Receipt is separate from the previous owner's acquisition. Values are on the units outstanding on the stated date. */
    public record AcquisitionHistory(@NotNull LocalDate acquiredOn, LocalDate receivedOn, Boolean taxedOnReceipt,
                                     @NotNull Choice choice,
                                     LocalDate valuedOn, @Positive BigDecimal valuePerUnitRupees) {
        public AcquisitionHistory {
            if (choice == Choice.FAIR_MARKET_VALUE ? valuedOn == null || valuePerUnitRupees == null
                    : valuedOn != null || valuePerUnitRupees != null) {
                throw new IllegalArgumentException("Supply a dated value only for the fair market value choice");
            }
            if ((receivedOn == null) != (taxedOnReceipt == null)) {
                throw new IllegalArgumentException("For a previous owner, state the recipient date and whether the receipt was taxed");
            }
            if (Boolean.TRUE.equals(taxedOnReceipt)) {
                throw new IllegalArgumentException("A taxed receipt requires a separate cost determination");
            }
            if (receivedOn != null && acquiredOn != null && receivedOn.isBefore(acquiredOn)) {
                throw new IllegalArgumentException("Receipt cannot precede the previous owner's acquisition");
            }
        }
    }
}
