package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.pipeline.ComputationNode;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.pipeline.TaxByBasis;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.Set;

/**
 * The amount payable before filing effects: the whole tax after rebate plus the surcharge and the cess (D-080, D-086),
 * less the relief for salary received in arrears or in advance (2025 s.157(1); W-089a, D-1199) — the figure
 * {@code round.netpayable} rounds.
 *
 * <p>No rule states it; it is "an arithmetic sum of already-computed rows" ({@code REBATE-ORDER-001}),
 * each of which has its own line. So the node emits none, and the sum shows as the rounding line's input.
 *
 * <p>The relief is subtracted here, not after: s.157 is one of Chapter IX A's "rebates and reliefs", allowed from the
 * income-tax as s.155(1) allows the rebate, so the regime comparison, advance tax and interest all read the tax after it.
 *
 * <p>Credits are not subtracted here (D-436 C1a, superseding that clause of D-080): this stays the bill elections
 * compare; {@link BalanceNode} takes the credits from it.
 */
public final class NetPayableNode implements ComputationNode {

    @Override
    public NodeId produces() {
        return NodeIds.TAX_NETPAYABLE;
    }

    @Override
    public Set<NodeId> requires() {
        return Set.of(NodeIds.TAX_AFTERREBATE, NodeIds.TAX_SURCHARGE, NodeIds.TAX_CESS, NodeIds.TAX_RELIEF_ARREARS);
    }

    @Override
    public Set<RuleSetId> ruleSets() {
        return Set.of();
    }

    @Override
    public NodeResult evaluate(NodeContext ctx) {
        Money tax = ctx.get(NodeIds.TAX_AFTERREBATE, TaxByBasis.class).asMoney();
        Money surcharge = ctx.get(NodeIds.TAX_SURCHARGE, MoneyValue.class).amount();
        Money cess = ctx.get(NodeIds.TAX_CESS, MoneyValue.class).amount();
        Money relief = ctx.get(NodeIds.TAX_RELIEF_ARREARS, MoneyValue.class).amount();
        return NodeResult.untraced(MoneyValue.of(tax.plus(surcharge).plus(cess).minus(relief)));
    }
}
