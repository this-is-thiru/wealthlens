package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Term;
import com.thiru.wealthlens.tax.engine.pipeline.BucketOutcome;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.DeemedShortTerm;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinition;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.definition.ShortTermHoldingPeriod;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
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
import java.util.stream.Collectors;

/**
 * Whether a capital-gains bucket is short-term or long-term, decided on the tax side (W-088k3, D-305).
 *
 * <p>The one row of {@code RS-CG-TERM} the bucket's facts meet gives the period (1961 s.2(42A); 2025 s.2(101)); the
 * bucket is long-term only when its lots were held beyond it, counted in calendar months from the acquisition to the
 * transfer — from the previous owner's acquisition where that owner stands for the seller ({@link CapitalGainsPreviousOwner};
 * 2025 s.2(101)(c)(B)(I); 1961 s.2(42A) Explanation 1(i)(b); W-226) — long-term only after the same date that many months on, by the owner's ruling D-303. A bucket no row
 * covers is refused, its facts named, never given a period by default.
 */
public final class CapitalGainsTerm {

    static final RuleSetId HOLDING_PERIOD = RuleSetIds.RS_CG_TERM;

    private static final String UNRECORDED = "UNRECORDED";

    private static final ItemFactId ASSET = new ItemFactId("capitalgains.asset");

    private static final ItemFactId TRANSFER_EXCHANGE = new ItemFactId("trade.transfer.exchange");

    private static final ItemFactId ACQUIRED_ON = new ItemFactId("capitalgains.acquired.on");

    /** The day of the sale, on which a period changed inside a year turns (W-636). */
    static final ItemFactId TRANSFERRED_ON = new ItemFactId("capitalgains.transferred.on");

    private CapitalGainsTerm() {
    }

    /**
     * The first day a transfer is long-term for a lot acquired on {@code acquiredOn} under a period of {@code months}:
     * the day after the same date that many months on (D-303). The one statement of that boundary.
     */
    public static LocalDate longTermFrom(LocalDate acquiredOn, int months) {
        return acquiredOn.plusMonths(months).plusDays(1);
    }

    /** The bucket's counted facts as the rows read them, such as a fund's holdings shares (W-437a, D-1073). */
    public static Map<ItemFactId, Long> countsOf(BucketFacts facts) {
        return facts.counts().entrySet().stream()
                .collect(Collectors.toUnmodifiableMap(count -> new ItemFactId(count.getKey()), Map.Entry::getValue));
    }

    /** The term of the bucket of {@code gain} and what decided it, its trace line added to {@code lines}. */
    public static BucketOutcome.TermDecision of(NodeContext ctx, CapitalGainsInput.Bucket bucket, Money gain, List<TraceLine> lines) {
        BucketFacts facts = bucket.facts();
        LocalDate heldSince = CapitalGainsPreviousOwner.heldSince(ctx, bucket);
        String exchange = facts.transferVenue().exchange().orElse(UNRECORDED);
        Optional<RuleRow> row = ctx.optionalRuleOf(HOLDING_PERIOD, new ItemFacts(Map.of(ASSET, facts.assetKind(),
                TRANSFER_EXCHANGE, exchange), countsOf(facts), Map.of(ACQUIRED_ON, heldSince,
                        TRANSFERRED_ON, facts.transferredOn())));
        if (row.isEmpty()) {
            throw new IllegalArgumentException("No rule on file says how long " + facts.assetKind() + " sold at " + exchange + " is held before"
                    + " it is long-term, so its gain is not computed. Capital gains of " + gain + " (" + facts + ") fall in no row"
                    + " of " + HOLDING_PERIOD + " for " + ctx.pack().taxYear().label() + ", so how long a holding is"
                    + " short-term is not known for them");
        }
        Optional<RuleDefinition> definition =
                TemporallyApportionedCap.governingVersion(row.get(), ctx.inputs().temporal()).definition();
        if (definition.filter(DeemedShortTerm.class::isInstance).isPresent()) {
            return deemed(ctx, row.get(), facts, gain, lines);
        }
        int months = RuleDefinitions.require(definition, ShortTermHoldingPeriod.class, row.get().id()).months();
        return measured(ctx, row.get(), bucket, gain, lines, months);
    }

    static BucketOutcome.TermDecision measured(NodeContext ctx, RuleRow row, CapitalGainsInput.Bucket bucket,
                                                Money gain, List<TraceLine> lines, int months) {
        BucketFacts facts = bucket.facts();
        LocalDate heldSince = CapitalGainsPreviousOwner.heldSince(ctx, bucket);
        boolean longTerm = !facts.transferredOn().isBefore(longTermFrom(heldSince, months));
        Term term = longTerm ? Term.LONG_TERM : Term.SHORT_TERM;
        lines.add(ctx.traceLine(lines.size() + 1, row.id(), StepKind.MEASURE, gain, gain)
                .withLimitedBy("Held " + heldSince + " → " + facts.transferredOn() + ": "
                        + (longTerm ? "more than " : "not more than ") + months + " months, " + term
                        + " (calendar months, D-303)"
                        + (facts.corporateAction().equals(Optional.of("BONUS"))
                                ? "; a bonus lot processed before W-088k4a may be dated at its ex-date (W-088k4b)"
                                : ""))
                .withReason(new Reason(longTerm ? ReasonCodes.CG_HELD_LONG_TERM : ReasonCodes.CG_HELD_SHORT_TERM,
                        Map.of("bought", new ReasonFact.DateFact(heldSince), "sold",
                                new ReasonFact.DateFact(facts.transferredOn()), "months",
                                new ReasonFact.CountFact(months)))));
        return new BucketOutcome.TermDecision(term, row.id(), Optional.of(months));
    }

    /** A bucket the row deems short-term whatever its holding (1961 s.50AA; 2025 s.76(1)): no period is counted. */
    private static BucketOutcome.TermDecision deemed(NodeContext ctx, RuleRow row, BucketFacts facts, Money gain,
            List<TraceLine> lines) {
        lines.add(ctx.traceLine(lines.size() + 1, row.id(), StepKind.MEASURE, gain, gain)
                .withLimitedBy("Acquired " + facts.acquiredOn() + ", sold " + facts.transferredOn()
                        + ": deemed short-term whatever the holding")
                .withReason(new Reason(ReasonCodes.CG_DEEMED_SHORT_TERM, Map.of("bought",
                        new ReasonFact.DateFact(facts.acquiredOn()), "sold", new ReasonFact.DateFact(facts.transferredOn())))));
        return new BucketOutcome.TermDecision(Term.SHORT_TERM, row.id(), Optional.empty());
    }
}
