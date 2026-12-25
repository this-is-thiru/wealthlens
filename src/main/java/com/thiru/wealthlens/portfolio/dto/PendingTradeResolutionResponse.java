package com.thiru.wealthlens.portfolio.dto;

import com.thiru.wealthlens.portfolio.dto.enums.PendingTradeResolution;
import com.thiru.wealthlens.portfolio.dto.enums.PendingTradeStatus;

/** Result of resolving a pending trade or group (W-540b2, R5). */
public record PendingTradeResolutionResponse(
        String id,
        String groupId,
        PendingTradeStatus status,
        PendingTradeResolution resolution,
        boolean alreadyResolved,
        int releasedCount,
        String message) {
}
