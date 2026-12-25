package com.thiru.wealthlens.portfolio.event.dto;

import java.util.List;

/** Counts of one exchange corporate-action CSV import into the staging queue, with the codes skipped as not held (W-540q2, W-579). */
public record StagedCorporateActionImportResult(int staged, int skippedDuplicate, int skippedNotHeld,
                                                int skippedNonStructural, List<String> skippedNotHeldCodes) {

    public StagedCorporateActionImportResult {
        skippedNotHeldCodes = List.copyOf(skippedNotHeldCodes);
    }
}
