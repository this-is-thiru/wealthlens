package com.thiru.wealthlens.tax.planning.workspace;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.entity.helper.AuditColumns;
import com.thiru.wealthlens.shared.entity.model.CreatedWithId;
import com.thiru.wealthlens.shared.entity.model.CreatedWithIdSaved;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * One version of a year's entries ({@code DR 11} F2). {@code inputsJson} is {@code DraftInputs} as JSON text ({@code DraftInputsMapper}),
 * which holds the engine's {@code EnteredFacts} rather than a second model to keep in step (D-441 C1a); text, so no amount is reshaped
 * by storage.
 */
@Entity
@Table(schema = "tax", name = "tax_filing_drafts")
@EntityListeners({AuditingEntityListener.class, CreatedWithIdSaved.class})
@Data
@NoArgsConstructor
public class FilingDraft implements CreatedWithId {

    @Id
    private String id;

    @Column(name = "workspace_id")
    private String workspaceId;

    @Column(name = "profile_id")
    private String profileId;

    @Column(name = "tax_year_start")
    private int taxYearStart;

    @Column(name = "label")
    private String label;

    @Enumerated(EnumType.STRING)
    @Column(name = "status")
    private DraftStatus status;

    @Column(name = "current_revision")
    private int currentRevision;

    @Column(name = "inputs_json")
    private String inputsJson;

    @Column(name = "regime_election")
    private String regimeElection;

    /** When it was acted on, in UTC: a filed draft is kept by this, whatever its status later ({@code DR 14} O5; W-137). */
    @Column(name = "acted_on_at")
    private LocalDateTime actedOnAt;

    /** When it was last archived, in UTC; cleared on restore. What an archived draft's retention runs from (W-137). */
    @Column(name = "archived_at")
    private LocalDateTime archivedAt;

    /** Set by the staleness sweep when the law moved under this draft's last computation; cleared by computing again (W-138). */
    @Convert(converter = DraftStalenessConverter.class)
    @Column(name = "staleness")
    private DraftStaleness staleness;

    /** Set when a holding this draft's profile is taxed on was corrected since its last computation; cleared by computing again (W-540d4). */
    @Convert(converter = DraftHoldingsChangedConverter.class)
    @Column(name = "holdings_changed")
    private DraftHoldingsChanged holdingsChanged;

    @Embedded
    private AuditColumns auditMetadata = new AuditColumns();

    /** Moves to {@code next}, recording when it was acted on or archived; a draft leaving {@code ARCHIVED} is no longer archived. */
    public void moveTo(DraftStatus next, LocalDateTime atUtc) {
        status = next;
        if (next == DraftStatus.ACTED_ON) {
            actedOnAt = atUtc;
        }
        archivedAt = next == DraftStatus.ARCHIVED ? atUtc : null;
    }

    /** Records that a correction touched a holding this draft is taxed on: the first keeps {@code atUtc}, a later one appends its id. */
    public void recordHoldingsChange(LocalDateTime atUtc, String accountHolderId, String correctionId) {
        if (holdingsChanged == null) {
            holdingsChanged = new DraftHoldingsChanged(atUtc, accountHolderId, List.of(correctionId));
            return;
        }
        List<String> ids = new ArrayList<>(holdingsChanged.correctionIds());
        ids.add(correctionId);
        holdingsChanged = new DraftHoldingsChanged(holdingsChanged.since(), accountHolderId, ids, holdingsChanged.resets(),
                holdingsChanged.merges());
    }

    /** Records that a broker-and-holder reset touched a holding this draft is taxed on (W-586g g3, D-1474). */
    public void recordHoldingsReset(LocalDateTime atUtc, String accountHolderId, BrokerName brokerName) {
        DraftHoldingsChanged.Reset reset = new DraftHoldingsChanged.Reset(brokerName, atUtc);
        if (holdingsChanged == null) {
            holdingsChanged = new DraftHoldingsChanged(atUtc, accountHolderId, List.of(), List.of(reset), List.of());
            return;
        }
        List<DraftHoldingsChanged.Reset> resets = new ArrayList<>(holdingsChanged.resets());
        resets.add(reset);
        holdingsChanged = new DraftHoldingsChanged(
                holdingsChanged.since(), accountHolderId, holdingsChanged.correctionIds(), resets, holdingsChanged.merges());
    }

    /** Records that the holder this draft is taxed on, {@code accountHolderId}, was joined with {@code mergedHolderId} (W-751). */
    public void recordHoldersMerged(LocalDateTime atUtc, String accountHolderId, String mergedHolderId) {
        DraftHoldingsChanged before = holdingsChanged == null
                ? new DraftHoldingsChanged(atUtc, accountHolderId, List.of()) : holdingsChanged;
        List<DraftHoldingsChanged.Merge> merges = new ArrayList<>(before.merges());
        merges.add(new DraftHoldingsChanged.Merge(mergedHolderId, atUtc));
        holdingsChanged = new DraftHoldingsChanged(before.since(), accountHolderId, before.correctionIds(), before.resets(), merges);
    }

    /** Whether this instance is not yet stored (W-329b): never stored, never read back. */
    @Transient
    @JsonIgnore
    private boolean newlyCreated;

    @Override
    public boolean isNew() {
        return newlyCreated || id == null;
    }
}
