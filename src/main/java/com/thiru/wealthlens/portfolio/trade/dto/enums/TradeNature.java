package com.thiru.wealthlens.portfolio.trade.dto.enums;

/** Whether a trade is delivery or intraday (W-540j). A trade stored before W-540j reads as {@link #DELIVERY}. */
public enum TradeNature {
    DELIVERY,
    INTRADAY
}
