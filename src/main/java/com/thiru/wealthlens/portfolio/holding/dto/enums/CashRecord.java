package com.thiru.wealthlens.portfolio.holding.dto.enums;

/** Whether an entry of a holding's history moved money, and whether the sum is known (W-540q11). */
public enum CashRecord {
    /** Money moved and the sum is recorded. */
    RECORDED,
    /** No money moved. */
    NONE,
    /** Shares came or went and what was paid for them was never recorded; never to be read as zero. */
    NOT_RECORDED
}
