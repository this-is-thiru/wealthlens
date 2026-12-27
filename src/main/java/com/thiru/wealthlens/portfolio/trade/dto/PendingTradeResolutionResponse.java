package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeResolution;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import java.util.List;

/**
 * Result of resolving a pending trade or group (W-540b2, R5).
 *
 * @param released the other trades this answer let through, as they are now (W-733)
 * @param stillWaiting those that waited behind it and still do, each with its reason now
 * @param failures those of them that were tried and refused, each with its reason as a code (W-836)
 */
public record PendingTradeResolutionResponse(
        String id,
        String groupId,
        PendingTradeStatus status,
        PendingTradeResolution resolution,
        boolean alreadyResolved,
        int releasedCount,
        String message,
        List<PendingTradeResponse> released,
        List<PendingTradeResponse> stillWaiting,
        List<PendingTradeFailure> failures) {
}
