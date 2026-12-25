package com.thiru.wealthlens.portfolio.holding.dto.enums;

/** Which record a holding entry is (W-540q11): each has its own table, and its id is unique only within it. */
public enum HoldingEntryKind {
    TRADE,
    MOVEMENT,
    TRANSFER
}
