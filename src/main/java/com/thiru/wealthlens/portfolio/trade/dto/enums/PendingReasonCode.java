package com.thiru.wealthlens.portfolio.trade.dto.enums;

/** Why a trade was placed in {@code portfolio.pending_trades} (W-540, C1). */
public enum PendingReasonCode {
    /** Resembles a trade already recorded from another source (hand vs broker import). */
    RESEMBLES_RECORDED,
    /** A later row of the same holding key waiting behind an open pending row. */
    WAITING_BEHIND,
    /** V48 assigned this to trades awaiting an action. No new row gets it since due actions run before a trade. */
    AWAITING_CORPORATE_ACTION,
    /** Refused by validation or lot rules on release; stays pending for the owner. */
    REFUSED_ON_RELEASE,
    /** A sale inside a buyback's window, waiting for the owner's accepted quantity (W-540f, T2). */
    INSIDE_TENDER_WINDOW,
    /** A trade offsetting a pending row of the same key on the same day, opposite side, equal quantity and price (W-540f, T3). */
    OFFSETTING_PAIR,
    /** A broker sale exceeds the units available on its date. */
    EXCEEDS_HOLDING,
    /** A broker trade row names an instrument the alias registry does not yet know (W-596 C1). */
    UNKNOWN_INSTRUMENT,
    /** A broker trade predates the holding's opening position. */
    BEFORE_OPENING,
    /** A broker backfill row whose holding could not be rebuilt (W-586e e4, D-1460). */
    REBUILD_REFUSED
}
