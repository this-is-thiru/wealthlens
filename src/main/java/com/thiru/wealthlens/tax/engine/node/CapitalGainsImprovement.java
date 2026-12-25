package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.CostOfImprovement;
import com.thiru.wealthlens.tax.engine.rules.definition.IndexByYear;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A capital-gains bucket's cost of improvement (2025 s.72(1)(b), s.90(1)(b); 1961 s.48(ii), s.55(1)(b)(2); W-088g7): the
 * improvements entered for it that {@code RS-CG-IMPROVEMENT}'s row counts, each with a measure line, and their indexed
 * cost for the cap's measure, each lifted from its own year (2025 s.72(8)(c); 1961 s.48 Explanation (iv)).
 *
 * <p>Which buckets the row reaches and the date spending counts from are the row's, so no asset kind or date is written
 * here. Only a land or building sale carries improvements, so one that reaches a bucket no row meets is a broken
 * invariant and is refused, never silently left out.
 */
final class CapitalGainsImprovement {

    static final RuleSetId COUNTING = RuleSetIds.RS_CG_IMPROVEMENT;

    private static final ItemFactId ASSET = new ItemFactId("capitalgains.asset");

    private CapitalGainsImprovement() {
    }

    /** The bucket's improvements the row counts, a measure line for each entered one added to {@code lines}. */
    static List<CapitalGainsInput.Improvement> takenOf(NodeContext ctx, CapitalGainsInput.Bucket bucket,
            List<TraceLine> lines) {
        List<CapitalGainsInput.Improvement> entered = enteredOf(ctx, bucket);
        if (entered.isEmpty()) {
            return List.of();
        }
        Optional<RuleRow> reaching = ctx.optionalRuleOf(COUNTING, new ItemFacts(Map.of(ASSET, bucket.facts().assetKind()),
                Map.of(), Map.of()));
        if (reaching.isEmpty()) {
            throw new IllegalStateException("A " + bucket.facts().assetKind() + " bucket carries "
                    + entered.size() + " improvement(s) but no row of " + COUNTING + " reaches it");
        }
        RuleRow row = reaching.get();
        CostOfImprovement counting = RuleDefinitions.require(TemporallyApportionedCap.governingVersion(row,
                ctx.inputs().temporal()).definition(), CostOfImprovement.class, row.id());
        List<CapitalGainsInput.Improvement> taken = new ArrayList<>();
        for (CapitalGainsInput.Improvement improvement : entered) {
            boolean counts = counting.counts(improvement.improvedOn());
            lines.add(ctx.traceLine(lines.size() + 1, row.id(), StepKind.MEASURE, improvement.cost(),
                            counts ? improvement.cost() : Money.ZERO)
                    .withLimitedBy("improvement of " + improvement.cost() + " on " + improvement.improvedOn()
                            + (counts ? " deducted" : " not deducted: made before " + counting.floorDate()))
                    .withReason(reasonOf(improvement, counts, counting)));
            if (counts) {
                taken.add(improvement);
            }
        }
        return List.copyOf(taken);
    }

    /**
     * The improvements entered for the bucket: the previous owner's first, where they stand for the seller, since the cost
     * of improvement is the one "incurred or borne by the previous owner or the assessee" (2025 s.73(1) Table Sl. 1; 1961
     * s.49(1); W-226), then the seller's own.
     */
    private static List<CapitalGainsInput.Improvement> enteredOf(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        List<CapitalGainsInput.Improvement> entered = new ArrayList<>(CapitalGainsPreviousOwner.standingOf(ctx, bucket)
                .map(CapitalGainsInput.PreviousOwner::improvements).orElse(List.of()));
        entered.addAll(bucket.improvements());
        return entered;
    }

    /** The taken improvements' cost added together. */
    static Money costOf(List<CapitalGainsInput.Improvement> taken) {
        return taken.stream().map(CapitalGainsInput.Improvement::cost).reduce(Money.ZERO, Money::plus);
    }

    /** Each taken improvement's cost indexed from the year it was made to {@code saleYear}, added together. */
    static Money indexedCostOf(List<CapitalGainsInput.Improvement> taken, IndexByYear index, TaxYearId saleYear) {
        return costOf(indexed(taken, index, saleYear));
    }

    /** The taken improvements, each at its cost indexed from the year it was made to {@code saleYear}. */
    static List<CapitalGainsInput.Improvement> indexed(List<CapitalGainsInput.Improvement> taken, IndexByYear index,
            TaxYearId saleYear) {
        return taken.stream()
                .map(improvement -> new CapitalGainsInput.Improvement(improvement.improvedOn(), improvement.cost()
                        .scaledBy(index.of(saleYear), index.of(TaxYearId.containing(improvement.improvedOn())))))
                .toList();
    }

    private static Reason reasonOf(CapitalGainsInput.Improvement improvement, boolean counts, CostOfImprovement counting) {
        ReasonFact cost = new ReasonFact.MoneyFact(improvement.cost());
        ReasonFact on = new ReasonFact.DateFact(improvement.improvedOn());
        return counts ? new Reason(ReasonCodes.CG_IMPROVEMENT_TAKEN, Map.of("cost", cost, "on", on))
                : new Reason(ReasonCodes.CG_IMPROVEMENT_BEFORE_FLOOR, Map.of("cost", cost, "on", on, "floor",
                        new ReasonFact.DateFact(counting.floorDate())));
    }
}
