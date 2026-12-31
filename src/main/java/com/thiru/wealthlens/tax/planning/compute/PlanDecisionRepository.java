package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.YearPlan;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlanDecisionRepository extends JpaRepository<PlanDecision, String> {

    List<PlanDecision> findByDraftIdOrderByDecidedAtAscIdAsc(String draftId);

    Optional<PlanDecision> findByDraftIdAndStepKindAndStepCode(String draftId, YearPlan.Kind stepKind, String stepCode);

    Optional<PlanDecision> findByIdAndDraftId(String id, String draftId);

    void deleteByDraftId(String draftId);
}
