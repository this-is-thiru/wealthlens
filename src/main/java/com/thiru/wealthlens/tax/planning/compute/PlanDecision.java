package com.thiru.wealthlens.tax.planning.compute;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.thiru.wealthlens.shared.entity.helper.AuditColumns;
import com.thiru.wealthlens.shared.entity.model.CreatedWithId;
import com.thiru.wealthlens.shared.entity.model.CreatedWithIdSaved;
import com.thiru.wealthlens.tax.engine.api.PlannedStep;
import com.thiru.wealthlens.tax.engine.api.YearPlan;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/** What the person decided about one step of a draft's plan (W-944): one row a step, the last decision standing. */
@Entity
@Table(schema = "tax", name = "tax_plan_decisions")
@EntityListeners({AuditingEntityListener.class, CreatedWithIdSaved.class})
@Data
@NoArgsConstructor
public class PlanDecision implements CreatedWithId {

    @Id
    private String id;

    @Column(name = "draft_id")
    private String draftId;

    @Enumerated(EnumType.STRING)
    @Column(name = "step_kind")
    private YearPlan.Kind stepKind;

    @Column(name = "step_code")
    private String stepCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision")
    private Choice decision;

    /** UTC. */
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    /** What a person can say of a step. */
    public enum Choice {
        /** Taken; the tax counts it once the draft shows it. */
        DONE,
        /** Not to be taken: the plan is worked out without it. */
        TURNED_DOWN,
        /** To be taken later: it stays in the plan. */
        LATER
    }

    PlannedStep step() {
        return new PlannedStep(stepKind, stepCode);
    }

    /** The steps {@code decided} leaves out of the plan. */
    static Set<PlannedStep> turnedDown(List<PlanDecision> decided) {
        return decided.stream().filter(decision -> decision.getDecision() == Choice.TURNED_DOWN).map(PlanDecision::step)
                .collect(Collectors.toUnmodifiableSet());
    }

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
