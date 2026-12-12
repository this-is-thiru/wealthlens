package com.thiru.wealthlens.portfolio.dto.enums;

/** What a difference between a replayed holding and the stored one is about (W-540d1a). */
public enum HoldingDifferenceKind {
    /** An open lot, named by its buy transaction. */
    LOT,
    /** A sale's rows, named by the sale's transaction. */
    OUTCOME,
    /** A holding the replay does not yet cover: a demerger reached it, or an action marked it without a ledger row (W-540d1b2). */
    NOT_REPLAYED
}
