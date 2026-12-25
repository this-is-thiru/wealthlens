package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.pipeline.BucketOutcome;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.cap.LeastOf;
import com.thiru.wealthlens.tax.engine.rules.cap.PercentOfBase;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.definition.IndexByYear;
import com.thiru.wealthlens.tax.engine.rules.definition.IndexedCost;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.BaseId;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The gain of a capital-gains bucket recomputed with its cost lifted by the Cost Inflation Index: as the gain itself,
 * where a row of {@code RS-CG-INDEXED-GAIN} says so (1961 s.48 second proviso; W-640, D-1612), and as the second measure
 * the cap on the tax on land or building compares against (1961 s.112(1)(a) second proviso; 2025 s.197(3); W-088g,
 * D-426).
 *
 * <p>Whether a bucket has the second measure at all is {@code RS-CG-INDEXED-COST}'s: its row states the asset kind, the
 * acquisition date, who the gain belongs to and the year indexation starts from at the latest, so no legal boundary is
 * written here. A bucket no row meets has none — which is what keeps a non-resident's land, and land acquired on or
 * after 23-7-2024, at the single 12.5 per cent of {@code RATE-CG-LONG-OTHER}.
 *
 * <p>The divisor is the later of the year the asset was acquired and the row's floor year (2025 s.72(8)(b)-(c); 1961
 * s.48 Explanation (iii)) — for an asset whose previous owner stands for its seller, the previous owner's year, since the
 * Acts count that owner's holding as the seller's (D-1216 C4a; {@link CapitalGainsPreviousOwner}), while the row is
 * still asked about the seller's own date (C5a); the table it divides by is {@code RATE-CG-COST-INFLATION-INDEX}'s, a capital-gains-only
 * table so that widening the shared one cannot lift {@link PerquisiteNode}'s refusal of a year before it (D-115,
 * D-424 C2a).
 *
 * <p>The cost lifted is the cost of acquisition the gain was measured with — the price and every charge
 * {@code RS-CG-CHARGE} classes as cost of acquisition (D-434 C1a), or the fair market value taken in their place (W-088g8): a
 * charge deducted at face value beside an indexed price would measure the cap on too large a gain, and so charge too much
 * tax.
 *
 * <p>The facts handed to the second measure's row are the asset kind and the two dates alone, because those are the facts the
 * row may name: {@link ItemFacts} throws on a fact the item does not carry, so a row that came to read the term would
 * refuse the computation rather than silently find no measure.
 */
final class CapitalGainsIndexation {

    static final RuleSetId QUALIFIER = RuleSetIds.RS_CG_INDEXED_COST;

    static final RuleSetId GAIN = RuleSetIds.RS_CG_INDEXED_GAIN;

    private static final RuleSetId INDEX = RuleSetIds.RS_RATE_CG_COST_INFLATION_INDEX;

    private static final ItemFactId ASSET = new ItemFactId("capitalgains.asset");

    private static final ItemFactId ACQUIRED_ON = new ItemFactId("capitalgains.acquired.on");

    private static final ItemFactId TRANSFERRED_ON = new ItemFactId("capitalgains.transferred.on");

    private CapitalGainsIndexation() {
    }

    /** A bucket's two costs indexed, and its gain measured with them, before any exemption. */
    record Indexed(Money costOfAcquisition, Money costOfImprovement, Money gain) {

        /**
         * The working of the cap as Schedule CG B1 states it, at the two rates the part's own row compares; empty for a part no
         * such row charges, as a short-term gain at slab rates.
         */
        Optional<BucketOutcome.IndexedMeasure> measureOf(NodeContext ctx, CapitalGainsPart part, Money chargeable, Money exempt) {
            Optional<Rate> indexedRate = limbRateOf(ctx, part, TaxByBasisNode.INDEXED_SPECIAL_RATE_GAINS);
            Money after = gain.floorAtZero().minus(exempt).floorAtZero();
            return limbRateOf(ctx, part, TaxByBasisNode.SPECIAL_RATE_GAINS).flatMap(rate -> indexedRate.map(
                    second -> new BucketOutcome.IndexedMeasure(costOfAcquisition, costOfImprovement, after,
                            rate.of(chargeable.floorAtZero()), second.of(after))));
        }
    }

    /** The rate the part's row, where it takes the least of several, applies to {@code base}. */
    static Optional<Rate> limbRateOf(NodeContext ctx, CapitalGainsPart part, BaseId base) {
        return TaxByBasisNode.specialRate(ctx, part)
                .flatMap(row -> TemporallyApportionedCap.governingVersion(row, ctx.inputs().temporal()).cap())
                .filter(LeastOf.class::isInstance).map(LeastOf.class::cast).stream()
                .flatMap(cap -> cap.limbs().stream()).map(LeastOf.Limb::shape)
                .filter(PercentOfBase.class::isInstance).map(PercentOfBase.class::cast)
                .filter(limb -> limb.base().equals(base))
                .map(PercentOfBase::percent).findFirst();
    }

    /**
     * The bucket's costs and gain with its cost indexed, a measure line naming the row, both years and the indexed cost; empty
     * where no row of {@link #QUALIFIER} meets the bucket.
     */
    static Optional<Indexed> indexedOf(NodeContext ctx, CapitalGainsInput.Bucket bucket, CapitalGainsCharges.Gain measured,
            List<TraceLine> lines) {
        Optional<RuleRow> qualifying = ctx.optionalRuleOf(QUALIFIER, factsOf(bucket, bucket.facts().acquiredOn()));
        if (qualifying.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(indexedBy(ctx, qualifying.get(), bucket, measured, lines));
    }

    /** Whether the year holds a row that measures any gain with its indexed cost, so the facts it reads are needed. */
    static boolean isGainIndexedInTheYear(NodeContext ctx) {
        return !ctx.pack().ruleSet(GAIN).members().isEmpty();
    }

    /**
     * The gain with its costs indexed where the row of {@link #GAIN} the facts meet says so, else as it was. The indexed cost
     * takes the cost's place with no floor, so one above the consideration leaves a loss (D-1612 C1a).
     */
    static CapitalGainsCharges.Gain appliedTo(NodeContext ctx, CapitalGainsInput.Bucket bucket, ItemFacts facts,
            CapitalGainsCharges.Gain measured, List<TraceLine> lines) {
        Optional<RuleRow> row = ctx.optionalRuleOf(GAIN, facts);
        if (row.isEmpty()) {
            return measured;
        }
        Indexed indexed = indexedBy(ctx, row.get(), bucket, measured, lines);
        return new CapitalGainsCharges.Gain(indexed.gain(), measured.netConsideration(), measured.value(),
                indexed.costOfAcquisition(), CapitalGainsImprovement.indexed(measured.improvements(), index(ctx),
                        TaxYearId.containing(bucket.facts().transferredOn())));
    }

    private static Indexed indexedBy(NodeContext ctx, RuleRow row, CapitalGainsInput.Bucket bucket,
            CapitalGainsCharges.Gain measured, List<TraceLine> lines) {
        TaxYearId floor = RuleDefinitions.require(TemporallyApportionedCap.governingVersion(row, ctx.inputs().temporal())
                .definition(), IndexedCost.class, row.id()).floorYear();
        IndexByYear index = index(ctx);
        TaxYearId saleYear = TaxYearId.containing(bucket.facts().transferredOn());
        TaxYearId acquiredYear = TaxYearId.containing(CapitalGainsPreviousOwner.heldSince(ctx, bucket));
        TaxYearId divisorYear = acquiredYear.startYear() >= floor.startYear() ? acquiredYear : floor;
        Money gain = measured.gain();
        Money cost = measured.costOfAcquisition();
        Money indexedCost = cost.scaledBy(index.of(saleYear), index.of(divisorYear));
        Money improvementCost = CapitalGainsImprovement.costOf(measured.improvements());
        Money indexedImprovementCost = CapitalGainsImprovement.indexedCostOf(measured.improvements(), index, saleYear);
        Money indexedGain = gain.plus(cost).plus(improvementCost).minus(indexedCost).minus(indexedImprovementCost);
        lines.add(ctx.traceLine(lines.size() + 1, row.id(), StepKind.MEASURE, gain, indexedGain)
                .withLimitedBy("the cost " + cost + " indexed by the index for " + saleYear.label() + " ("
                        + index.of(saleYear) + ") over that for " + divisorYear.label() + " (" + index.of(divisorYear)
                        + "): " + indexedCost + improvementsOf(measured, improvementCost, indexedImprovementCost))
                .withReason(new Reason(ReasonCodes.CG_COST_INDEXED, Map.of("cost", new ReasonFact.MoneyFact(cost),
                        "from", new ReasonFact.TaxYearFact(divisorYear), "to", new ReasonFact.TaxYearFact(saleYear),
                        "indexed", new ReasonFact.MoneyFact(indexedCost)))));
        return new Indexed(indexedCost, indexedImprovementCost, indexedGain);
    }

    /** The cost of improvement and its indexed cost, each improvement from its own year; nothing where there is none. */
    private static String improvementsOf(CapitalGainsCharges.Gain measured, Money cost, Money indexed) {
        return measured.improvements().isEmpty() ? ""
                : "; the cost of improvement " + cost + ", each indexed from the year it was made: " + indexed;
    }

    static IndexByYear index(NodeContext ctx) {
        RuleRow row = ctx.ruleOf(INDEX);
        return RuleDefinitions.require(TemporallyApportionedCap.governingVersion(row, ctx.inputs().temporal())
                .definition(), IndexByYear.class, row.id());
    }

    /** Whether a row of {@link #QUALIFIER} would offer the indexed limb to the bucket were it acquired on {@code acquiredOn}. */
    static boolean isOfferedFor(NodeContext ctx, CapitalGainsInput.Bucket bucket, LocalDate acquiredOn) {
        return ctx.optionalRuleOf(QUALIFIER, factsOf(bucket, acquiredOn)).isPresent();
    }

    private static ItemFacts factsOf(CapitalGainsInput.Bucket bucket, LocalDate acquiredOn) {
        return new ItemFacts(Map.of(ASSET, bucket.facts().assetKind()), Map.of(), Map.of(ACQUIRED_ON, acquiredOn,
                TRANSFERRED_ON, bucket.facts().transferredOn()));
    }
}
