package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeRefusalReason;

/** A waiting trade that was tried and could not be recorded (W-836). */
public record PendingTradeFailure(String id, TradeRefusalReason reason, String message) {

    public static PendingTradeFailure of(String id, IllegalArgumentException refused) {
        return new PendingTradeFailure(id, TradeRefusal.reasonOf(refused), refused.getMessage());
    }
}
