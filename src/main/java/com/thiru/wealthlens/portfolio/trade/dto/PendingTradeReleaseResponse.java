package com.thiru.wealthlens.portfolio.trade.dto;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Result of releasing all releasable pending trades for the user (W-540b2). */
public record PendingTradeReleaseResponse(
        List<String> recorded,
        List<String> stillPending,
        Map<String, String> failed,
        String message,
        List<PendingTradeResponse> released,
        List<PendingTradeResponse> stillWaiting) {
    public PendingTradeReleaseResponse {
        recorded = List.copyOf(recorded);
        stillPending = List.copyOf(stillPending);
        failed = Collections.unmodifiableMap(new LinkedHashMap<>(failed));
        released = List.copyOf(released);
        stillWaiting = List.copyOf(stillWaiting);
    }
}
