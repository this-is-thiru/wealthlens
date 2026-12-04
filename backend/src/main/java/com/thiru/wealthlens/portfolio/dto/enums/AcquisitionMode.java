package com.thiru.wealthlens.portfolio.dto.enums;

/**
 * How {@code portfolio} recorded that a lot came to be held: bought, created by a corporate action, received by gift,
 * will or inheritance, or not recorded at all (rows written before W-088f). A fact, not a tax outcome: which modes keep
 * a special rate, or take a previous owner's cost and holding, is the tax side's rule data (W-088f2, W-226), so a new way
 * of acquiring is a new value here and new data there (D-249).
 */
public enum AcquisitionMode {
    PURCHASE,
    CORPORATE_ACTION,
    /** Received as a gift (2025 s.73(1) Table Sl. 1(a); 1961 s.49(1)(ii); W-226). */
    GIFT,
    /** Received under a will (2025 s.73(1) Table Sl. 1(a); 1961 s.49(1)(ii); W-226). */
    WILL,
    /** Received by succession, inheritance or devolution (2025 s.73(1) Table Sl. 1(b); 1961 s.49(1)(iii)(a); W-226). */
    INHERITANCE,
    UNRECORDED
}
