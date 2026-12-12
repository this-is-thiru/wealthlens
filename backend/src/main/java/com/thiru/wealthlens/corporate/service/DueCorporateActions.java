package com.thiru.wealthlens.corporate.service;

import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.dto.CorporateActionsDue;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Applies the splits, bonuses and demergers a trade must follow, before the trade is recorded (W-540d3c, W-540 C5): nothing waits
 * for an action any more. Heard synchronously, in the trade's transaction, so an apply that fails refuses the trade and leaves
 * nothing half-done. Each action goes through the perform's own path, which also rebuilds the keys it reaches (d3a).
 */
@Component
@RequiredArgsConstructor
public class DueCorporateActions {

    private final CorporateActionRepository corporateActionRepository;
    private final CorporateActionService corporateActionService;

    @EventListener
    public void apply(CorporateActionsDue due) {
        for (String id : due.corporateActionIds()) {
            CorporateActionEntity action = corporateActionRepository.findById(id).orElseThrow(() ->
                    new IllegalStateException("The due corporate action " + id + " is no longer stored"));
            corporateActionService.performPendingCorporateAction(due.email(), action, due.brokerName());
        }
    }
}
