package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.AdditionalSalaryShare;
import com.thiru.wealthlens.tax.engine.input.LumpSumReceipt;
import com.thiru.wealthlens.tax.engine.pipeline.ComputationNode;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.pipeline.NodeValue;
import com.thiru.wealthlens.tax.engine.pipeline.TaxByBasis;
import com.thiru.wealthlens.tax.engine.rules.cap.CapContext;
import com.thiru.wealthlens.tax.engine.rules.cap.CapShape;
import com.thiru.wealthlens.tax.engine.rules.cap.PercentOfBase;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The relief when salary or family pension is received in arrears or in advance (2025 s.157(1)(a), (d); Rules 2026 r.73(1)
 * Table Sl. 1; W-089a, D-1199): Relief = A − B where A exceeds B.
 *
 * <p>A is the tax on the additional salary in the year of receipt: C, the tax on the total income, less D, the tax on the
 * total income reduced by it "as if the total income so reduced were the total income". D is the same pipeline recomputed
 * with the rounded total income pinned lower, as {@link SurchargeNode} recomputes U, so the slabs, the rebate, the surcharge
 * and the cess all bear on it as they bear on C. B is the tax each share would have cost in the year it belongs to, entered
 * from Form No. 39, Part B, row 3(i) ({@link AdditionalSalaryShare#taxInItsOwnYear()}).
 *
 * <p>The tax is C's three parts, after rebate, surcharge and cess — the "tax payable" Form No. 39 compares. A year whose pack
 * holds no row for the relief refuses a share rather than tax it without the relief unasked. TY 2025-26's rows are 1961 s.89
 * with Rules 1962 r.21A(2), the same computation (W-089a2, D-1203).
 *
 * <p>A gratuity, a compensation on termination or a commuted pension received in one sum is relieved at the earlier years'
 * average rate (Table Sl. 2 – 5; {@link LumpSumRelief}; W-089a1), and its relief is added to the salary's: Form No. 39
 * row 9 is the total of row 8's.
 */
public final class ArrearsReliefNode implements ComputationNode {

    @Override
    public NodeId produces() {
        return NodeIds.TAX_RELIEF_ARREARS;
    }

    @Override
    public Set<NodeId> requires() {
        return Set.of(NodeIds.TAX_AFTERREBATE, NodeIds.TAX_SURCHARGE, NodeIds.TAX_CESS, NodeIds.ROUND_TOTALINCOME);
    }

    @Override
    public Set<RuleSetId> ruleSets() {
        return Set.of(RuleSetIds.RS_REL_ARREARS, RuleSetIds.RS_REL_ARREARS_RECEIPT, RuleSetIds.RS_REL_ARREARS_BAR);
    }

    @Override
    public NodeResult evaluate(NodeContext ctx) {
        List<AdditionalSalaryShare> shares = ctx.inputs().entered().additionalSalaryShares();
        List<LumpSumReceipt> receipts = ctx.inputs().entered().lumpSumReceipts();
        if (shares.isEmpty() && receipts.isEmpty()) {
            return NodeResult.untraced(MoneyValue.of(Money.ZERO));
        }
        Money taxPayable = tax(ctx.get(NodeIds.TAX_AFTERREBATE, TaxByBasis.class),
                ctx.get(NodeIds.TAX_SURCHARGE, MoneyValue.class), ctx.get(NodeIds.TAX_CESS, MoneyValue.class));
        List<TraceLine> trace = new ArrayList<>();
        if (!shares.isEmpty()) {
            trace.add(salaryRelief(ctx, shares, taxPayable));
        }
        trace.addAll(LumpSumRelief.relieve(ctx, receipts, taxPayable, trace.size() + 1));
        Money relief = trace.stream().map(line -> ((MoneyValue) line.out()).amount()).reduce(Money.ZERO, Money::plus);
        return new NodeResult(MoneyValue.of(relief), trace);
    }

    /** Table Sl. 1: A − B where A exceeds B, as one line. */
    private TraceLine salaryRelief(NodeContext ctx, List<AdditionalSalaryShare> shares, Money withIt) {
        RuleRow row = ctx.optionalRuleOf(RuleSetIds.RS_REL_ARREARS).orElseThrow(() -> new IllegalArgumentException(
                "Relief for salary received in arrears or in advance is not computed for " + ctx.inputs().taxYear().label()
                        + "; remove the shares of additional salary, or enter the relief in the return yourself"));
        shares.stream().filter(share -> share.relatesTo().equals(ctx.inputs().taxYear())).findFirst().ifPresent(share -> {
            throw new IllegalArgumentException("A share of additional salary belongs to a tax year other than the one it was"
                    + " received in, but one names " + share.relatesTo().label() + " itself");
        });
        Money additional = shares.stream().map(AdditionalSalaryShare::amount).reduce(Money.ZERO, Money::plus);
        Money totalIncome = ctx.get(NodeIds.ROUND_TOTALINCOME, MoneyValue.class).amount();
        MoneyValue reduced = MoneyValue.of(totalIncome.minus(additional).floorAtZero());
        Money without = tax(recomputed(ctx, NodeIds.TAX_AFTERREBATE, reduced), recomputed(ctx, NodeIds.TAX_SURCHARGE, reduced),
                recomputed(ctx, NodeIds.TAX_CESS, reduced));
        Money inItsOwnYears = shares.stream().map(AdditionalSalaryShare::taxInItsOwnYear).reduce(Money.ZERO, Money::plus);
        Money excess = withIt.minus(without).minus(inItsOwnYears).floorAtZero();
        RuleVersion version = TemporallyApportionedCap.governingVersion(row, ctx.inputs().temporal());
        Optional<CapShape> shape = version.cap();
        if (!(shape.isPresent() && shape.get() instanceof PercentOfBase share)) {
            throw new IllegalStateException("Relief rule " + row.id() + " is not a percentage of the excess it relieves");
        }
        Money relief = TemporallyApportionedCap.apply(row, ctx.inputs().temporal(), CapContext.of(share.base(), excess)).value();
        return TraceLine.of(1, produces(), row.id(), StepKind.RELIEF, MoneyValue.of(additional), MoneyValue.of(relief),
                version.provenance());
    }

    private static NodeValue recomputed(NodeContext ctx, NodeId part, MoneyValue reducedIncome) {
        return ctx.recomputed(part, NodeIds.ROUND_TOTALINCOME, reducedIncome);
    }

    private static Money tax(NodeValue afterRebate, NodeValue surcharge, NodeValue cess) {
        return ((TaxByBasis) afterRebate).asMoney().plus(((MoneyValue) surcharge).amount()).plus(((MoneyValue) cess).amount());
    }
}
