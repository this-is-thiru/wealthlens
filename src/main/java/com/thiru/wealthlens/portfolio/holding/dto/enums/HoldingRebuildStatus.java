package com.thiru.wealthlens.portfolio.holding.dto.enums;

/** What a rebuild of one holding did (W-540d2a). */
public enum HoldingRebuildStatus {
    /** The holding's lots, sale rows and P&L gains were replaced by its replay. */
    REBUILT,
    /** The replay agrees with what is stored; nothing was written. */
    UNCHANGED,
    /** The replay cannot rebuild the holding: a ledger action no longer stored, an action unrecorded, or a sale it cannot take. */
    REFUSED_NOT_REPLAYED,
    /** A gift debit or outward custody transfer names lots the replay cannot move; an amendment, void or action is refused. */
    REFUSED_MOVED_LOTS,
    /** The holding holds a trade of the removed V1 flow, or one recorded before trades named their flow; its history is kept as stored. */
    REFUSED_V1_FLOW
}
