package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.pipeline.ComputationNode;
import com.thiru.wealthlens.tax.engine.pipeline.HeadsAfterSetOff;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.rules.condition.Declarations;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.DeclarationCode;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.trace.Notice;
import com.thiru.wealthlens.tax.engine.trace.Severity;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Gross total income: the total income before any Chapter VIII deduction (S2 s.122(10); D-132).
 *
 * <p>Salaries, house property and other sources are the heads the engine computes; it is their income after a head's
 * loss is set off against the others ({@code setoff}, D-217), capital gains with them (D-243). The business and profession
 * head holds intraday share trades (W-448) and futures and options (W-622a) only; any other business is not computed (W-622): a person who answers {@code BUSINESS_OR_PROFESSION_INCOME} yes is refused here, since a
 * figure without that income would be short (W-390b); unanswered, {@link TaxByBasisNode} says the tax assumes none.
 * Set-off carries the heads' lines; this node's own are the provident fund balances left out of it
 * ({@link ProvidentFundPayouts}).
 */
public final class GrossTotalIncomeNode implements ComputationNode {

    static final DeclarationCode BUSINESS_OR_PROFESSION_INCOME = new DeclarationCode("BUSINESS_OR_PROFESSION_INCOME");

    @Override
    public NodeId produces() {
        return NodeIds.GTI;
    }

    @Override
    public Set<NodeId> requires() {
        return Set.of(NodeIds.SETOFF);
    }

    @Override
    public Set<RuleSetId> ruleSets() {
        return Set.of(RuleSetIds.RS_RET_PF_BALANCE, RuleSetIds.RS_RET_PF_DEDUCTION);
    }

    /**
     * The notice for a year that asks the question when it is not answered: the tax then assumes no business or profession
     * income, and says so rather than refusing the figure (W-390b Q2a).
     */
    static Optional<Notice> unanswered(NodeContext ctx) {
        boolean asked = ctx.pack().declarations().containsKey(BUSINESS_OR_PROFESSION_INCOME);
        if (!asked || ctx.conditions().declarations().isAnswered(BUSINESS_OR_PROFESSION_INCOME)) {
            return Optional.empty();
        }
        return Optional.of(Notice.of(Severity.ACTION_REQUIRED, "Business or profession income is not answered, so this tax"
                + " assumes none; answer " + BUSINESS_OR_PROFESSION_INCOME + " to be told whether it can be computed."));
    }

    @Override
    public NodeResult evaluate(NodeContext ctx) {
        Declarations answers = ctx.conditions().declarations();
        if (answers.isAnswered(BUSINESS_OR_PROFESSION_INCOME) && answers.isYes(BUSINESS_OR_PROFESSION_INCOME)) {
            throw new IllegalArgumentException("Income from a business or profession is not computed yet, other than from"
                    + " intraday share trades and futures and options, so a tax figure without it would be short (W-622)");
        }
        MoneyValue total = MoneyValue.of(ctx.get(NodeIds.SETOFF, HeadsAfterSetOff.class).total());
        List<TraceLine> excluded = ProvidentFundPayouts.excluded(ctx, ctx.inputs().entered().providentFundPayouts());
        return excluded.isEmpty() ? NodeResult.untraced(total) : new NodeResult(total, excluded);
    }
}
