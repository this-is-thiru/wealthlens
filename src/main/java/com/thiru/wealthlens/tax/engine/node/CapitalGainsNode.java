package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.DateBound;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Term;
import com.thiru.wealthlens.tax.engine.pipeline.BucketOutcome;
import com.thiru.wealthlens.tax.engine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.tax.engine.pipeline.ComputationNode;
import com.thiru.wealthlens.tax.engine.pipeline.IndexedGain;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.BucketPart;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsAbsorptionOrder;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.definition.ChargeDeductionLimb;
import com.thiru.wealthlens.tax.engine.rules.definition.LegalReview;
import com.thiru.wealthlens.tax.engine.rules.definition.NotModelledProvision;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.ReasonCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;
import com.thiru.wealthlens.tax.engine.trace.Notice;
import com.thiru.wealthlens.tax.engine.trace.Severity;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceAnnotation;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Income under "Capital gains", part by part, after the head's own losses (S2 s.108(2); 1961 s.70(2), (3); D-243).
 *
 * <p>Each bucket's gain is its consideration less its cost less the charges {@link CapitalGainsCharges}' rows deduct
 * (2025 s.72; 1961 s.48; W-162a), and so much of a long-term gain as the taxpayer put into a residential house is
 * taken out of it before the part is chosen ({@link ReinvestmentExemption}; 2025 s.86; 1961 s.54F; W-088i). Each bucket of {@link CapitalGainsInput} belongs to the {@link CapitalGainsPart} the row of {@code RS-CG-PART} its
 * facts meet names (D-289), its STT read through {@link CapitalGainsStt} (D-298): which gains a special rate charges is the rule data's, and a bucket no row covers is refused
 * rather than charged with total income; whether the head takes a bucket at all is {@link CapitalGainsScope}'s rows'
 * (W-160a). A
 * part whose buckets net to a loss contributes that loss, of the term {@code CG-PARTS} declares for the part: a
 * long-term loss is set off only against the parts that row lets it reach, a short-term loss against any part (D-309). The long-term loss goes first, because it can use fewer parts; each loss
 * takes the parts in {@code SETOFF-WITHIN-CAPITAL-GAINS}'s declared order, which neither Act prescribes (OQ-32), and
 * every set-off line names it. What no part absorbs is shown and stays in the head — a capital-gains loss is not set
 * off against another head (S2 s.109(2); 1961 s.71(3)); it is carried forward (S2 s.111; 1961 s.74; D-247), unless the
 * return is late ({@link LossOfTheYear}; W-630).
 *
 * <p>Each part's gain is carried twice: as it is, and with the cost of the buckets {@code RS-CG-INDEXED-COST} qualifies
 * lifted by the Cost Inflation Index (W-088g, D-426). The second measure is what {@code RATE-CG-LONG-OTHER}'s cap
 * uses for the indexed limb of the comparison. Where a row of {@code RS-CG-INDEXED-GAIN} meets a bucket, its gain is
 * itself measured with the indexed cost, before any exemption (1961 s.48 second proviso; W-640, D-1612).
 */
public final class CapitalGainsNode implements ComputationNode {

    /** The provisions not modelled yet that a bucket's notice names (W-088g4). */
    private static final RuleSetId NOT_MODELLED = RuleSetIds.RS_CG_NOT_MODELLED;

    private static final RuleSetId ROW = RuleSetIds.RS_SETOFF_WITHIN_CAPITAL_GAINS;

    private static final RuleSetId PARTS = RuleSetIds.RS_CG_PART;

    private static final ItemFactId TERM = new ItemFactId("capitalgains.term");

    private static final ItemFactId ASSET = new ItemFactId("capitalgains.asset");

    private static final ItemFactId STT_ON_ACQUISITION = new ItemFactId("capitalgains.stt.acquisition");

    private static final ItemFactId STT_ON_TRANSFER = new ItemFactId("capitalgains.stt.transfer");

    private static final ItemFactId ACQUISITION = new ItemFactId("capitalgains.acquisition");

    private static final ItemFactId PREVIOUS_ACQUISITION = new ItemFactId("capitalgains.previous.acquisition");

    private static final ItemFactId CORPORATE_ACTION = new ItemFactId("capitalgains.corporate.action");

    private static final ItemFactId ACQUIRED_ON = new ItemFactId("capitalgains.acquired.on");

    private static final ItemFactId TRANSFERRED_ON = new ItemFactId("capitalgains.transferred.on");

    private static final RuleSetId GIFT_TRANSFER = RuleSetIds.RS_CG_GIFT_TRANSFER;

    @Override
    public NodeId produces() {
        return NodeIds.CAPITALGAINS_INCOME;
    }

    @Override
    public Set<NodeId> requires() {
        return Set.of();
    }

    @Override
    public Set<RuleSetId> ruleSets() {
        return Set.of(ROW, RuleSetIds.RS_SETOFF_CARRIED_CAPITAL_GAINS, PARTS, RuleSetIds.RS_RATE_CG_SPECIAL, DeclaredCapitalGainsParts.PARTS, CapitalGainsStt.CHARGEABILITY,
                CapitalGainsTerm.HOLDING_PERIOD, CapitalGainsScope.NOT_COMPUTED, CapitalGainsScope.ELSEWHERE, CapitalGainsScope.NOT_TRANSFER, CapitalGainsScope.EXEMPT_INCOME,
                CapitalGainsCharges.DEDUCTIONS, CapitalGainsIndexation.QUALIFIER, CapitalGainsIndexation.GAIN,
                RuleSetIds.RS_RATE_CG_COST_INFLATION_INDEX, ReinvestmentExemption.EXEMPTION, ReinvestmentChargeBack.CHARGE_BACK,
                NOT_MODELLED, CapitalGainsFullValue.DEEMING, RuleSetIds.RS_CG_BUYBACK, CapitalGainsImprovement.COUNTING, CapitalGainsCostOfAcquisition.OPTION,
                CapitalGainsPreviousOwner.STANDING, CapitalGainsPreviousOwner.VALUE,
                CapitalGainsTaxedOnReceipt.RECEIPT, CapitalGainsLiquidationValue.DISTRIBUTION,
                CapitalGainsGrandfathering.COST, GIFT_TRANSFER,
                // Read beside this node, over the outcomes it decided: CapitalGainsTaxByDate (W-639)
                RuleSetIds.RS_RATE_CG_BY_TRANSFER_DATE);
    }

    @Override
    public NodeResult evaluate(NodeContext ctx) {
        GoverningRow row = GoverningRow.of(ctx, ROW);
        CapitalGainsAbsorptionOrder order = RuleDefinitions.require(row.version().definition(), CapitalGainsAbsorptionOrder.class, row.id());
        Map<CapitalGainsPart, Money> net = new HashMap<>();
        Map<CapitalGainsPart, Money> gaining = new HashMap<>();
        Map<CapitalGainsPart, List<IndexedGain>> qualifying = new HashMap<>();
        List<TraceLine> lines = new ArrayList<>();
        List<TraceAnnotation> annotations = new ArrayList<>();
        List<BucketOutcome> outcomes = new ArrayList<>();
        List<CapitalGainsInput.Bucket> outcomeBuckets = new ArrayList<>();
        List<ReinvestmentExemption.BucketGain> taken = takenBuckets(ctx, lines, annotations, outcomes, outcomeBuckets);
        Map<CapitalGainsInput.Bucket, Placed> placedBuckets = new IdentityHashMap<>();
        List<ReinvestmentExemption.Chargeable> chargeableGains = ReinvestmentExemption.chargeableGainsOf(ctx, taken, lines);
        for (int position = 0; position < taken.size(); position++) {
            ReinvestmentExemption.BucketGain entry = taken.get(position);
            ReinvestmentExemption.Chargeable exempted = chargeableGains.get(position);
            Money chargeable = exempted.gain();
            CapitalGainsPart part = partOf(ctx, entry.bucket(), chargeable, entry.term(),
                    CapitalGainsStt.of(ctx, entry.bucket(), chargeable, entry.term(), lines));
            net.merge(part, chargeable, Money::plus);
            Optional<CapitalGainsIndexation.Indexed> measured = CapitalGainsIndexation.indexedOf(ctx, entry.bucket(), entry.gain(), lines);
            placedBuckets.put(entry.bucket(), Placed.of(ctx, part, exempted, measured));
            if (chargeable.isGreaterThan(Money.ZERO)) {
                gaining.merge(part, chargeable, Money::plus);
                measured.map(costs -> exempted.indexedAfter(costs.gain()))
                        .ifPresent(measure -> qualifying.computeIfAbsent(part, held -> new ArrayList<>())
                                .add(new IndexedGain(chargeable, measureOf(ctx, row.id(), part, measure, lines))));
            }
        }
        ReinvestmentChargeBack.addTo(ctx, net, gaining, lines);
        DeclaredCapitalGainsParts declared = DeclaredCapitalGainsParts.of(ctx);
        Map<CapitalGainsPart, Money> available = new HashMap<>();
        Map<CapitalGainsPart, List<IndexedGain>> indexed = new HashMap<>();
        Money longTermLoss = Money.ZERO;
        Money shortTermLoss = Money.ZERO;
        for (CapitalGainsPart part : order.parts()) {
            Money amount = net.getOrDefault(part, Money.ZERO);
            if (amount.isLessThan(Money.ZERO)) {
                Money loss = Money.ZERO.minus(amount);
                lines.add(ctx.traceLine(lines.size() + 1, row.id(), StepKind.MEASURE, amount, Money.ZERO)
                        .withLimitedBy(part + ": a loss").withReason(ofPart(ReasonCodes.CG_PART_LOSS, part)));
                boolean longTerm = declared.collectsLongTerm(part);
                longTermLoss = longTerm ? longTermLoss.plus(loss) : longTermLoss;
                shortTermLoss = longTerm ? shortTermLoss : shortTermLoss.plus(loss);
            } else if (amount.isGreaterThan(Money.ZERO)) {
                declared.requireDeclared(part);
                lines.add(ctx.traceLine(lines.size() + 1, row.id(), StepKind.INCOME, amount, amount)
                        .withLimitedBy(part.toString()).withReason(ofPart(ReasonCodes.CG_PART_GAIN, part)));
                available.put(part, amount);
                if (qualifying.containsKey(part)) {
                    indexed.put(part, IndexedGain.lowered(qualifying.get(part), gaining.get(part), amount));
                }
            }
        }
        CapitalGainsAbsorption parts = new CapitalGainsAbsorption(order, available, indexed);
        Money longTermLeft = setOff(ctx, parts, longTermLoss, true, declared, lines);
        Money shortTermLeft = setOff(ctx, parts, shortTermLoss, false, declared, lines);
        return new NodeResult(new CapitalGainsHead(available, indexed, shortTermLeft, longTermLeft,
                withParts(outcomes, outcomeBuckets, placedBuckets)), lines, annotations);
    }

    /** A qualifying gain's indexed measure, nil rather than negative — a measure a cost that rose has already emptied. */
    private static Money measureOf(NodeContext ctx, RuleId row, CapitalGainsPart part, Money measure,
            List<TraceLine> lines) {
        if (!measure.isLessThan(Money.ZERO)) {
            return measure;
        }
        String indexedRate = CapitalGainsIndexation.limbRateOf(ctx, part, TaxByBasisNode.INDEXED_SPECIAL_RATE_GAINS)
                .map(rate -> " at " + rate.asPercentLabel()).orElse("");
        lines.add(ctx.traceLine(lines.size() + 1, row, StepKind.MEASURE, measure, Money.ZERO)
                .withLimitedBy(part + ": indexed cost above the consideration, so the indexed measure"
                        + indexedRate + " is nil").withReason(ofPart(ReasonCodes.CG_INDEXED_MEASURE_NIL, part)));
        return Money.ZERO;
    }

    /**
     * The parts absorb up to {@code loss}, in order — for a long-term loss only those {@code declared} lets it reach
     * (S2 s.108(2)(b)). Returns what is left, which is shown.
     */
    private static Money setOff(NodeContext ctx, CapitalGainsAbsorption parts, Money loss, boolean longTerm,
            DeclaredCapitalGainsParts declared, List<TraceLine> lines) {
        RuleId row = ctx.ruleIdOf(ROW);
        String which = longTerm ? "long-term" : "short-term";
        Predicate<CapitalGainsPart> reaches = longTerm ? declared::canAbsorbLongTermLoss : part -> true;
        Money remaining = loss.minus(parts.absorb(loss, reaches, lines, (sequence, part, gain, taken) -> ctx
                .traceLine(sequence, row, StepKind.SET_OFF, gain, taken).withLimitedBy(which + " loss against " + part
                        + "; order " + parts.order().parts()
                        + ", the declared default: neither Act prescribes one (OQ-32)")
                .withReason(ofPart(longTerm ? ReasonCodes.CG_LONG_TERM_LOSS_SET_OFF_AGAINST_PART
                        : ReasonCodes.CG_SHORT_TERM_LOSS_SET_OFF_AGAINST_PART, part))));
        if (remaining.isGreaterThan(Money.ZERO)) {
            lines.add(LossOfTheYear.lapsed(ctx, RuleSetIds.RS_SETOFF_CARRIED_CAPITAL_GAINS, remaining, lines.size() + 1)
                    .orElseGet(() -> ctx.traceLine(lines.size() + 1, row, StepKind.MEASURE, loss, remaining).withLimitedBy(which
                            + " loss not set off, and not against another head (S2 s.109(2); 1961 s.71(3)); carried forward"
                            + " (S2 s.111(1); 1961 s.74(1))").withReason(new Reason(longTerm
                            ? ReasonCodes.CG_LONG_TERM_LOSS_CARRIED_FORWARD : ReasonCodes.CG_SHORT_TERM_LOSS_CARRIED_FORWARD,
                            Map.of()))));
        }
        return remaining;
    }

    /** A reason whose one fact is the part the line is for (W-327d2, D-688). */
    private static Reason ofPart(ReasonCode code, CapitalGainsPart part) {
        return new Reason(code, Map.of("part", new ReasonFact.PartFact(part)));
    }

    /**
     * Each bucket the head takes, with its gain and its term — all of them before any is exempted, because a house claim
     * is measured over every bucket of its transfer together ({@link ReinvestmentExemption}; W-088i5) — and on each
     * bucket's term line, a notice for every provision not modelled that reaches it.
     */
    private static List<ReinvestmentExemption.BucketGain> takenBuckets(NodeContext ctx, List<TraceLine> lines,
            List<TraceAnnotation> annotations, List<BucketOutcome> outcomes, List<CapitalGainsInput.Bucket> outcomeBuckets) {
        refuseTaxableGifts(ctx);
        List<ReinvestmentExemption.BucketGain> taken = new ArrayList<>();
        List<CapitalGainsInput.Bucket> buckets = ctx.inputs().capitalGains().buckets();
        for (int position = 0; position < buckets.size(); position++) {
            if (ctx.incomeProjection().excludedCapitalGains().contains(position)) {
                continue;
            }
            CapitalGainsInput.Bucket bucket = buckets.get(position);
            CapitalGainsCharges.Gain gain = CapitalGainsCharges.gainOf(ctx, bucket, lines);
            Optional<RuleId> leftOutBy = CapitalGainsScope.leftOutBy(ctx, bucket, gain.gain(), lines);
            outcomeBuckets.add(bucket);
            if (leftOutBy.isPresent()) {
                outcomes.add(outcome(ctx, bucket, gain, Optional.empty(), leftOutBy, Optional.empty()));
            } else {
                BucketOutcome.TermDecision decision = CapitalGainsGrandfathering.offerTerm(ctx, position,
                        grandfatheringFacts(bucket, Term.LONG_TERM), gain.gain(), lines)
                        .orElseGet(() -> CapitalGainsTerm.of(ctx, bucket, gain.gain(), lines));
                requireBoundedDateDecided(ctx, bucket.facts(), decision);
                Term term = decision.term();
                ItemFacts facts = grandfatheringFacts(bucket, term);
                CapitalGainsCharges.Gain adjusted = CapitalGainsGrandfathering.apply(ctx, position, facts,
                        () -> partOf(ctx, bucket, gain.gain(), term,
                                CapitalGainsStt.of(ctx, bucket, gain.gain(), term, new ArrayList<>())), gain, lines);
                CapitalGainsCharges.Gain indexed = indexed(ctx, bucket, term, adjusted, lines);
                outcomes.add(outcome(ctx, bucket, indexed, Optional.of(decision), Optional.empty(),
                        indexed == adjusted ? Optional.empty() : Optional.of(adjusted.gain())));
                taken.add(new ReinvestmentExemption.BucketGain(bucket, indexed, term));
                noticesOf(ctx, bucket).ifPresent(notices ->
                        annotations.add(new TraceAnnotation(lines.getLast().sequence(), notices)));
            }
        }
        return taken;
    }

    /** The bucket's gain measured with its indexed cost where the year's rows say so; the part tells a s.112A gain apart. */
    private static CapitalGainsCharges.Gain indexed(NodeContext ctx, CapitalGainsInput.Bucket bucket, Term term,
            CapitalGainsCharges.Gain gain, List<TraceLine> lines) {
        if (!CapitalGainsIndexation.isGainIndexedInTheYear(ctx)) {
            return gain;
        }
        CapitalGainsPart part = partOf(ctx, bucket, gain.gain(), term,
                CapitalGainsStt.of(ctx, bucket, gain.gain(), term, new ArrayList<>()));
        ItemFacts facts = new ItemFacts(Map.of(TERM, term.name(), ASSET, bucket.facts().assetKind(),
                CapitalGainsPart.FACT, part.value()), Map.of(), Map.of(TRANSFERRED_ON, bucket.facts().transferredOn()));
        return CapitalGainsIndexation.appliedTo(ctx, bucket, facts, gain, lines);
    }

    private static ItemFacts grandfatheringFacts(CapitalGainsInput.Bucket bucket, Term term) {
        return new ItemFacts(Map.of(TERM, term.name(), ASSET, bucket.facts().assetKind()),
                Map.of(), Map.of(ACQUIRED_ON, bucket.facts().acquiredOn()));
    }

    /**
     * A bucket dated {@code ON_OR_BEFORE X} computes at {@code X} only when no active pack rule's acquisition-date
     * threshold {@code T} sits on or before {@code X} and its term is already decided at {@code X} (W-597 C2/C3, D-1432).
     */
    private static void requireBoundedDateDecided(NodeContext ctx, BucketFacts facts, BucketOutcome.TermDecision decision) {
        if (facts.acquiredOnBound() != DateBound.ON_OR_BEFORE) {
            return;
        }
        if (decision.term() != Term.LONG_TERM && decision.months().isPresent()) {
            throw new IllegalArgumentException("The " + facts.assetKind() + " sale on " + facts.transferredOn()
                    + " acquired on or before " + facts.acquiredOn()
                    + " is not decided: whether it was held more than " + decision.months().get()
                    + " months changes its term — state the exact acquisition date");
        }
        LocalDate bound = facts.acquiredOn();
        ctx.declaredRuleVersions().stream()
                .flatMap(version -> version.conditions().stream())
                .flatMap(condition -> condition.datesBefore(ACQUIRED_ON).stream())
                .filter(threshold -> !threshold.isAfter(bound))
                .max(Comparator.naturalOrder())
                .ifPresent(latest -> {
                    throw new IllegalArgumentException("The " + facts.assetKind() + " sale on " + facts.transferredOn()
                            + " acquired on or before " + bound
                            + " is not decided: whether it was acquired before " + latest
                            + " changes its computation — state the exact date, or a bound before " + latest);
                });
    }

    /** A bucket's outcome before its part is known; {@link #withParts} adds it (W-093a, D-658). */
    private static BucketOutcome outcome(NodeContext ctx, CapitalGainsInput.Bucket bucket, CapitalGainsCharges.Gain gain,
            Optional<BucketOutcome.TermDecision> term, Optional<RuleId> leftOutBy, Optional<Money> gainBeforeIndexing) {
        return new BucketOutcome(bucket.facts(), gain.gain(), CapitalGainsCharges.outcomesOf(ctx, bucket), term, leftOutBy,
                gain.fullValue(),
                gain.costOfAcquisition(),
                CapitalGainsImprovement.costOf(gain.improvements()),
                CapitalGainsCharges.chargesUnder(ctx, bucket, ChargeDeductionLimb.TRANSFER_EXPENDITURE), Optional.empty(),
                new BucketOutcome.SaleValue(bucket.consideration(), gain.value().stampDutyValue()), Money.ZERO, Optional.empty(),
                gainBeforeIndexing, Optional.empty());
    }

    /** Where a taken bucket's gain went, how much of it a reinvestment exempted, and the working of the cap on its tax. */
    private record Placed(CapitalGainsPart part, Money exemption, Optional<BucketOutcome.IndexedMeasure> indexed,
            Optional<Money> gainOnceIndexed) {

        static Placed of(NodeContext ctx, CapitalGainsPart part, ReinvestmentExemption.Chargeable exempted,
                Optional<CapitalGainsIndexation.Indexed> measured) {
            return new Placed(part, exempted.exempt(),
                    measured.flatMap(costs -> costs.measureOf(ctx, part, exempted.gain(), exempted.exempt())),
                    measured.map(CapitalGainsIndexation.Indexed::gain));
        }
    }

    /** Each outcome with the part its bucket's gain went to and what was exempted, where it was taken. */
    private static List<BucketOutcome> withParts(List<BucketOutcome> outcomes, List<CapitalGainsInput.Bucket> buckets,
            Map<CapitalGainsInput.Bucket, Placed> taken) {
        List<BucketOutcome> placed = new ArrayList<>();
        for (int i = 0; i < outcomes.size(); i++) {
            BucketOutcome outcome = outcomes.get(i);
            Optional<Placed> place = Optional.ofNullable(taken.get(buckets.get(i)));
            placed.add(new BucketOutcome(outcome.facts(), outcome.gain(), outcome.charges(), outcome.term(),
                    outcome.leftOutBy(), outcome.consideration(), outcome.costOfAcquisition(), outcome.costOfImprovement(),
                    outcome.transferExpenditure(), place.map(Placed::part), outcome.saleValue(),
                    place.map(Placed::exemption).orElse(Money.ZERO), place.flatMap(Placed::indexed),
                    outcome.gainBeforeIndexing(), place.flatMap(Placed::gainOnceIndexed)));
        }
        return placed;
    }

    /**
     * The notices for the provisions {@code RS-CG-NOT-MODELLED}'s rows say reach the bucket (W-088g4, D-432): one that
     * could raise the tax makes the figure provisional ({@link Severity#ACTION_REQUIRED}); one that could only lower it
     * leaves the figure standing as the most it can be ({@link Severity#ATTENTION}). None where no row reaches it.
     */
    private static Optional<List<Notice>> noticesOf(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        Map<ItemFactId, String> codes = new HashMap<>();
        codes.put(ASSET, bucket.facts().assetKind());
        codes.put(DisposalActionFacts.ACTION, DisposalActionFacts.actionOf(bucket.facts()));
        codes.put(ACQUISITION, bucket.facts().acquisitionMode());
        bucket.facts().corporateAction().ifPresent(action -> codes.put(CORPORATE_ACTION, action));
        ItemFacts facts = new ItemFacts(codes, CapitalGainsTerm.countsOf(bucket.facts()),
                Map.of(ACQUIRED_ON, bucket.facts().acquiredOn()));
        List<Notice> notices = new ArrayList<>();
        CapitalGainsFullValue.missingValueOf(ctx, bucket).ifPresent(notices::add);
        CapitalGainsFullValue.refusedAgreementOf(ctx, bucket).ifPresent(notices::add);
        CapitalGainsCostOfAcquisition.noticeOf(ctx, bucket).ifPresent(notices::add);
        CapitalGainsPreviousOwner.noticeOf(ctx, bucket).ifPresent(notices::add);
        CapitalGainsPreviousOwner.valueNoticeOf(ctx, bucket).ifPresent(notices::add);
        CapitalGainsTaxedOnReceipt.noticeOf(ctx, bucket).ifPresent(notices::add);
        for (RuleRow row : ctx.rulesOf(NOT_MODELLED)) {
            if (RowReach.holdsFor(ctx, row, facts)) {
                RuleVersion version = TemporallyApportionedCap.governingVersion(row, ctx.inputs().temporal());
                if (version.definition().orElseThrow() instanceof LegalReview review) {
                    notices.add(Notice.about(Severity.ACTION_REQUIRED, "Legal review required: " + review.message(), row.id()));
                    continue;
                }
                NotModelledProvision provision = RuleDefinitions.require(version.definition(),
                        NotModelledProvision.class, row.id());
                boolean mayRaise = provision.effect() == NotModelledProvision.TaxEffect.MAY_RAISE;
                notices.add(Notice.about(mayRaise ? Severity.ACTION_REQUIRED : Severity.ATTENTION,
                        "Not applied yet: " + provision.subject() + " (2025 " + version.provision2025().reference()
                                + "; 1961 " + version.provision1961().reference() + "). "
                                + (mayRaise ? "Applying it can raise the tax on this sale, so the figure is provisional"
                                        + " until it is checked."
                                        : "Applying it can only lower the tax on this sale, so the figure is the most it"
                                                + " can be."),
                        row.id()));
            }
        }
        return notices.isEmpty() ? Optional.empty() : Optional.of(notices);
    }

    /**
     * The part the one row of {@code RS-CG-PART} the bucket's facts meet names (D-289).
     *
     * @throws IllegalArgumentException if no row covers the bucket — its facts are named, so the gap can be read
     */
    private static CapitalGainsPart partOf(NodeContext ctx, CapitalGainsInput.Bucket bucket, Money gain, Term term,
            CapitalGainsStt.Sides stt) {
        return ctx.optionalRuleOf(PARTS, factsOf(bucket, term, stt))
                .map(row -> RuleDefinitions.require(TemporallyApportionedCap.governingVersion(row,
                        ctx.inputs().temporal()).definition(), BucketPart.class, row.id()).part())
                .orElseThrow(() -> new IllegalArgumentException(unplacedMessage(ctx, bucket, gain, term, stt)));
    }

    private static String unplacedMessage(NodeContext ctx, CapitalGainsInput.Bucket bucket, Money gain, Term term,
            CapitalGainsStt.Sides stt) {
        String base = "Capital gains of " + gain + " ("
                + term + ", " + bucket.facts() + ", STT as read " + stt + ") fall in no row of "
                + PARTS + " for "
                + ctx.pack().taxYear().label() + ", so no provision is known to charge them";
        if ("UNSTATED".equals(bucket.facts().previousOwnerAcquisition())) {
            return base + "; state previousOwnerAcquisition so the previous owner's acquisition route is known";
        }
        return base;
    }

    /**
     * The bucket's facts as the rows test them, its acquisition date among them; the corporate action only where the lot
     * came from one.
     */
    private static ItemFacts factsOf(CapitalGainsInput.Bucket bucket, Term term, CapitalGainsStt.Sides stt) {
        BucketFacts facts = bucket.facts();
        Map<ItemFactId, String> codes = new HashMap<>();
        codes.put(TERM, term.name());
        codes.put(ASSET, facts.assetKind());
        codes.put(DisposalActionFacts.ACTION, DisposalActionFacts.actionOf(bucket.facts()));
        codes.put(STT_ON_ACQUISITION, stt.acquisition());
        codes.put(STT_ON_TRANSFER, stt.transfer());
        codes.put(ACQUISITION, facts.acquisitionMode());
        codes.put(PREVIOUS_ACQUISITION, facts.previousOwnerAcquisition());
        facts.corporateAction().ifPresent(action -> codes.put(CORPORATE_ACTION, action));
        return new ItemFacts(codes, CapitalGainsTerm.countsOf(facts), Map.of(ACQUIRED_ON, facts.acquiredOn()));
    }

    /** Evaluates {@code RS-CG-GIFT-TRANSFER} for each gift made in the year, refusing any gift a row reaches (W-581). */
    private static void refuseTaxableGifts(NodeContext ctx) {
        for (CapitalGainsInput.GiftMade gift : ctx.inputs().capitalGains().giftsMade()) {
            ItemFacts item = new ItemFacts(
                    Map.of(ASSET, gift.assetKind(), ACQUISITION, gift.acquisitionMode()),
                    Map.of(),
                    Map.of(TRANSFERRED_ON, gift.givenOn()));
            if (ctx.optionalRuleOf(GIFT_TRANSFER, item).isPresent()) {
                throw new IllegalArgumentException("The gift of " + formatQuantity(gift.quantity()) + " "
                        + gift.assetKind() + " acquired as " + gift.acquisitionMode() + " on " + gift.givenOn()
                        + " is a transfer under this year's law; its gain is not computed yet");
            }
        }
    }

    private static String formatQuantity(double quantity) {
        long whole = Math.round(quantity);
        return Math.abs(quantity - whole) < 1e-9 ? Long.toString(whole) : Double.toString(quantity);
    }
}
