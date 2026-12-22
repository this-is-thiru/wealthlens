package com.thiru.wealthlens.taxengine.node;

import com.thiru.wealthlens.taxengine.input.IntradayTrade;
import com.thiru.wealthlens.taxengine.pipeline.ComputationNode;
import com.thiru.wealthlens.taxengine.pipeline.MoneyValue;
import com.thiru.wealthlens.taxengine.pipeline.NodeContext;
import com.thiru.wealthlens.taxengine.pipeline.NodeResult;
import com.thiru.wealthlens.taxengine.rules.condition.ItemFacts;
import com.thiru.wealthlens.taxengine.rules.definition.ChargeDeduction;
import com.thiru.wealthlens.taxengine.rules.definition.ChargeDeductionLimb;
import com.thiru.wealthlens.taxengine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.taxengine.rules.generated.NodeIds;
import com.thiru.wealthlens.taxengine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.taxengine.rules.id.ItemFactId;
import com.thiru.wealthlens.taxengine.rules.id.NodeId;
import com.thiru.wealthlens.taxengine.rules.id.RuleSetId;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxengine.rules.pack.RuleRow;
import com.thiru.wealthlens.taxengine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.taxengine.rules.reason.Reason;
import com.thiru.wealthlens.taxengine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.taxengine.trace.Notice;
import com.thiru.wealthlens.taxengine.trace.Severity;
import com.thiru.wealthlens.taxengine.trace.StepKind;
import com.thiru.wealthlens.taxengine.trace.TraceAnnotation;
import com.thiru.wealthlens.taxengine.trace.TraceLine;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Profits and gains of business or profession, of which only a speculation business in shares is computed: the year's intraday
 * trades taken together (2025 s.26(3), s.66(31); 1961 s.28 Explanation 2, s.43(5); W-448). Any other business is refused by
 * {@link GrossTotalIncomeNode}.
 *
 * <p>The profit is what the sales fetched less what the shares cost and less the charges {@code RS-BUS-SPECULATION-CHARGE}
 * deducts. Securities transaction tax is one of them, though a capital gain may not deduct it (2025 s.32(k), s.72(3)(b); 1961
 * s.36(1)(xv), s.48). A charge no row covers refuses the computation. Each charge code is one line for the year.
 *
 * <p>A year whose trades end in a loss is refused: the loss may meet speculation profit only and is carried forward (2025
 * s.113; 1961 s.73), which W-620 computes.
 */
public final class BusinessIncomeNode implements ComputationNode {

    /** What having business income changes outside this figure, none of it computed here (W-082e, W-090c3). */
    private static final List<Notice> FOLLOWS = List.of(
            Notice.of(Severity.ATTENTION, "Intraday share trades are business income, so the return needs the form for business"
                    + " income, which is not filled here, and may have a later due date than the usual one; check the due date entered."),
            Notice.of(Severity.ATTENTION, "With business income, choosing the old regime also binds later years and can be withdrawn"
                    + " only once; that history is not tracked here."),
            Notice.of(Severity.ATTENTION, "Whether these trades require books of account or an audit is not checked here."));

    private static final ItemFactId CODE = new ItemFactId("charge.code");
    private static final ItemFactId SEGMENT = new ItemFactId("trade.transfer.segment");

    @Override
    public NodeId produces() {
        return NodeIds.BUSINESS_INCOME;
    }

    @Override
    public Set<NodeId> requires() {
        return Set.of();
    }

    @Override
    public Set<RuleSetId> ruleSets() {
        return Set.of(RuleSetIds.RS_BUS_SPECULATION, RuleSetIds.RS_BUS_SPECULATION_CHARGE);
    }

    @Override
    public NodeResult evaluate(NodeContext ctx) {
        List<IntradayTrade> trades = ctx.inputs().capitalGains().intradayTrades();
        if (trades.isEmpty()) {
            return NodeResult.untraced(MoneyValue.of(Money.ZERO));
        }
        Money fetched = trades.stream().map(IntradayTrade::consideration).reduce(Money.ZERO, Money::plus);
        Money profit = fetched.minus(trades.stream().map(IntradayTrade::cost).reduce(Money.ZERO, Money::plus));
        List<TraceLine> lines = new ArrayList<>();
        lines.add(ctx.traceLine(1, speculation(ctx).id(), StepKind.MEASURE, fetched, profit)
                .withLimitedBy("intraday sales less the cost of the shares sold, before charges"));
        Map<String, Money> charges = new TreeMap<>();
        trades.stream().flatMap(trade -> trade.charges().stream())
                .forEach(charge -> charges.merge(charge.code(), charge.amount(), Money::plus));
        for (Map.Entry<String, Money> charge : charges.entrySet()) {
            RuleRow row = rowOf(ctx, charge.getKey());
            Money deducted = isDeducted(ctx, row) ? charge.getValue() : Money.ZERO;
            lines.add(ctx.traceLine(lines.size() + 1, row.id(), StepKind.MEASURE, charge.getValue(), deducted)
                    .withLimitedBy(charge.getKey() + " on intraday trades")
                    .withReason(new Reason(isDeducted(ctx, row) ? ReasonCodes.BUSINESS_CHARGE_DEDUCTED
                            : ReasonCodes.BUSINESS_CHARGE_NOT_DEDUCTED, Map.of())));
            profit = profit.minus(deducted);
        }
        if (profit.isLessThan(Money.ZERO)) {
            throw new IllegalArgumentException("The year's intraday trades end in a loss of " + Money.ZERO.minus(profit)
                    + ", which may be set off against intraday profit only and is carried forward; that is not computed yet"
                    + " (W-620)");
        }
        return new NodeResult(MoneyValue.of(profit), lines, List.of(new TraceAnnotation(1, FOLLOWS)));
    }

    private static boolean isDeducted(NodeContext ctx, RuleRow row) {
        return RuleDefinitions.require(TemporallyApportionedCap.governingVersion(row, ctx.inputs().temporal()).definition(),
                ChargeDeduction.class, row.id()).limb() == ChargeDeductionLimb.BUSINESS_EXPENSE;
    }

    private static RuleRow speculation(NodeContext ctx) {
        return ctx.optionalRuleOf(RuleSetIds.RS_BUS_SPECULATION, ItemFacts.of(SEGMENT, "INTRADAY"))
                .orElseThrow(() -> new IllegalArgumentException("Intraday trades fall in no row of " + RuleSetIds.RS_BUS_SPECULATION
                        + " for " + ctx.pack().taxYear().label() + ", so how they are taxed is unknown"));
    }

    private static RuleRow rowOf(NodeContext ctx, String code) {
        return ctx.optionalRuleOf(RuleSetIds.RS_BUS_SPECULATION_CHARGE, ItemFacts.of(CODE, code))
                .orElseThrow(() -> new IllegalArgumentException("The charge " + code + " on intraday trades falls in no row of "
                        + RuleSetIds.RS_BUS_SPECULATION_CHARGE + " for " + ctx.pack().taxYear().label()
                        + ", so whether it reduces the profit is unknown"));
    }
}
