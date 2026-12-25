package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.pipeline.ComputationNode;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.pipeline.SpecialRateId;
import com.thiru.wealthlens.tax.engine.pipeline.TaxByBasis;
import com.thiru.wealthlens.tax.engine.rules.condition.Condition;
import com.thiru.wealthlens.tax.engine.rules.condition.ConditionContext;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.rules.relief.ReliefContext;
import com.thiru.wealthlens.tax.engine.rules.relief.ReliefResult;
import com.thiru.wealthlens.tax.engine.rules.relief.RuleRelief;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Tax after the rebates, each taken from its own pack row and only in the regime that row names
 * ({@code DR 06} G3.1, D-074, W-089e).
 *
 * <p>A rebate its row limits to slab-rate tax (2025 s.156(3) / 1961 s.87A second proviso) is
 * computed on the whole tax and held to {@link TaxByBasis#atSlabRates}, so ₹12,00,000 that is mostly
 * capital gains keeps its special-rate tax ({@code DR 13} T13-1). A rebate not so limited (2025
 * s.156(1) / 1961 s.87A main limb) excludes only the special-rate rules its row names (2025
 * s.198(7) / 1961 s.112A(6)) and comes off slab-rate tax first, then non-excluded special-rate tax.
 *
 * <p>Every rebate row that applies in the running regime leaves a line, a nil one included, with its
 * reason in {@link TraceLine#limitedBy} — an unavailable relief is explained, never absent (P5). A
 * row for another regime leaves no line: s.156(2) does not exist for the First Schedule's rates
 * ({@code DR 08} T1-O2).
 */
public final class RebateNode implements ComputationNode {

    @Override
    public NodeId produces() {
        return NodeIds.TAX_AFTERREBATE;
    }

    /** The total income as well as the tax, because every rebate's ceiling is a total-income test. */
    @Override
    public Set<NodeId> requires() {
        return Set.of(NodeIds.TAX_BYBASIS, NodeIds.ROUND_TOTALINCOME);
    }

    @Override
    public Set<RuleSetId> ruleSets() {
        return Set.of(RuleSetIds.RS_REBATE);
    }

    @Override
    public NodeResult evaluate(NodeContext ctx) {
        Money totalIncome = ctx.get(NodeIds.ROUND_TOTALINCOME, MoneyValue.class).amount();
        TaxByBasis tax = ctx.get(NodeIds.TAX_BYBASIS, TaxByBasis.class);
        ConditionContext conditions = ctx.conditions();

        List<TraceLine> lines = new ArrayList<>();
        Money remainingSlab = tax.atSlabRates();
        Map<SpecialRateId, Money> remainingSpecial = new LinkedHashMap<>(tax.atSpecialRates());
        // In the set's order: the default regime's two, then the First Schedule's (D-252)
        for (RuleRow row : ctx.rulesOf(RuleSetIds.RS_REBATE)) {
            RuleId id = row.id();
            RuleVersion version = row.versionAt(ctx.inputs().temporal());
            if (!ctx.inRegime(id, version).applies()) {
                continue;
            }
            ReliefResult granted = grant(id, version, totalIncome, tax, conditions);
            if (granted.amount().isGreaterThan(Money.ZERO)) {
                RuleRelief relief = version.relief().orElseThrow();
                remainingSlab = deduct(ctx, relief, granted.amount(), remainingSlab, remainingSpecial);
            }
            lines.add(TraceLine.of(lines.size() + 1, produces(), id, StepKind.RELIEF,
                            MoneyValue.of(tax.asMoney()), MoneyValue.of(granted.amount()), version.provenance())
                    .withLimitedBy(granted.limitedBy()).withReason(granted.reason()));
        }
        return new NodeResult(new TaxByBasis(remainingSlab, remainingSpecial), lines);
    }

    private static Money deduct(
            NodeContext ctx,
            RuleRelief relief,
            Money amount,
            Money remainingSlab,
            Map<SpecialRateId, Money> remainingSpecial) {
        if (relief.limitedToSlabRateTax()) {
            if (amount.isGreaterThan(remainingSlab)) {
                throw new IllegalStateException("Rebates of " + amount + " under regime " + ctx.regime().code()
                        + " exceed the tax at slab rates " + remainingSlab + "; the pack's rebate rows overlap");
            }
            return remainingSlab.minus(amount);
        }
        Set<SpecialRateId> excluded = relief.excludedSpecialRates().stream()
                .map(SpecialRateId::of).collect(Collectors.toSet());
        Money takeFromSlab = Money.min(amount, remainingSlab);
        Money nextSlab = remainingSlab.minus(takeFromSlab);
        Money left = amount.minus(takeFromSlab);
        for (Map.Entry<SpecialRateId, Money> entry : remainingSpecial.entrySet()) {
            if (!left.isGreaterThan(Money.ZERO)) {
                break;
            }
            if (excluded.contains(entry.getKey())) {
                continue;
            }
            Money take = Money.min(left, entry.getValue());
            entry.setValue(entry.getValue().minus(take));
            left = left.minus(take);
        }
        if (left.isGreaterThan(Money.ZERO)) {
            throw new IllegalStateException("Rebates of " + amount + " under regime " + ctx.regime().code()
                    + " exceed the eligible tax; the pack's rebate rows overlap");
        }
        return nextSlab;
    }

    private static ReliefResult grant(
            RuleId id, RuleVersion version, Money totalIncome, TaxByBasis tax, ConditionContext conditions) {
        Optional<Condition> unmet = version.conditions().stream()
                .filter(condition -> !condition.holds(conditions))
                .findFirst();
        if (unmet.isPresent()) {
            return new ReliefResult(Money.ZERO, "not met: " + unmet.get().describe(),
                    new Reason(ReasonCodes.RELIEF_CONDITION_NOT_MET, Map.of()));
        }
        RuleRelief relief = version.relief().orElseThrow(() -> new IllegalStateException(
                "Rebate rule " + id + " carries no relief"));
        if (relief.limitedToSlabRateTax()) {
            ReliefResult onTheTax = relief.shape().apply(new ReliefContext(totalIncome, tax.asMoney(), Optional.empty()));
            return onTheTax.amount().isGreaterThan(tax.atSlabRates())
                    ? new ReliefResult(tax.atSlabRates(), "limited to the tax at slab rates, " + tax.atSlabRates(),
                            new Reason(ReasonCodes.REBATE_LIMITED_TO_SLAB_TAX,
                                    Map.of("tax", new ReasonFact.MoneyFact(tax.atSlabRates()))))
                    : onTheTax;
        }
        Money excludedTax = relief.excludedSpecialRates().stream()
                .map(rule -> tax.at(SpecialRateId.of(rule)))
                .reduce(Money.ZERO, Money::plus);
        Money eligibleTax = tax.asMoney().minus(excludedTax);
        ReliefResult onEligible = relief.shape().apply(new ReliefContext(totalIncome, eligibleTax, Optional.empty()));
        if (excludedTax.isGreaterThan(Money.ZERO)) {
            ReliefResult onWhole = relief.shape().apply(new ReliefContext(totalIncome, tax.asMoney(), Optional.empty()));
            if (onEligible.amount().compareTo(onWhole.amount()) < 0) {
                return new ReliefResult(onEligible.amount(),
                        "excluding special-rate tax of " + excludedTax + "; eligible tax is " + eligibleTax,
                        new Reason(ReasonCodes.REBATE_EXCLUDES_SPECIAL_RATE_TAX, Map.of(
                                "eligible", new ReasonFact.MoneyFact(eligibleTax),
                                "excluded", new ReasonFact.MoneyFact(excludedTax))));
            }
        }
        return onEligible;
    }
}
