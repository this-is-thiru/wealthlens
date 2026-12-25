package com.thiru.wealthlens.portfolio.trade.dto.enums;

/** Where a held broker-import row stands (W-440e1, D-1063 C16). */
public enum HeldTradeStatus {
    /** Resembles a trade entered by hand, or V2 refused it on release: waits for the owner's answer. */
    HELD,
    /** A later row of a held row's stock, broker and holder: recorded, in order, once the row before it is answered. */
    WAITING,
    /** The owner named it a trade already recorded: never recorded, its key kept so the file sent again records nothing. */
    SAME_TRADE;

    public boolean isOpen() {
        return this != SAME_TRADE;
    }
}
