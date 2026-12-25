package com.thiru.wealthlens.portfolio.trade.dto.enums;

/** How the row of a broker's file says its trade was settled; a file that does not say is read as {@link #NETTED} (W-540q8). */
public enum TradeSettlement {
    /** The day's purchases and sales of a share are set off, and only the rest is delivered. */
    NETTED,
    /** Every trade is delivered, so a purchase and a sale of one day are never set off. */
    TRADE_FOR_TRADE,
    /** Shares the company bought back, off the market. */
    BUYBACK
}
