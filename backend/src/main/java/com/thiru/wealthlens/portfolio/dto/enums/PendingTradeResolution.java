package com.thiru.wealthlens.portfolio.dto.enums;

/** How the owner resolved a pending trade (W-540, R4). */
public enum PendingTradeResolution {
    RECORD,
    RECORD_CORRECTED,
    NOT_A_TRADE,
    SAME_TRADE
}
