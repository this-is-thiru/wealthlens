package com.thiru.wealthlens.portfolio.trade.dto.enums;

/** Where a held trade came from, so it is matched against the other source (W-440e2, D-1063 C16). */
public enum HeldTradeSource {
    /** A row of a broker's file, matched against trades entered by hand. */
    BROKER_IMPORT,
    /** A trade entered by hand — V2, V1 or the template upload — matched against imported trades. */
    BY_HAND
}
