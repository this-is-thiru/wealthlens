package com.thiru.wealthlens.portfolio.event.dto.enums;

/** What a quarterly perform did with one corporate action (W-540d3b). */
public enum CorporateActionPerformOutcome {
    /** The action was applied, and the keys it reached were rebuilt from their entries (W-540d3a). */
    PERFORMED,
    /** The action had already been applied for this broker; nothing was written. */
    ALREADY_PERFORMED,
    /** The action was left unapplied, such as while a trade of its stock waits for an answer; the reason says why. */
    SKIPPED
}
