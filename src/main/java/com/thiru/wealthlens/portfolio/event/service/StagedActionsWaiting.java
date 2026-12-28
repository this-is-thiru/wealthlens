package com.thiru.wealthlens.portfolio.event.service;

import com.thiru.wealthlens.portfolio.event.dto.enums.StagedCorporateActionStatus;
import com.thiru.wealthlens.portfolio.event.repository.StagedCorporateActionRepository;
import com.thiru.wealthlens.shared.overview.WaitingCount;
import com.thiru.wealthlens.shared.overview.WaitingForAdmin;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Exchange rows still to be promoted or rejected (W-808). */
@Component
@RequiredArgsConstructor
class StagedActionsWaiting implements WaitingForAdmin {

    private final StagedCorporateActionRepository stagedActions;

    @Override
    public List<WaitingCount> waiting() {
        return List.of(new WaitingCount("STAGED_CORPORATE_ACTIONS", stagedActions.countByStatus(StagedCorporateActionStatus.PENDING_REVIEW)));
    }
}
