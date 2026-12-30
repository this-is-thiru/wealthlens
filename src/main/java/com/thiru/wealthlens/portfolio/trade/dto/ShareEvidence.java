package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.ShareEvidenceRefusal.Reason;
import com.thiru.wealthlens.shared.dto.AmountLimit;
import com.thiru.wealthlens.shared.dto.EntryDate;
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
            throw ShareEvidenceRefusal.of(Reason.OFFER_OR_HISTORY, "Supply either the seller's offer or the acquisition history");
        }
    }

    /** The value is the prescribed transfer-date value evidenced by the seller, in rupees per share. */
    public record Offer(@NotNull @EntryDate LocalDate transferredOn, @NotNull @EntryDate LocalDate listedOn, @NotBlank String listingExchange,
                        @NotNull @EntryDate LocalDate valuedOn, @NotNull @Positive @AmountLimit BigDecimal valuePerUnitRupees) {
        public Offer {
            if (transferredOn != null && (!transferredOn.equals(valuedOn) || listedOn == null || !listedOn.isAfter(transferredOn))) {
                throw ShareEvidenceRefusal.of(Reason.OFFER_DAYS_DO_NOT_FIT, "An IPO offer needs a transfer-day valuation and a later listing");
            }
        }
    }

    public enum Choice {
        ACTUAL_COST, FAIR_MARKET_VALUE
    }

    /** Receipt is separate from the previous owner's acquisition. Values are on the units outstanding on the stated date. */
    public record AcquisitionHistory(@NotNull @EntryDate LocalDate acquiredOn, @EntryDate LocalDate receivedOn, Boolean taxedOnReceipt,
                                     @NotNull Choice choice,
                                     @EntryDate LocalDate valuedOn, @Positive @AmountLimit BigDecimal valuePerUnitRupees) {
        public AcquisitionHistory {
            if (choice == Choice.FAIR_MARKET_VALUE ? valuedOn == null || valuePerUnitRupees == null
                    : valuedOn != null || valuePerUnitRupees != null) {
                throw ShareEvidenceRefusal.of(Reason.VALUE_DOES_NOT_FIT_CHOICE, "Supply a dated value only for the fair market value choice");
            }
            if ((receivedOn == null) != (taxedOnReceipt == null)) {
                throw ShareEvidenceRefusal.of(Reason.RECEIPT_FACTS_MISSING,
                        "For a previous owner, state the recipient date and whether the receipt was taxed");
            }
            if (Boolean.TRUE.equals(taxedOnReceipt)) {
                throw ShareEvidenceRefusal.of(Reason.TAXED_ON_RECEIPT, "A taxed receipt requires a separate cost determination");
            }
            if (receivedOn != null && acquiredOn != null && receivedOn.isBefore(acquiredOn)) {
                throw ShareEvidenceRefusal.of(Reason.RECEIVED_BEFORE_ACQUIRED, "Receipt cannot precede the previous owner's acquisition");
            }
        }
    }
}
