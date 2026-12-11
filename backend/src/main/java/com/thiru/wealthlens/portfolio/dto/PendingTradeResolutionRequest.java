package com.thiru.wealthlens.portfolio.dto;

import com.thiru.wealthlens.portfolio.dto.enums.PendingTradeResolution;
import jakarta.validation.constraints.NotNull;

/** The owner's resolution for a pending trade or a group of pending trades (W-540b2, R4). */
public record PendingTradeResolutionRequest(
        @NotNull PendingTradeResolution resolution,
        Double quantity,
        Double price,
        String corporateActionId,
        String note) {
}
