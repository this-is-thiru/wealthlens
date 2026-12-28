package com.thiru.wealthlens.portfolio.holding.dto.enums;

import org.springframework.modulith.NamedInterface;

/** Why one of the user's people could not be added, renamed or merged (W-844). */
@NamedInterface(name = "holdings", propagate = false)
public enum AccountHolderRefusalReason {
    /** The user has no such person. */
    NOT_ON_FILE,
    NAME_TAKEN,
    /** The user's own entry is not merged into another. */
    OWN_ENTRY,
    SAME_PERSON,
    /** Both have a date their imports from one broker start on, and one person keeps only one. */
    BOTH_HAVE_IMPORT_START,
    /** Each is named by a tax profile, and one person's trades cannot be two people's. */
    BOTH_HAVE_TAX_PROFILE
}
