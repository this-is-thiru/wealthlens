package com.thiru.wealthlens.portfolio.trade.dto;

import java.util.List;
import java.util.Map;

/** Result of releasing all releasable pending trades for the user (W-540b2). */
public record PendingTradeReleaseResponse(
        List<String> recorded,
        List<String> stillPending,
        Map<String, String> failed,
        String message) {
}
