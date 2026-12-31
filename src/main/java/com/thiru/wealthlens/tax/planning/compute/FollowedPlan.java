package com.thiru.wealthlens.tax.planning.compute;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.thiru.wealthlens.shared.entity.helper.AuditColumns;
import com.thiru.wealthlens.shared.entity.model.CreatedWithId;
import com.thiru.wealthlens.shared.entity.model.CreatedWithIdSaved;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * The plan the person follows (W-945): one a draft, kept with everything it was worked out from, so that a later plan can be told apart from it
 * cause by cause.
 */
@Entity
@Table(schema = "tax", name = "tax_followed_plans")
@EntityListeners({AuditingEntityListener.class, CreatedWithIdSaved.class})
@Data
@NoArgsConstructor
public class FollowedPlan implements CreatedWithId {

    @Id
    private String id;

    @Column(name = "draft_id")
    private String draftId;

    @Column(name = "revision")
    private int revision;

    /** UTC. */
    @Column(name = "kept_at")
    private LocalDateTime keptAt;

    /** {@link KeptPlan} as text. */
    @Column(name = "plan_json")
    private String planJson;

    /** The {@code EngineInputs} it was worked out from, as text. */
    @Column(name = "inputs_json")
    private String inputsJson;

    @Embedded
    private AuditColumns auditMetadata = new AuditColumns();

    /** Whether this instance is not yet stored (W-329b): never stored, never read back. */
    @Transient
    @JsonIgnore
    private boolean newlyCreated;

    @Override
    public boolean isNew() {
        return newlyCreated || id == null;
    }
}
