package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.AgniveerCorpusFund;
import com.thiru.wealthlens.tax.engine.input.EmployerFundContribution;
import com.thiru.wealthlens.tax.engine.pipeline.ComponentSet;
import com.thiru.wealthlens.tax.engine.pipeline.ComputationNode;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.HeadTotal;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.ReasonCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Gross salary: what "salary includes" (S2 s.16; 1961 s.17(1)) adds up to for this taxpayer ({@code DR 06}
 * G1.1 step 2, D-091).
 *
 * <p>The row states the definition — the total of one head — and the registry decides which components are
 * under that head and which of them are salary (D-089, D-093), so this node adds the partition's lines that
 * feed the definition and names neither a head nor a component itself. Perquisites — "salary" includes them (S2
 * s.16(e); 1961 s.17(1)(iv)) — are valued by {@code salary.perquisites} and added on a line of their own (D-111);
 * employer-contribution charges beyond their limit (D-126) are added on a line of their own too, and so are the
 * employer's pension-scheme contribution and the Government's Agniveer Corpus Fund contribution, which "salary"
 * includes (S2 s.16(k), (l); 1961 s.17(1)(viii), (ix); D-140).
 */
public final class GrossSalaryNode implements ComputationNode {

    /** The fund an employer contribution went to — what {@code SAL-INCLUDES-PENSION-CONTRIBUTION} reads (W-156e, D-350). */
    private static final ItemFactId EMPLOYER_FUND = new ItemFactId("employer.fund");

    @Override
    public NodeId produces() {
        return NodeIds.SALARY_GROSS;
    }

    @Override
    public Set<NodeId> requires() {
        return Set.of(NodeIds.INPUTS_COMPONENTS, NodeIds.SALARY_PERQUISITES, NodeIds.EMPLOYER_CONTRIB_CHARGES);
    }

    @Override
    public Set<RuleSetId> ruleSets() {
        return Set.of(RuleSetIds.RS_SAL_SALARY_INCLUDES, RuleSetIds.RS_SAL_INCLUDES_PENSION_CONTRIBUTION);
    }

    @Override
    public NodeResult evaluate(NodeContext ctx) {
        ComponentSet components = ctx.get(NodeIds.INPUTS_COMPONENTS, ComponentSet.class);
        RuleRow includes = ctx.ruleOf(RuleSetIds.RS_SAL_SALARY_INCLUDES);
        RuleVersion version = includes.versionAt(ctx.inputs().temporal());
        HeadTotal total = salaryIncludes(ctx, version);
        HeadTotalLines counted = HeadTotalLines.of(ctx, components, total, includes.id());
        Money pay = counted.total();
        TraceLine payLine = TraceLine.of(1, produces(), includes.id(), StepKind.INCOME,
                counted.asComponentSet(total), MoneyValue.of(pay), version.provenance());
        List<TraceLine> lines = new ArrayList<>(List.of(payLine));
        Money gross = pay
                .plus(added(lines, includes, version, ctx.get(NodeIds.SALARY_PERQUISITES, MoneyValue.class).asMoney(),
                        "perquisites, valued in salary.perquisites", ReasonCodes.SALARY_INCLUDES_PERQUISITES))
                .plus(added(lines, includes, version, ctx.get(NodeIds.EMPLOYER_CONTRIB_CHARGES, MoneyValue.class).asMoney(),
                        "employer retirement contributions beyond the limit, in employer.contrib.charges",
                        ReasonCodes.SALARY_INCLUDES_EMPLOYER_EXCESS))
                .plus(added(lines, includes, version, pensionContributions(ctx),
                        "the employer's contribution to the employee's pension-scheme account",
                        ReasonCodes.SALARY_INCLUDES_PENSION_CONTRIBUTION))
                .plus(added(lines, includes, version, ctx.inputs().entered().agniveerCorpusFund()
                                .map(AgniveerCorpusFund::governmentContribution).orElse(Money.ZERO),
                        "the Central Government's contribution to the Agniveer Corpus Fund account",
                        ReasonCodes.SALARY_INCLUDES_AGNIVEER));
        return new NodeResult(MoneyValue.of(gross), lines);
    }

    /**
     * An amount salary includes, on a line of its own where it is not nil; the amount added. {@code what} is the audit
     * text and {@code part} the same as a reason the content words (W-327b1, D-681).
     */
    private static Money added(List<TraceLine> lines, RuleRow includes, RuleVersion version, Money amount, String what,
            ReasonCode part) {
        if (!amount.isGreaterThan(Money.ZERO)) {
            return Money.ZERO;
        }
        lines.add(TraceLine.of(lines.size() + 1, NodeIds.SALARY_GROSS, includes.id(), StepKind.INCOME,
                        MoneyValue.of(amount), MoneyValue.of(amount), version.provenance())
                .withLimitedBy(what)
                .withReason(new Reason(part, Map.of())));
        return amount;
    }

    /**
     * The employers' contributions to the employee's pension-scheme account — salary (S2 s.16(k); 1961 s.17(1)(viii)):
     * those {@code SAL-INCLUDES-PENSION-CONTRIBUTION} reaches by their fund (W-156e, D-350).
     */
    private static Money pensionContributions(NodeContext ctx) {
        RuleRow pension = ctx.ruleOf(RuleSetIds.RS_SAL_INCLUDES_PENSION_CONTRIBUTION);
        return ctx.inputs().entered().employerContributions().stream()
                .filter(contribution -> RowReach.holdsFor(ctx, pension,
                        ItemFacts.of(EMPLOYER_FUND, contribution.fund().name())))
                .map(EmployerFundContribution::amount)
                .reduce(Money.ZERO, Money::plus);
    }

    /**
     * The pay under the head, perquisites apart: the lines {@code SAL-SALARY-INCLUDES} totals. Read also by the
     * specified-employee measure, which is salary "by way of monetary payment" (D-113). The caller declares
     * {@code inputs.components} and the rule.
     */
    static Money pay(NodeContext ctx) {
        RuleVersion version = ctx.ruleOf(RuleSetIds.RS_SAL_SALARY_INCLUDES).versionAt(ctx.inputs().temporal());
        return HeadTotalLines.of(ctx, ctx.get(NodeIds.INPUTS_COMPONENTS, ComponentSet.class),
                salaryIncludes(ctx, version), ctx.ruleIdOf(RuleSetIds.RS_SAL_SALARY_INCLUDES)).total();
    }

    private static HeadTotal salaryIncludes(NodeContext ctx, RuleVersion version) {
        if (!ctx.inRegime(ctx.ruleIdOf(RuleSetIds.RS_SAL_SALARY_INCLUDES), version).applies()) {
            throw new IllegalStateException(ctx.ruleIdOf(RuleSetIds.RS_SAL_SALARY_INCLUDES) + " does not apply in regime "
                    + ctx.regime().code() + "; salary is defined in every regime, so the row is wrong");
        }
        return RuleDefinitions.require(version.definition(), HeadTotal.class, ctx.ruleIdOf(RuleSetIds.RS_SAL_SALARY_INCLUDES));
    }
}
