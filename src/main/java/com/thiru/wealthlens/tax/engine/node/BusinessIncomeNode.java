package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.DerivativeResult;
import com.thiru.wealthlens.tax.engine.input.IntradayTrade;
import com.thiru.wealthlens.tax.engine.pipeline.BusinessHead;
import com.thiru.wealthlens.tax.engine.pipeline.ComputationNode;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.ChargeDeduction;
import com.thiru.wealthlens.tax.engine.rules.definition.ChargeDeductionLimb;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.trace.Notice;
import com.thiru.wealthlens.tax.engine.trace.Severity;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceAnnotation;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Profits and gains of business or profession, of which two are computed, each apart: a speculation business in shares, the
 * year's intraday trades taken together (2025 s.26(3), s.66(31); 1961 s.28 Explanation 2, s.43(5); W-448), and futures and
 * options, which the Acts except from speculation (2025 s.66(31)(a), (33); 1961 s.43(5) proviso (d); W-622a). Any other business
 * is refused by {@link GrossTotalIncomeNode}.
 *
 * <p>The intraday profit is what the sales fetched less what the shares cost; the futures and options result is each broker's,
 * as entered, summed. Each is lessened by the charges {@code RS-BUS-SPECULATION-CHARGE} deducts. Securities transaction tax is one of them, though a capital gain may not deduct it (2025 s.32(k), s.72(3)(b); 1961
 * s.36(1)(xv), s.48). A charge no row covers refuses the computation. Each charge code is one line for the year.
 *
 * <p>A loss is a negative amount here; {@link SetOffNode} sets it off as far as the law lets each business's loss reach, and
 * carries the rest forward (2025 ss.109, 112, 113; 1961 ss.71, 72, 73; W-620, W-622a).
 */
public final class BusinessIncomeNode implements ComputationNode {

    /** What having business income changes outside this figure, none of it computed in it (W-090c3). */
    private static final List<Notice> FOLLOWS = List.of(
            Notice.of(Severity.ATTENTION, "Intraday share trades are business income, so the return needs the form for business"
                    + " income, which is filled here only in part or not at all, and may have a later due date than the usual one;"
                    + " check every box of the form and the due date entered."),
            Notice.of(Severity.ATTENTION, "With business income, choosing the old regime also binds later years and can be withdrawn"
                    + " only once; enter in the draft any earlier year you chose it with business income, and any year you withdrew it."),
            Notice.of(Severity.ATTENTION, "Whether these trades require books of account or an audit is not checked here."));

    /** What futures and options change outside this figure, none of it computed in it (W-622a C2a). */
    private static final List<Notice> DERIVATIVES_FOLLOW = List.of(
            Notice.of(Severity.ATTENTION, "Futures and options are business income, so the return needs the form for business income"
                    + " and may have a later due date than the usual one; check every box of the form and the due date entered."),
            Notice.of(Severity.ATTENTION, "With business income, choosing the old regime also binds later years and can be withdrawn"
                    + " only once; enter in the draft any earlier year you chose it with business income, and any year you withdrew it."),
            Notice.of(Severity.ATTENTION, "The turnover of your futures and options, and whether they require books of account or an"
                    + " audit, are not worked out here."),
            Notice.of(Severity.ATTENTION, "Only the charges entered with your futures and options are deducted; other expenses, such as"
                    + " internet or software, are not, so this tax may be higher than what is due."));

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
        return Set.of(RuleSetIds.RS_BUS_SPECULATION, RuleSetIds.RS_BUS_DERIVATIVE, RuleSetIds.RS_BUS_SPECULATION_CHARGE);
    }

    @Override
    public NodeResult evaluate(NodeContext ctx) {
        List<TraceLine> lines = new ArrayList<>();
        List<TraceAnnotation> annotations = new ArrayList<>();
        Money speculation = Money.ZERO;
        List<IntradayTrade> trades = ctx.inputs().capitalGains().intradayTrades();
        if (!trades.isEmpty()) {
            annotations.add(new TraceAnnotation(1, FOLLOWS));
            speculation = intraday(ctx, trades, lines);
        }
        Money otherBusiness = Money.ZERO;
        List<DerivativeResult> results = ctx.inputs().entered().derivativeResults();
        if (!results.isEmpty()) {
            annotations.add(new TraceAnnotation(lines.size() + 1, DERIVATIVES_FOLLOW));
            otherBusiness = derivatives(ctx, results, lines);
        }
        BusinessHead head = new BusinessHead(speculation, otherBusiness);
        return lines.isEmpty() ? NodeResult.untraced(head) : new NodeResult(head, lines, annotations);
    }

    private static Money intraday(NodeContext ctx, List<IntradayTrade> trades, List<TraceLine> lines) {
        Money fetched = trades.stream().map(IntradayTrade::consideration).reduce(Money.ZERO, Money::plus);
        Money profit = fetched.minus(trades.stream().map(IntradayTrade::cost).reduce(Money.ZERO, Money::plus));
        lines.add(ctx.traceLine(lines.size() + 1, businessRow(ctx, RuleSetIds.RS_BUS_SPECULATION, "INTRADAY").id(), StepKind.MEASURE,
                fetched, profit).withLimitedBy("intraday sales less the cost of the shares sold, before charges"));
        Map<String, Money> charges = new TreeMap<>();
        trades.stream().flatMap(trade -> trade.charges().stream())
                .forEach(charge -> charges.merge(charge.code(), charge.amount(), Money::plus));
        return profit.minus(deducted(ctx, charges, "intraday trades", lines));
    }

    /** Futures and options are entered together, and one row covers both, so the row is asked for by either. */
    private static Money derivatives(NodeContext ctx, List<DerivativeResult> results, List<TraceLine> lines) {
        Money result = results.stream().map(DerivativeResult::resultBeforeCharges).reduce(Money.ZERO, Money::plus);
        lines.add(ctx.traceLine(lines.size() + 1, businessRow(ctx, RuleSetIds.RS_BUS_DERIVATIVE, "FUTURES").id(), StepKind.MEASURE,
                result, result).withLimitedBy("futures and options results as entered, before charges: "
                        + results.stream().map(DerivativeResult::broker).collect(Collectors.joining(", "))));
        Map<String, Money> charges = new TreeMap<>();
        results.forEach(entry -> entry.chargesByCode().forEach((code, amount) -> charges.merge(code, amount, Money::plus)));
        return result.minus(deducted(ctx, charges, "futures and options", lines));
    }

    /** What of the charges is deducted, a line for each code; {@code on} says what they were paid on. */
    private static Money deducted(NodeContext ctx, Map<String, Money> charges, String on, List<TraceLine> lines) {
        Money total = Money.ZERO;
        for (Map.Entry<String, Money> charge : charges.entrySet()) {
            RuleRow row = chargeRow(ctx, charge.getKey(), on);
            boolean isDeducted = isDeducted(ctx, row);
            Money deducted = isDeducted ? charge.getValue() : Money.ZERO;
            lines.add(ctx.traceLine(lines.size() + 1, row.id(), StepKind.MEASURE, charge.getValue(), deducted)
                    .withLimitedBy(charge.getKey() + " on " + on)
                    .withReason(new Reason(isDeducted ? ReasonCodes.BUSINESS_CHARGE_DEDUCTED
                            : ReasonCodes.BUSINESS_CHARGE_NOT_DEDUCTED, Map.of())));
            total = total.plus(deducted);
        }
        return total;
    }

    private static boolean isDeducted(NodeContext ctx, RuleRow row) {
        return RuleDefinitions.require(TemporallyApportionedCap.governingVersion(row, ctx.inputs().temporal()).definition(),
                ChargeDeduction.class, row.id()).limb() == ChargeDeductionLimb.BUSINESS_EXPENSE;
    }

    private static RuleRow businessRow(NodeContext ctx, RuleSetId ruleSet, String segment) {
        return ctx.optionalRuleOf(ruleSet, ItemFacts.of(SEGMENT, segment))
                .orElseThrow(() -> new IllegalArgumentException("Trades in the segment " + segment + " fall in no row of " + ruleSet
                        + " for " + ctx.pack().taxYear().label() + ", so how they are taxed is unknown"));
    }

    private static RuleRow chargeRow(NodeContext ctx, String code, String on) {
        return ctx.optionalRuleOf(RuleSetIds.RS_BUS_SPECULATION_CHARGE, ItemFacts.of(CODE, code))
                .orElseThrow(() -> new IllegalArgumentException("The charge " + code + " on " + on + " falls in no row of "
                        + RuleSetIds.RS_BUS_SPECULATION_CHARGE + " for " + ctx.pack().taxYear().label()
                        + ", so whether it reduces the profit is unknown"));
    }
}
