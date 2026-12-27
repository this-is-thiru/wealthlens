package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeRefusalReason;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;

/** Why a trade could not be recorded, as a fact beside the sentence (W-836). */
public record TradeRefusal(TradeRefusalReason reason) {

    public static ExplainedRefusalException of(TradeRefusalReason reason, String message) {
        return new ExplainedRefusalException(message, new TradeRefusal(reason));
    }

    /** The reason a refusal carries, or {@code OTHER} for one that carries none. */
    public static TradeRefusalReason reasonOf(IllegalArgumentException refused) {
        return refused instanceof ExplainedRefusalException explained && explained.getFacts() instanceof TradeRefusal(var reason)
                ? reason : TradeRefusalReason.OTHER;
    }
}
