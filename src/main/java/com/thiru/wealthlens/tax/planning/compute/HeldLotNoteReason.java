package com.thiru.wealthlens.tax.planning.compute;

/** Why a held lot has no term, or no day it turns long-term, beside the sentence that says it (W-816). */
public enum HeldLotNoteReason {
    /** The year's rows hold it short-term however long it is held. */
    ALWAYS_SHORT_TERM,
    /** A later year decides the day, and no rules ship for that year yet. */
    LATER_YEAR_HAS_NO_RULES,
    /** The fund's holdings shares are registered neither for the year read nor for the one before it. */
    FUND_SHARES_NOT_REGISTERED,
    /** Whether the bond is listed or market-linked is not registered. */
    BOND_FACTS_NOT_REGISTERED,
    /** The rows refused the lot for a reason of their own, which the sentence gives. */
    OTHER
}
