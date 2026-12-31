package com.thiru.wealthlens.portfolio.holding.dto.enums;

import org.springframework.modulith.NamedInterface;

/** What the receiver of a gift was to its giver on the day of the gift, as the owner states it; whose the income is, the tax side's rule data says (W-968). */
@NamedInterface(name = "gains", propagate = false)
public enum GiftRelationship {
    SPOUSE,
    SONS_WIFE,
    OTHER
}
