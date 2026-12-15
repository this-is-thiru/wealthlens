package com.thiru.wealthlens.corporate.dto;

/** Counts of one exchange corporate-action CSV import into the staging queue (W-540q2). */
public record StagedCorporateActionImportResult(int staged, int skippedDuplicate, int skippedNotHeld,
                                                int skippedNonStructural) {
}
