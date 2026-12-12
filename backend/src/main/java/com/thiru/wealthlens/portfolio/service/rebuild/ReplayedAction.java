package com.thiru.wealthlens.portfolio.service.rebuild;

import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import java.util.List;

/**
 * A corporate action performed on a holding, as the replay applies it (W-540d1b1): the action's stored facts, and the allotment
 * transactions it wrote for this holding, whose ids name the lot it made ({@code HoldingComparison} matches a lot by its first buy).
 *
 * @param action the performed action, read from the applied-action ledger's row
 * @param allotments the transactions the action allotted to this holding; empty for a split, which allots none
 */
public record ReplayedAction(CorporateActionEntity action, List<TransactionEntity> allotments) {

    public ReplayedAction {
        allotments = List.copyOf(allotments);
    }
}
