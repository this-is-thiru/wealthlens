package com.thiru.wealthlens.portfolio.dto.enums;

/** How a trade was corrected (W-540k K1). */
public enum AmendmentKind {
    /** The trade is marked voided; it is no longer replayed, held or sold. */
    VOID,
    /** Quantity, price or trade date changed; the holding is rebuilt. */
    AMEND
}
