package com.thiru.wealthlens.portfolio.trade.dto;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Result of releasing all releasable pending trades for the user (W-540b2).
 *
 * @param failures the trades of {@code failed}, each with its reason as a code too (W-836)
 */
public record PendingTradeReleaseResponse(
        List<String> recorded,
        List<String> stillPending,
        Map<String, String> failed,
        String message,
        List<PendingTradeResponse> released,
        List<PendingTradeResponse> stillWaiting,
        List<PendingTradeFailure> failures) {
    public PendingTradeReleaseResponse {
        recorded = List.copyOf(recorded);
        stillPending = List.copyOf(stillPending);
        failed = Collections.unmodifiableMap(new LinkedHashMap<>(failed));
        released = List.copyOf(released);
        stillWaiting = List.copyOf(stillWaiting);
        failures = List.copyOf(failures);
    }
}
