package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * A read-only suggested opening position for one holding key with pending {@code EXCEEDS_HOLDING} sales not behind a
 * blocking gap (W-586g g2, D-1471). Nothing is stored; the caller confirms by posting an opening through
 * {@code POST /api/v1/me/portfolio/movements}.
 */
public record OpeningSuggestion(
        String stockCode,
        BrokerName brokerName,
        String accountHolderId,
        LocalDate openOn,
        Optional<Double> atLeast,
        Optional<String> reason,
        List<String> pendingTradeIds) {

    public OpeningSuggestion {
        pendingTradeIds = List.copyOf(pendingTradeIds);
    }
}
