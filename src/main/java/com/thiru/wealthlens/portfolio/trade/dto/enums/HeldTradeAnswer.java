package com.thiru.wealthlens.portfolio.trade.dto.enums;

/** The owner's answer to a held row (W-440e1, D-1063 C16). */
public enum HeldTradeAnswer {
    /** The row is a trade already recorded: it is dropped and its key kept. */
    SAME_TRADE,
    /** The row is a trade of its own: it is recorded. */
    DIFFERENT_TRADE
}
