package com.thiru.wealthlens.portfolio.trade.dto.enums;

/** Why figures worked out from every trade (W-767), or another trade of the same stock (W-829), are refused. */
public enum WaitingTradesReason {
    /** Trades wait for the user's answer, so the holdings and gains are not complete. */
    TRADES_WAITING
}
