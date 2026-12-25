package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeResolution;
import jakarta.validation.constraints.NotNull;

/** The owner's resolution for a pending trade or a group of pending trades (W-540b2, R4). */
public record PendingTradeResolutionRequest(
        @NotNull PendingTradeResolution resolution,
        Double quantity,
        Double price,
        String corporateActionId,
        String note,
        /** The accepted quantity for a TENDER resolution (W-540f2); null for every other resolution. */
        Double acceptedQuantity) {
}
