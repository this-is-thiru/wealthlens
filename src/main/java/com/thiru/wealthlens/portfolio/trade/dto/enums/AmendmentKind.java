package com.thiru.wealthlens.portfolio.trade.dto.enums;

/** How a trade was corrected (W-540k K1). */
public enum AmendmentKind {
    /** The trade is marked voided; it is no longer replayed, held or sold. */
    VOID,
    /** Quantity, price or trade date changed; the holding is rebuilt. */
    AMEND,
    /** What was bought and sold on one day became intraday, the rest staying a delivery (W-641); the holding is rebuilt. */
    SAME_DAY_SET_OFF,
    /** A sale's recorded charges were broken down by code; no amount changed (W-644). */
    CHARGES_BY_CODE
}
