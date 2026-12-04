package com.thiru.wealthlens.taxengine.node;

import com.thiru.wealthlens.taxengine.input.CapitalGainsInput;
import com.thiru.wealthlens.taxengine.input.CapitalGainsInput.Term;
import com.thiru.wealthlens.taxengine.input.HouseReinvestment;
import com.thiru.wealthlens.taxengine.pipeline.NodeContext;
import com.thiru.wealthlens.taxengine.rules.condition.ItemFacts;
import com.thiru.wealthlens.taxengine.rules.definition.ExemptReinvestment;
import com.thiru.wealthlens.taxengine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.taxengine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.taxengine.rules.id.ItemFactId;
import com.thiru.wealthlens.taxengine.rules.id.RuleSetId;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxengine.rules.pack.RuleRow;
import com.thiru.wealthlens.taxengine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.taxengine.rules.reason.Reason;
import com.thiru.wealthlens.taxengine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.taxengine.rules.reason.ReasonFact;
import com.thiru.wealthlens.taxengine.trace.StepKind;
import com.thiru.wealthlens.taxengine.trace.TraceLine;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The part of a long-term capital gain that putting it into a residential house takes out of the charge (2025 s.86;
 * 1961 s.54F; D-248, W-088i).
 *
 * <p>Whether the exemption reaches a bucket at all is {@code RS-CG-EXEMPTION}'s: its row states the term, the asset
 * kinds it serves, the person types and the bar — how many other residential houses the taxpayer may own on the
 * transfer date, and how many may be bought or built around it. The periods within which the new house must be bought
 * or built, and the cap on its cost, are the row's definition's, so no legal period or boundary is written here.
 *
 * <p>A claim names the transfer it answers by its date, and reaches every bucket of that date a row reaches.
 * {@code portfolio} splits one sale into a bucket per lot key, so those buckets are measured together — their gains
 * and net considerations summed, the cap and the proportion applied once — and the exempt amount is shared back to the
 * buckets with a gain in proportion to that gain, the last taking the remainder. A losing bucket of the sale lowers the
 * gain measured and is never written down itself. The figure is then the same however the sale was split, and the new
 * house's cost is counted once (W-088i5, D-430). A second claim on one date is refused rather than one of them chosen.
 *
 * <p>The exemption removes the same statutory proportion from both the unindexed gain and any indexed measure
 * (2025 s.86(1)(i)–(ii) / 1961 s.54F(1)(a)–(b) with s.197(3) / s.112(1)(a) second proviso; W-088i6): the whole
 * gain where the new house's cost is at least the net consideration, otherwise in the proportion that cost bears
 * to the net consideration, the net consideration being the consideration less the transfer expenditure the charge
 * rows deduct (s.86(10); s.54F Explanation; OQ-38's reading, approved with W-088i).
 */
final class ReinvestmentExemption {

    static final RuleSetId EXEMPTION = RuleSetIds.RS_CG_EXEMPTION;

    private static final ItemFactId TERM = new ItemFactId("capitalgains.term");

    private static final ItemFactId ASSET = new ItemFactId("capitalgains.asset");

    private static final ItemFactId OTHER_HOUSES_OWNED =
            new ItemFactId("capitalgains.reinvestment.other.houses.owned");

    private static final ItemFactId OTHER_HOUSES_ACQUIRED =
            new ItemFactId("capitalgains.reinvestment.other.houses.acquired");

    private ReinvestmentExemption() {
    }

    /**
     * A bucket the head takes, with what the exemption is measured from: its gain and net consideration, and the term
     * the rows decided for it.
     */
    record BucketGain(CapitalGainsInput.Bucket bucket, CapitalGainsCharges.Gain gain, Term term) {
    }

    /**
     * A bucket's chargeable gain after the exemption, together with how the same statutory proportion applies to its
     * indexed measure (2025 s.86(1)(i)–(ii) / 1961 s.54F(1)(a)–(b) with s.197(3) / s.112(1)(a) second proviso;
     * W-088i6).
     */
    record Chargeable(
            Money gain,
            Money before,
            Money exempt,
            boolean whole,
            Optional<Money> cappedCost,
            Optional<Money> netConsideration,
            int transferSize) {

        static Chargeable unchanged(Money gain) {
            return new Chargeable(gain, gain, Money.ZERO, false, Optional.empty(), Optional.empty(), 0);
        }

        Money indexedAfter(Money indexedBefore) {
            if (!exempt.isGreaterThan(Money.ZERO) || !indexedBefore.isGreaterThan(Money.ZERO)) {
                return indexedBefore;
            }
            if (whole) {
                return Money.ZERO;
            }
            Money indexedExempt = transferSize == 1 && cappedCost.isPresent() && netConsideration.isPresent()
                    ? indexedBefore.scaledBy(cappedCost.get(), netConsideration.get())
                    : indexedBefore.scaledBy(exempt, before);
            return indexedBefore.minus(indexedExempt);
        }
    }

    /**
     * Each bucket's gain after the exemption, in the order given: an {@code EXEMPTION} line for each bucket with a gain
     * that a claim's row reached; the gain unchanged where no row does, or where no reinvestment names the transfer.
     *
     * @throws IllegalArgumentException where two entered reinvestments name one transfer
     */
    static List<Chargeable> chargeableGainsOf(NodeContext ctx, List<BucketGain> buckets, List<TraceLine> lines) {
        List<Chargeable> chargeable = new ArrayList<>(
                buckets.stream().map(bucket -> Chargeable.unchanged(bucket.gain().gain())).toList());
        Set<LocalDate> transfers = new LinkedHashSet<>();
        buckets.forEach(bucket -> transfers.add(bucket.bucket().facts().transferredOn()));
        for (LocalDate transfer : transfers) {
            claimOn(ctx, transfer).ifPresent(claim -> exempt(ctx, claim, reached(ctx, buckets, claim), buckets,
                    chargeable, lines));
        }
        return List.copyOf(chargeable);
    }

    /** The reinvestment the taxpayer entered for the transfer on {@code transferDate}; two on one date are refused. */
    private static Optional<HouseReinvestment> claimOn(NodeContext ctx, LocalDate transferDate) {
        List<HouseReinvestment> matching = ctx.inputs().entered().houseReinvestments().stream()
                .filter(claim -> claim.transferDate().equals(transferDate))
                .toList();
        if (matching.size() > 1) {
            throw new IllegalArgumentException(matching.size() + " reinvestments name the transfer of " + transferDate
                    + ", so which answers this bucket cannot be told: " + matching);
        }
        return matching.stream().findFirst();
    }

    /** The positions of the buckets of the claim's transfer that a row reaches, each with the row that reached it. */
    private static Map<Integer, RuleRow> reached(NodeContext ctx, List<BucketGain> buckets, HouseReinvestment claim) {
        Map<Integer, RuleRow> reached = new LinkedHashMap<>();
        for (int position = 0; position < buckets.size(); position++) {
            BucketGain bucket = buckets.get(position);
            if (bucket.bucket().facts().transferredOn().equals(claim.transferDate())) {
                int at = position;
                ctx.optionalRuleOf(EXEMPTION, factsOf(bucket.bucket(), bucket.term(), claim))
                        .ifPresent(row -> reached.put(at, row));
            }
        }
        return reached;
    }

    /** The claim measured once over the buckets it reached, the exempt amount shared to those with a gain. */
    private static void exempt(NodeContext ctx, HouseReinvestment claim, Map<Integer, RuleRow> reached,
            List<BucketGain> buckets, List<Chargeable> chargeable, List<TraceLine> lines) {
        if (reached.isEmpty()) {
            return;
        }
        RuleRow first = reached.values().iterator().next();
        ExemptReinvestment definition = RuleDefinitions.require(TemporallyApportionedCap.governingVersion(first,
                ctx.inputs().temporal()).definition(), ExemptReinvestment.class, first.id());
        Measure measure = Measure.of(reached.keySet(), buckets);
        Optional<String> outside = outsideWindow(definition, claim);
        Money exempt = outside.isPresent() || !measure.hasGain() ? Money.ZERO
                : exemptGain(definition, claim, measure.gain(), measure.netConsideration());
        Money cappedCost = Money.min(claim.newAssetCost(), definition.newAssetCostCap());
        boolean whole = exempt.isGreaterThan(Money.ZERO) && !cappedCost.isLessThan(measure.netConsideration());
        String reason = outside.orElseGet(() -> reasonOf(definition, claim, measure));
        Reason why = whyOf(definition, claim, measure, outside.isPresent());
        Money shared = Money.ZERO;
        for (int index = 0; index < measure.gainers().size(); index++) {
            int position = measure.gainers().get(index);
            Money before = buckets.get(position).gain().gain();
            Money share = index == measure.gainers().size() - 1 ? exempt.minus(shared)
                    : exempt.scaledBy(before, measure.gainOfGainers());
            shared = shared.plus(share);
            chargeable.set(position, new Chargeable(before.minus(share), before, share, whole,
                    Optional.of(cappedCost), Optional.of(measure.netConsideration()), measure.size()));
            lines.add(ctx.traceLine(lines.size() + 1, reached.get(position).id(), StepKind.EXEMPTION, before,
                    before.minus(share)).withLimitedBy(reason).withReason(why));
        }
    }

    /** Why the line reads as it does, where the house is inside the window. */
    private static String reasonOf(ExemptReinvestment definition, HouseReinvestment claim, Measure measure) {
        String buckets = "the " + measure.size() + " buckets transferred on " + claim.transferDate();
        if (!measure.hasGain()) {
            return buckets + " show no gain together (" + measure.gain() + "), so nothing is exempt";
        }
        String basis = basisOf(definition, claim, measure.netConsideration());
        return measure.size() == 1 ? basis : basis + "; measured with " + buckets + ": gain " + measure.gain()
                + " against the net consideration " + measure.netConsideration();
    }

    /**
     * The buckets one claim reached, taken as one sale: their gain and net consideration summed, and the buckets with a
     * gain, in order, with the sum of their gains — the base the exempt amount is shared on.
     */
    private record Measure(int size, Money gain, Money netConsideration, List<Integer> gainers, Money gainOfGainers) {

        static Measure of(Set<Integer> positions, List<BucketGain> buckets) {
            Money gain = Money.ZERO;
            Money netConsideration = Money.ZERO;
            Money gainOfGainers = Money.ZERO;
            List<Integer> gainers = new ArrayList<>();
            for (int position : positions) {
                CapitalGainsCharges.Gain measured = buckets.get(position).gain();
                gain = gain.plus(measured.gain());
                netConsideration = netConsideration.plus(measured.netConsideration());
                if (measured.gain().isGreaterThan(Money.ZERO)) {
                    gainers.add(position);
                    gainOfGainers = gainOfGainers.plus(measured.gain());
                }
            }
            return new Measure(positions.size(), gain, netConsideration, List.copyOf(gainers), gainOfGainers);
        }

        boolean hasGain() {
            return gain.isGreaterThan(Money.ZERO);
        }
    }

    /** The bucket's facts as the rows test them: its term, asset kind, bucket counts (e.g. property kind), and the bar's two counts. */
    private static ItemFacts factsOf(CapitalGainsInput.Bucket bucket, Term term, HouseReinvestment reinvestment) {
        Map<ItemFactId, Long> counts = new LinkedHashMap<>();
        bucket.facts().counts().forEach((name, value) -> counts.put(new ItemFactId(name), value));
        counts.put(OTHER_HOUSES_OWNED, (long) reinvestment.otherHousesOwned());
        counts.put(OTHER_HOUSES_ACQUIRED, (long) reinvestment.otherHousesAcquired());
        return new ItemFacts(Map.of(TERM, term.name(), ASSET, bucket.facts().assetKind()), counts, Map.of());
    }

    /**
     * Why nothing is exempted, where it is not: the new house's date lies outside the window the row's periods give,
     * the window starting at the transfer for a house built and before it for one bought.
     */
    private static Optional<String> outsideWindow(ExemptReinvestment definition, HouseReinvestment reinvestment) {
        Window window = Window.of(definition, reinvestment);
        if (window.holds(reinvestment.newAssetOn())) {
            return Optional.empty();
        }
        return Optional.of("the new house dated " + reinvestment.newAssetOn() + " is outside the window " + window.from()
                + " to " + window.to() + " (S2 s.86(1)(b); 1961 s.54F(1)), so nothing is exempt");
    }

    /** The line's reason, with the facts it was measured on (W-327d2, D-688). */
    private static Reason whyOf(ExemptReinvestment definition, HouseReinvestment claim, Measure measure,
            boolean outside) {
        if (outside) {
            Window window = Window.of(definition, claim);
            return new Reason(ReasonCodes.CG_REINVESTMENT_OUTSIDE_WINDOW, Map.of(
                    "house", new ReasonFact.DateFact(claim.newAssetOn()),
                    "from", new ReasonFact.DateFact(window.from()), "to", new ReasonFact.DateFact(window.to())));
        }
        if (!measure.hasGain()) {
            return new Reason(ReasonCodes.CG_REINVESTMENT_NO_GAIN, Map.of());
        }
        Money cost = Money.min(claim.newAssetCost(), definition.newAssetCostCap());
        return new Reason(cost.isLessThan(measure.netConsideration()) ? ReasonCodes.CG_REINVESTMENT_SHARE
                : ReasonCodes.CG_REINVESTMENT_WHOLE, Map.of("cost", new ReasonFact.MoneyFact(cost),
                        "consideration", new ReasonFact.MoneyFact(measure.netConsideration())));
    }

    /**
     * The days the new house may be dated in, ends included: starting at the transfer for a house built and before it for
     * one bought, as the row's periods give.
     */
    private record Window(LocalDate from, LocalDate to) {

        static Window of(ExemptReinvestment definition, HouseReinvestment reinvestment) {
            LocalDate transfer = reinvestment.transferDate();
            return new Window(reinvestment.constructed() ? transfer
                    : transfer.minusMonths(definition.monthsBeforePurchase()),
                    transfer.plusMonths(reinvestment.constructed()
                            ? definition.monthsAfterConstruction() : definition.monthsAfterPurchase()));
        }

        boolean holds(LocalDate day) {
            return !day.isBefore(from) && !day.isAfter(to);
        }
    }

    /** The exempt gain: the whole of it where the new house's cost reaches the net consideration, else its share. */
    private static Money exemptGain(ExemptReinvestment definition, HouseReinvestment reinvestment, Money gain,
            Money netConsideration) {
        Money cost = Money.min(reinvestment.newAssetCost(), definition.newAssetCostCap());
        if (!cost.isLessThan(netConsideration)) {
            return gain;
        }
        return gain.scaledBy(cost, netConsideration);
    }

    /** The figures the exemption was measured on, for the line that shows it. */
    private static String basisOf(ExemptReinvestment definition, HouseReinvestment reinvestment,
            Money netConsideration) {
        Money cost = Money.min(reinvestment.newAssetCost(), definition.newAssetCostCap());
        String capped = cost.isLessThan(reinvestment.newAssetCost())
                ? ", its cost " + reinvestment.newAssetCost() + " capped at " + cost + " (S2 s.86(8))" : "";
        return "the new house " + (reinvestment.constructed() ? "built " : "bought ") + reinvestment.newAssetOn()
                + capped + ", against the net consideration " + netConsideration;
    }
}
