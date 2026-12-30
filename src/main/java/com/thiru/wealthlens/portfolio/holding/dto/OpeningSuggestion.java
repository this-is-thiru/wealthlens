package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * A read-only suggested opening position for one holding key with pending {@code EXCEEDS_HOLDING} sales not behind a
 * blocking gap (W-586g g2, D-1471). Nothing is stored; the caller confirms by posting an opening through
 * {@code POST /api/v1/me/portfolio/movements}.
 *
 * @param atLeast the fewest shares that cover the waiting sales; empty where {@code reason} says why no number is given
 * @param stockName the stock's name on file (W-918); empty while it has none
 * @param reasonCode the reason as a code (W-918); empty where there is none
 * @param eventsBetween the company events that keep a number from being given, oldest first; empty where there is no reason
 */
public record OpeningSuggestion(
        String stockCode,
        BrokerName brokerName,
        String accountHolderId,
        LocalDate openOn,
        Optional<Double> atLeast,
        Optional<String> reason,
        List<String> pendingTradeIds,
        Optional<String> stockName,
        Optional<NoQuantityReason> reasonCode,
        List<EventBetween> eventsBetween) {

    public OpeningSuggestion {
        pendingTradeIds = List.copyOf(pendingTradeIds);
        eventsBetween = List.copyOf(eventsBetween);
    }

    /** Why no number of shares is suggested. */
    public enum NoQuantityReason {
        /** A company event that changes the share count falls between the opening and the last waiting sale. */
        CORPORATE_ACTION_BETWEEN
    }

    /** @param date the day the event takes effect: its ex-date, or its record date where it has none */
    public record EventBetween(String corporateActionId, CorporateActionType type, LocalDate date) {
    }
}
