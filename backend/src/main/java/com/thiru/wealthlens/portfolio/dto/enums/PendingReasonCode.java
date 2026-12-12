package com.thiru.wealthlens.portfolio.dto.enums;

/** Why a trade was placed in {@code portfolio.pending_trades} (W-540, C1). */
public enum PendingReasonCode {
    /** Resembles a trade already recorded from another source (hand vs broker import). */
    RESEMBLES_RECORDED,
    /** A later row of the same holding key waiting behind an open pending row. */
    WAITING_BEHIND,
    /** Blocked by a split, bonus or demerger not yet performed. */
    AWAITING_CORPORATE_ACTION,
    /** Refused by validation or lot rules on release; stays pending for the owner. */
    REFUSED_ON_RELEASE
}
