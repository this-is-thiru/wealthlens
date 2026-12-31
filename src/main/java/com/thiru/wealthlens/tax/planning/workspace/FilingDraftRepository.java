package com.thiru.wealthlens.tax.planning.workspace;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FilingDraftRepository extends JpaRepository<FilingDraft, String> {

    List<FilingDraft> findByWorkspaceId(String workspaceId);

    /** Every draft of a profile, across its years. */
    List<FilingDraft> findByProfileId(String profileId);

    /** Drafts in {@code status} last changed before {@code updatedBefore}: what auto-archive considers. */
    List<FilingDraft> findByStatusAndAuditMetadataUpdatedAtBefore(DraftStatus status, LocalDateTime updatedBefore);

    /** Archived drafts never acted on, archived before {@code archivedBefore}: what retention deletes on policy alone. */
    List<FilingDraft> findByStatusAndActedOnAtIsNullAndArchivedAtBefore(DraftStatus status, LocalDateTime archivedBefore);

    /** Every draft ever acted on: kept for as long as its year's law lets a loss be carried. */
    List<FilingDraft> findByActedOnAtIsNotNull();

    /** Drafts in any of {@code statuses}: the staleness sweep reads the ready and the filed. */
    List<FilingDraft> findByStatusIn(Collection<DraftStatus> statuses);

    /** Locks the draft's row until the transaction ends; read the draft after it. */
    @Query(value = "SELECT id FROM tax.tax_filing_drafts WHERE id = :id FOR UPDATE", nativeQuery = true)
    Optional<String> hold(@Param("id") String id);

    /** Writes the label alone; the persistence context is cleared, so the next read sees it. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE FilingDraft d SET d.label = :label WHERE d.id = :id")
    int rename(@Param("id") String id, @Param("label") String label);
}
