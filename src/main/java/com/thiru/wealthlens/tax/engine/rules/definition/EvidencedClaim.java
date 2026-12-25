package com.thiru.wealthlens.tax.engine.rules.definition;

import org.springframework.modulith.NamedInterface;

/**
 * A row of the table of claims whose evidence, proof or particulars an employee furnishes to have them counted in the
 * deduction from salary (2025 s.392(5)(b) with Income-tax Rules, 2026 r.205(2) Table; 1961 s.192(2D) with Income-tax
 * Rules, 1962 r.26C(2) Table; W-454d).
 */
@NamedInterface("input")
public enum EvidencedClaim {

    /** Sl. 1: house rent allowance — the landlord's name, address and PAN above the year's aggregate-rent threshold. */
    HOUSE_RENT_ALLOWANCE,

    /** Sl. 2: leave travel concession or assistance — evidence of expenditure. */
    LEAVE_TRAVEL,

    /** Sl. 3: interest under the head "Income from house property" — the lender's name, address and PAN. */
    HOUSE_PROPERTY_INTEREST,

    /** Sl. 4: a deduction under Chapter VIII (1961: Chapter VI-A) — evidence of investment or expenditure. */
    CHAPTER_VIII
}
