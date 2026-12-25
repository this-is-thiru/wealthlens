package com.thiru.wealthlens.portfolio.event.dto.enums;

/** What a quarterly perform did with one corporate action (W-540d3b). */
public enum CorporateActionPerformOutcome {
    /** The action was applied, and the keys it reached were rebuilt from their entries (W-540d3a). */
    PERFORMED,
    /** The action had already been applied for this broker; nothing was written. */
    ALREADY_PERFORMED,
    /** A trade dated before the action's record date is still waiting, so the action was left unapplied. */
    SKIPPED
}
