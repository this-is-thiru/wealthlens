package com.thiru.wealthlens.portfolio.trade.dto.enums;

/** Why a trade could not be recorded, for a page to say in its own words (W-836). */
public enum TradeRefusalReason {
    /** The stock's code was changed; the trade is entered under the new one. */
    STOCK_RENAMED,
    /** A corporate action due before the trade could not be applied, so the trade would be recorded on the wrong shares. */
    CORPORATE_ACTION_NOT_APPLIED,
    /** A same-day sale has no same-day buy left to square off. */
    SAME_DAY_SALE_WITHOUT_BUY,
    /** The shares credited are already recorded as a buy entered by hand. */
    ENTERED_BY_HAND,
    /** Another reason, which only the sentence gives. */
    OTHER
}
