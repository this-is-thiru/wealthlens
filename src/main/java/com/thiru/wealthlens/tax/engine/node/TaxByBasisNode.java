package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.pipeline.ComputationNode;
import com.thiru.wealthlens.tax.engine.pipeline.HeadsAfterSetOff;
import com.thiru.wealthlens.tax.engine.pipeline.IndexedGain;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.pipeline.SpecialRateId;
import com.thiru.wealthlens.tax.engine.pipeline.TaxByBasis;
import com.thiru.wealthlens.tax.engine.rules.cap.CapContext;
import com.thiru.wealthlens.tax.engine.rules.cap.CapResult;
import com.thiru.wealthlens.tax.engine.rules.cap.CapShape;
import com.thiru.wealthlens.tax.engine.rules.cap.SlabLadder;
import com.thiru.wealthlens.tax.engine.rules.condition.ConditionContext;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.definition.SpecialRateShortfallOrder;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.BaseId;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;
import com.thiru.wealthlens.tax.engine.trace.Notice;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceAnnotation;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Tax on the rounded total income, split by basis: the special-rate capital gains at their own rates, the rest through
 * the ladder the regime names ({@code DR 16} S2 step 5, D-071; S2 ss.196–198, 1961 ss.111A, 112, 112A; D-244).
 *
 * <p>The ladder is the regime's {@code rateTable}, not a rule fixed here, so a regime that
 * arrives as a pack row brings its own rates with no change to this class — unless a conditional
 * ladder, such as the First Schedule's for a resident of sixty or eighty, applies instead (D-072).
 *
 * <p>Each special-rate part {@code setoff} leaves is charged by its own row, and the ladder takes total income less
 * them (s.196(1)(ii), s.197(1)(a), s.198(2)(b)). Where {@code RATE-CG-SHORTFALL-ORDER} applies, the unused part
 * of the ladder's nil band first reduces the gains in that row's order (s.196(2), s.197(2),
 * s.198(3)). The figures are not rounded: rounding happens in exactly two places, neither of them a band
 * ({@code RATE-ROUND-003}).
 *
 * <p>Net agricultural income the person declares lifts the rate the rest is charged at, where a
 * {@code RS-RATE-AGRICULTURAL} row holds ({@link AgriculturalIntegration}; FA 2026 s.2(2), s.3(2); W-258).
 */
public final class TaxByBasisNode implements ComputationNode {

    /** The gain a special-rate row's rate is taken of. */
    static final BaseId SPECIAL_RATE_GAINS = new BaseId("SPECIAL_RATE_GAINS");

    /** The same gain with a qualifying cost indexed, which the cap on land or building compares a second rate against. */
    static final BaseId INDEXED_SPECIAL_RATE_GAINS = new BaseId("INDEXED_SPECIAL_RATE_GAINS");

    @Override
    public NodeId produces() {
        return NodeIds.TAX_BYBASIS;
    }

    @Override
    public Set<NodeId> requires() {
        return Set.of(NodeIds.ROUND_TOTALINCOME, NodeIds.SETOFF);
    }

    @Override
    public Set<RuleSetId> ruleSets() {
        return Set.of(RuleSetIds.RS_RATE_CG_SPECIAL, RuleSetIds.RS_RATE_SLAB, RuleSetIds.RS_RATE_CG_SHORTFALL_ORDER,
                DeclaredCapitalGainsParts.PARTS, RuleSetIds.RS_RATE_AGRICULTURAL);
    }

    @Override
    public NodeResult evaluate(NodeContext ctx) {
        Money totalIncome = ctx.get(NodeIds.ROUND_TOTALINCOME, MoneyValue.class).amount();
        HeadsAfterSetOff heads = ctx.get(NodeIds.SETOFF, HeadsAfterSetOff.class);
        Map<CapitalGainsPart, Money> gains = specialRateGains(ctx, heads,
                DeclaredCapitalGainsParts.of(ctx).parts());
        // The slab ladder: each regime's own, unless an age ladder replaces it — the rows' conditions say which (D-252)
        RuleRow row = ctx.ruleOf(RuleSetIds.RS_RATE_SLAB);
        RuleVersion version = TemporallyApportionedCap.governingVersion(row, ctx.inputs().temporal());
        Optional<CapShape> shape = version.cap();
        if (!(shape.isPresent() && shape.get() instanceof SlabLadder ladder)) {
            throw new IllegalStateException("Rate table " + row.id() + " for regime " + ctx.regime().code()
                    + " is " + shape.map(cap -> "a " + cap.shapeName()).orElse("not a ladder") + ", not a slab ladder");
        }
        Money atSpecialRates = gains.values().stream().reduce(Money.ZERO, Money::plus);
        Money atSlab = totalIncome.minus(atSpecialRates).floorAtZero();
        Optional<AgriculturalIntegration> integration = AgriculturalIntegration.of(ctx, ladder, atSlab);
        TaxByBasis value = TaxByBasis.atSlabRatesOnly(integration.map(AgriculturalIntegration::tax)
                .orElseGet(() -> ladder.apply(CapContext.of(ladder.base(), atSlab)).value()));
        List<TraceLine> lines = new ArrayList<>();
        lines.add(slabLine(row.id(), version, totalIncome, atSpecialRates, integration, value));
        integration.ifPresent(applied -> lines.add(applied.rebateLine(lines.size() + 1)));
        List<Notice> notices = Stream.of(AgriculturalIntegration.unanswered(ctx), GrossTotalIncomeNode.unanswered(ctx))
                .flatMap(Optional::stream).toList();
        List<TraceAnnotation> annotations = notices.isEmpty() ? List.of() : List.of(new TraceAnnotation(1, notices));
        Map<CapitalGainsPart, Money> charged = gains.isEmpty() ? gains
                : shiftShortfall(ctx, gains, nilBandCeiling(ladder).minus(atSlab), lines);
        for (Map.Entry<CapitalGainsPart, Money> part : charged.entrySet()) {
            RuleId rate = specialRate(ctx, part.getKey()).orElseThrow().id();
            value = value.plusSpecialRate(SpecialRateId.of(rate),
                    taxOnPart(ctx, rate, heads, part.getKey(), part.getValue(), lines));
        }
        return new NodeResult(value, lines, annotations);
    }

    /**
     * The slab ladder's line: on the aggregate income where net agricultural income lifts the rate (W-258), else on
     * total income less the special-rate gains, saying so where there are any.
     */
    private TraceLine slabLine(RuleId row, RuleVersion version, Money totalIncome, Money atSpecialRates,
            Optional<AgriculturalIntegration> integration, TaxByBasis value) {
        String lessSpecial = "total income " + totalIncome + " less the capital gains at special rates " + atSpecialRates;
        boolean special = atSpecialRates.isGreaterThan(Money.ZERO);
        if (integration.isPresent()) {
            AgriculturalIntegration applied = integration.get();
            return TraceLine.of(1, produces(), row, StepKind.TAX, MoneyValue.of(applied.aggregateIncome()),
                            MoneyValue.of(applied.aggregateTax()), version.provenance())
                    .withLimitedBy("income at slab rates " + applied.income() + (special ? " (" + lessSpecial + ")" : "")
                            + " plus net agricultural income " + applied.net())
                    .withReason(applied.aggregateReason());
        }
        TraceLine line = TraceLine.of(1, produces(), row, StepKind.TAX,
                MoneyValue.of(totalIncome.minus(atSpecialRates).floorAtZero()), value, version.provenance());
        if (!special) {
            return line;
        }
        return line.withLimitedBy(lessSpecial).withReason(new Reason(ReasonCodes.TAX_AT_SLAB_RATES_ON_REST, Map.of(
                "income", new ReasonFact.MoneyFact(totalIncome), "special", new ReasonFact.MoneyFact(atSpecialRates))));
    }

    /**
     * A part's tax at its special rate: the row applied to each land or building gain the cap reaches, with that gain
     * and its indexed measure as the two bases, and once more to the rest of the part with the rest as both — so the
     * cap is measured on the land gain alone (OQ-36 as re-decided, W-088g3 C1a, D-431). The shortfall the part gave up
     * comes off its land gains in proportion, and off their indexed measure by the same rupees (W-088g3 C3a). A line
     * per application; a part taxed in one keeps the single line it always had.
     */
    private static Money taxOnPart(NodeContext ctx, RuleId rate, HeadsAfterSetOff heads, CapitalGainsPart part,
            Money gain, List<TraceLine> lines) {
        List<IndexedGain> land = IndexedGain.lowered(heads.indexedGains(part), heads.capitalGains(part), gain);
        Money rest = gain.minus(IndexedGain.totalOf(land));
        boolean chargesRest = rest.isGreaterThan(Money.ZERO) || land.isEmpty();
        boolean alone = land.size() + (chargesRest ? 1 : 0) == 1;
        Money tax = Money.ZERO;
        for (int index = 0; index < land.size(); index++) {
            IndexedGain one = land.get(index);
            tax = tax.plus(applyRate(ctx, rate, part, alone ? part.toString()
                    : part + ", qualifying gain " + (index + 1) + " of " + land.size(), one.gain(), one.indexedGain(),
                    lines));
        }
        if (chargesRest) {
            tax = tax.plus(applyRate(ctx, rate, part, alone ? part.toString() : part + ", the rest", rest, rest, lines));
        }
        return tax;
    }

    /** One application of a special-rate row to a gain and its indexed measure, its line added. */
    private static Money applyRate(NodeContext ctx, RuleId rate, CapitalGainsPart part, String what, Money gain,
            Money indexedGain, List<TraceLine> lines) {
        RuleVersion rateVersion = TemporallyApportionedCap.governingVersion(ctx.rule(rate), ctx.inputs().temporal());
        CapResult cap = TemporallyApportionedCap.apply(ctx.rule(rate), ctx.inputs().temporal(),
                new CapContext(Map.of(SPECIAL_RATE_GAINS, gain, INDEXED_SPECIAL_RATE_GAINS, indexedGain)));
        lines.add(TraceLine.of(lines.size() + 1, NodeIds.TAX_BYBASIS, rate, StepKind.TAX, MoneyValue.of(gain),
                MoneyValue.of(cap.value()), rateVersion.provenance()).withLimitedBy(what + "; " + cap.limitedBy())
                .withReason(new Reason(ReasonCodes.CG_TAXED_AT_SPECIAL_RATE, Map.of("part", new ReasonFact.PartFact(part)))));
        return cap.value();
    }

    /**
     * The capital gains charged at special rates, which Chapter VIII may not reach (S2 s.196(4), s.197(5), s.198(6);
     * 1961 ss.111A(2), 112(2), 112A(5); D-244). The caller's node declares {@code RS-RATE-CG-SPECIAL}.
     */
    static Money atSpecialRates(NodeContext ctx, HeadsAfterSetOff heads) {
        return specialRateGains(ctx, heads, List.copyOf(heads.capitalGains().keySet())).values().stream()
                .reduce(Money.ZERO, Money::plus);
    }

    /** The parts holding a gain after set-off that a special-rate row charges, in the order of {@code parts}. */
    private static Map<CapitalGainsPart, Money> specialRateGains(NodeContext ctx, HeadsAfterSetOff heads,
            List<CapitalGainsPart> parts) {
        Map<CapitalGainsPart, Money> gains = new LinkedHashMap<>();
        for (CapitalGainsPart part : parts) {
            if (heads.capitalGains(part).isGreaterThan(Money.ZERO) && specialRate(ctx, part).isPresent()) {
                gains.put(part, heads.capitalGains(part));
            }
        }
        return gains;
    }

    /** Each special-rate row whose first band bears no tax, with that band and what the parts it charges have left of it (W-967). */
    public static List<UntaxedBand> untaxedBands(NodeContext ctx, HeadsAfterSetOff heads) {
        List<UntaxedBand> untaxed = new ArrayList<>();
        for (RuleId rate : ctx.pack().ruleSet(RuleSetIds.RS_RATE_CG_SPECIAL).members()) {
            RuleVersion version = TemporallyApportionedCap.governingVersion(ctx.rule(rate), ctx.inputs().temporal());
            if (!(version.cap().orElse(null) instanceof SlabLadder ladder) || ladder.bands().getFirst().rate().compareTo(Rate.ZERO) != 0) {
                continue;
            }
            Money gain = specialRateGains(ctx, heads, List.copyOf(heads.capitalGains().keySet())).entrySet().stream()
                    .filter(part -> specialRate(ctx, part.getKey()).orElseThrow().id().equals(rate)).map(Map.Entry::getValue)
                    .reduce(Money.ZERO, Money::plus);
            ladder.bands().getFirst().upperInclusive()
                    .ifPresent(limit -> untaxed.add(new UntaxedBand(rate, limit, limit.minus(gain).floorAtZero())));
        }
        return untaxed;
    }

    /** A row's first band, bearing no tax, and what is left of it. */
    public record UntaxedBand(RuleId rate, Money limit, Money left) {
    }

    /** The row charging a part at a special rate, as the rows' conditions say; none for a part taxed at slab rates. */
    static Optional<RuleRow> specialRate(NodeContext ctx, CapitalGainsPart part) {
        return ctx.optionalRuleOf(RuleSetIds.RS_RATE_CG_SPECIAL, ItemFacts.of(CapitalGainsPart.FACT, part.value()));
    }

    /**
     * The shortfall of the rest of total income below the maximum amount not chargeable, taken off the parts in the
     * order and for the taxpayers specified by {@code RATE-CG-SHORTFALL-ORDER}. A measure line records each reduction.
     */
    private static Map<CapitalGainsPart, Money> shiftShortfall(NodeContext ctx, Map<CapitalGainsPart, Money> gains,
            Money shortfall, List<TraceLine> lines) {
        if (!shortfall.isGreaterThan(Money.ZERO)) {
            return gains;
        }
        RuleRow orderRow = ctx.ruleOf(RuleSetIds.RS_RATE_CG_SHORTFALL_ORDER);
        RuleVersion version = TemporallyApportionedCap.governingVersion(orderRow, ctx.inputs().temporal());
        ConditionContext facts = ctx.conditions();
        if (!version.conditions().stream().allMatch(condition -> condition.holds(facts))) {
            return gains;
        }
        SpecialRateShortfallOrder order = RuleDefinitions.require(version.definition(), SpecialRateShortfallOrder.class,
                orderRow.id());
        Map<CapitalGainsPart, Money> charged = new LinkedHashMap<>(gains);
        Money left = shortfall;
        for (CapitalGainsPart part : order.parts()) {
            Money gain = charged.getOrDefault(part, Money.ZERO);
            Money taken = Money.min(gain, left);
            if (taken.isGreaterThan(Money.ZERO)) {
                charged.put(part, gain.minus(taken));
                lines.add(TraceLine.of(lines.size() + 1, NodeIds.TAX_BYBASIS, orderRow.id(), StepKind.MEASURE,
                                MoneyValue.of(gain), MoneyValue.of(gain.minus(taken)), version.provenance())
                        .withLimitedBy(part + " less " + taken + ": income at slab rates leaves " + shortfall
                                + " of the basic exemption unused, taken in the order " + order.parts())
                        .withReason(new Reason(ReasonCodes.CG_SHORTFALL_TAKEN_FROM_PART, Map.of(
                                "part", new ReasonFact.PartFact(part), "taken", new ReasonFact.MoneyFact(taken),
                                "shortfall", new ReasonFact.MoneyFact(shortfall)))));
                left = left.minus(taken);
            }
        }
        return charged;
    }

    /** The maximum amount not chargeable to income-tax: the top of the ladder's nil-rate bands, nil if it has none. */
    private static Money nilBandCeiling(SlabLadder ladder) {
        Money ceiling = Money.ZERO;
        for (SlabLadder.Band band : ladder.bands()) {
            Optional<Money> upper = band.upperInclusive();
            if (band.rate().compareTo(Rate.ZERO) != 0 || upper.isEmpty()) {
                break;
            }
            ceiling = upper.get();
        }
        return ceiling;
    }

}
