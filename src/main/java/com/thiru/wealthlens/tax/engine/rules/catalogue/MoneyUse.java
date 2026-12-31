package com.thiru.wealthlens.tax.engine.rules.catalogue;

/**
 * What paying a claim's sum does with the person's money (W-940). An entry states it, so that a plan can offer what locks money away
 * apart from what buys something, without a list of rules in code.
 */
public enum MoneyUse {

    /** Kept as the person's own, but put where it cannot be drawn freely. */
    PUT_ASIDE,

    /** Spent on something bought, such as insurance cover. */
    SPENT
}
