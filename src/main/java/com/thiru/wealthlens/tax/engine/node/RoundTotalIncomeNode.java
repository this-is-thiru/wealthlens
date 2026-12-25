package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.pipeline.ComputationNode;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import java.util.List;
import java.util.Set;

/**
 * The total income rounded to the nearest ₹10 before any slab is walked — the first of the two rounding
 * points (S2 s.516; 1961 s.288A; {@code RATE-ROUND-003}).
 */
public final class RoundTotalIncomeNode implements ComputationNode {

    private static final RoundingStep STEP =
            new RoundingStep(NodeIds.ROUND_TOTALINCOME, List.of(NodeIds.TOTALINCOME), RuleSetIds.RS_RATE_ROUND_TOTAL_INCOME);

    @Override
    public NodeId produces() {
        return STEP.produces();
    }

    @Override
    public Set<NodeId> requires() {
        return Set.copyOf(STEP.reads());
    }

    @Override
    public Set<RuleSetId> ruleSets() {
        return Set.of(STEP.ruleSet());
    }

    @Override
    public NodeResult evaluate(NodeContext ctx) {
        return STEP.apply(ctx);
    }
}
