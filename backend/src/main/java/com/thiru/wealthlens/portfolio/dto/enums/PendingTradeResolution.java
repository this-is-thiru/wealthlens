package com.thiru.wealthlens.portfolio.dto.enums;

/** How the owner resolved a pending trade (W-540, R4; TENDER W-540f2). */
public enum PendingTradeResolution {
    RECORD,
    RECORD_CORRECTED,
    NOT_A_TRADE,
    SAME_TRADE,
    /** A sale inside a buyback's window, answered with the accepted quantity (W-540f2). */
    TENDER
}
