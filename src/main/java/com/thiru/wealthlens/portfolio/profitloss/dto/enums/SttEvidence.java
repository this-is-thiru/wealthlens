package com.thiru.wealthlens.portfolio.profitloss.dto.enums;

import org.springframework.modulith.NamedInterface;

/**
 * What {@code portfolio}'s records say about securities transaction tax on one side of a disposal (W-088j, D-292).
 *
 * <p>Four states, because "no record" is not "none levied": a disposal priced before the charge engine, or by the V1
 * sell, keeps no breakdown of its charges, and reading that as {@code NOT_PAID} once charged a listed-equity gain at
 * slab rates, silently (W-088f's F1). A fact, not a tax outcome: which states a special rate accepts is the tax side's
 * rule data.
 */
@NamedInterface(name = "gains", propagate = false)
public enum SttEvidence {

    /** A breakdown is on record and levied securities transaction tax above nil. */
    PAID,

    /**
     * A breakdown has its line, and the line is nil: the tax is rounded to the rupee, so a small trade that was charged records ₹0
     * (D-1633). Whether the trade was chargeable is not said.
     */
    LEVIED_NIL,

    /** A breakdown is on record and has no line for it. */
    NOT_PAID,

    /** No breakdown is on record, or a fund unit's has no line for it, so whether it was levied is not known. */
    UNKNOWN
}
