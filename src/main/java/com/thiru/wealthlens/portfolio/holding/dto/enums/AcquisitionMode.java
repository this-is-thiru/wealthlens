package com.thiru.wealthlens.portfolio.holding.dto.enums;

import org.springframework.modulith.NamedInterface;

/**
 * How {@code portfolio} recorded that a lot came to be held: bought, created by a corporate action, received by gift,
 * will or inheritance, or on a partition, liquidation or dissolution (W-453c), or not recorded at all (rows written before W-088f). A fact, not a tax outcome: which modes keep
 * a special rate, or take a previous owner's cost and holding, is the tax side's rule data (W-088f2, W-226), so a new way
 * of acquiring is a new value here and new data there (D-249).
 */
@NamedInterface(name = "gains", propagate = false)
public enum AcquisitionMode {
    PURCHASE,
    CORPORATE_ACTION,
    /** Received as a gift (2025 s.73(1) Table Sl. 1(a); 1961 s.49(1)(ii); W-226). */
    GIFT,
    /** Received under a will (2025 s.73(1) Table Sl. 1(a); 1961 s.49(1)(ii); W-226). */
    WILL,
    /** Received by succession, inheritance or devolution (2025 s.73(1) Table Sl. 1(b); 1961 s.49(1)(iii)(a); W-226). */
    INHERITANCE,
    /** Received on the total or partial partition of a Hindu undivided family (2025 s.73(1) Table Sl. 1(f), s.70(1)(a); 1961 s.49(1)(i); W-453c). */
    PARTITION,
    /** Received on the distribution of a company's assets on its liquidation (2025 s.73(1) Table Sl. 1(c); 1961 s.49(1)(iii)(c); W-453c). */
    LIQUIDATION,
    /** Received on the distribution of a firm's, body of individuals' or association of persons' assets on its dissolution (1961 s.49(1)(iii)(b); W-453c). */
    DISSOLUTION,
    /** Credited by an initial public offering, acquired on the date the depository credits it (W-540h1, R-1). */
    IPO,
    /** Credited under an employee share option plan, at the cost stated on the exercise (W-540h1). */
    ESOP,
    UNRECORDED
}
