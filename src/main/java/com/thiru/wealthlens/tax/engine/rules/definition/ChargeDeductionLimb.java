package com.thiru.wealthlens.tax.engine.rules.definition;

/**
 * Where a charge on a disposal stands in computing a capital gain (2025 s.72; 1961 s.48; W-162a, D-375): the two
 * amounts the Acts deduct from the consideration, or neither. Closed: a new limb is new arithmetic.
 */
public enum ChargeDeductionLimb {

    /** Expenditure incurred wholly and exclusively in connection with the transfer (2025 s.72(1)(a); 1961 s.48(i)). */
    TRANSFER_EXPENDITURE,

    /** Part of the cost of acquisition (2025 s.72(1)(b); 1961 s.48(ii)). */
    COST_OF_ACQUISITION,

    /** Spent wholly and exclusively for a business (2025 s.32(k), s.34(1); 1961 s.36(1)(xv), s.37(1); W-448); never a capital gain's. */
    BUSINESS_EXPENSE,

    /** Not deducted, such as securities transaction tax (2025 s.72(3)(b); 1961 s.48, sixth proviso). */
    NOT_DEDUCTED;

    /** Whether the charge reduces the gain. */
    public boolean deducts() {
        return this != NOT_DEDUCTED;
    }
}
