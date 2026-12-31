package com.thiru.wealthlens.tax.planning.compute;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FollowedPlanRepository extends JpaRepository<FollowedPlan, String> {

    Optional<FollowedPlan> findByDraftId(String draftId);

    void deleteByDraftId(String draftId);
}
