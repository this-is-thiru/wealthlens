package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeResolution;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;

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
