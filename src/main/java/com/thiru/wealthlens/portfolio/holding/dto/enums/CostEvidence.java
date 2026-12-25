package com.thiru.wealthlens.portfolio.holding.dto.enums;

/**
 * What a lot's or a sale row's cost rests on (W-586c, D-1429 C1): a recorded trade or non-opening credit ({@link #COMPLETE}),
 * an opening position whose cost the user stated ({@link #STATED_OPENING}), or an opening position whose cost is unknown
 * ({@link #UNKNOWN_COST}). Listed from the strongest to the weakest.
 */
public enum CostEvidence {
    COMPLETE,
    STATED_OPENING,
    UNKNOWN_COST;

    /** What a cost made up of two parts rests on: the weaker of the two. */
    public CostEvidence weaker(CostEvidence other) {
        return compareTo(other) >= 0 ? this : other;
    }
}
