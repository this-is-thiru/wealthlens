package com.thiru.wealthlens.portfolio.trade.dto.enums;

import org.springframework.modulith.NamedInterface;

/** What a sale left out of a year's gains lacks (W-815). */
@NamedInterface(name = "gains", propagate = false)
public enum MissingSaleFact {
    /** A fund's holdings shares for the year of sale; an admin registers them. */
    FUND_SHARES_NOT_REGISTERED,
    /** Whether a bond is listed or market-linked; an admin confirms it. */
    BOND_FACTS_NOT_REGISTERED,
    /** What the shares cost; the user states it. */
    COST_NOT_KNOWN,
    /** Which charges the sale or its purchase bore, by code; the user enters them. */
    CHARGES_WITHOUT_BREAKDOWN
}
