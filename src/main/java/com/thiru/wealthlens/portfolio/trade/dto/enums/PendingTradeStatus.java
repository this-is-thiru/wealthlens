package com.thiru.wealthlens.portfolio.trade.dto.enums;

/** Lifecycle state of a row in {@code portfolio.pending_trades} (W-540, C1). */
public enum PendingTradeStatus {
    /** Waiting for the owner's resolution or for a corporate action / earlier row. */
    PENDING,
    /** Resolved by recording the trade (as received or corrected). */
    RECORDED,
    /** Resolved as not a trade (e.g. a rejected tender return row): never recorded; key kept as settled. */
    NOT_A_TRADE,
    /** Resolved as a trade already recorded: never recorded; key kept as settled. */
    SAME_TRADE
}
