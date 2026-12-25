package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import java.util.List;

/**
 * A corporate action performed on a holding, as the replay applies it (W-540d1b1): the action's stored facts, the allotment
 * transactions it wrote for this holding, whose ids name the lot it made ({@code HoldingComparison} matches a lot by its first buy),
 * and its typed legs, which name a conversion's target instruments, ratio and cost shares (W-540i1).
 *
 * @param action the performed action, read from the applied-action ledger's row
 * @param allotments the transactions the action allotted to this holding; empty for a split, which allots none
 * @param legs the action's typed legs; empty for a split, bonus or demerger, which carry their facts elsewhere
 */
public record ReplayedAction(CorporateActionEntity action, List<TransactionEntity> allotments,
                             List<CorporateActionLegEntity> legs) {

    public ReplayedAction {
        allotments = List.copyOf(allotments);
        legs = List.copyOf(legs);
    }

    /** An action whose facts need no typed legs, so a replay of a split, bonus or demerger names none. */
    public ReplayedAction(CorporateActionEntity action, List<TransactionEntity> allotments) {
        this(action, allotments, List.of());
    }
}
