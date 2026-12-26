package com.thiru.wealthlens.tax.planning.workspace;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * One save as a client lists it; the state at it is read by replay.
 *
 * @param savedAt when it was saved, in UTC (W-744); empty for a row that kept no time
 * @param importedFrom the salary workbook the save came from, if one (W-133b C5a)
 */
public record RevisionResponse(int revisionNumber, String changedBy, Optional<LocalDateTime> savedAt, boolean reopened, Optional<WorkbookImport> importedFrom) {

    public static RevisionResponse of(DraftRevision stored) {
        return new RevisionResponse(stored.getRevisionNumber(), stored.getChangedBy(),
                Optional.ofNullable(stored.getAuditMetadata().getCreatedAt()), stored.isReopened(),
                Optional.ofNullable(stored.getImportedFrom()));
    }
}
