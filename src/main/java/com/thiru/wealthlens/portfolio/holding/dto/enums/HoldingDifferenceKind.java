package com.thiru.wealthlens.portfolio.holding.dto.enums;

/** What a difference between a replayed holding and the stored one is about (W-540d1a). */
public enum HoldingDifferenceKind {
    /** An open lot, named by its buy transaction. */
    LOT,
    /** A sale's rows, named by the sale's transaction. */
    OUTCOME,
    /** A holding the replay cannot rebuild: an action marked it without a ledger row, or its ledger names an action no longer stored. */
    NOT_REPLAYED
}
