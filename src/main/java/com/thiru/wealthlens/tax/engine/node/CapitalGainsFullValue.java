package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.cap.CapContext;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.DeemedConsideration;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.BaseId;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.id.ReasonCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.trace.Notice;
import com.thiru.wealthlens.tax.engine.trace.Severity;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A capital-gains bucket's full value of the consideration: what its sale fetched, or the stamp duty value where the law
 * deems that instead (2025 s.78(1); 1961 s.50C(1); W-088g6) — the value on the date of an earlier agreement where one was
 * entered and the law lets it be taken (2025 s.78(1)(a); 1961 s.50C(1) first and second provisos; W-088g6b).
 *
 * <p>Which buckets the deeming reaches, the tolerance within which the price stands and the payment modes that let the
 * agreement's value be taken are {@code RS-CG-FULL-VALUE}'s row's, so no asset kind, share or mode is written here. A
 * bucket the row reaches with no stamp duty value entered — a sale stored before the value was asked for — keeps its
 * price and carries a notice, since its figure may be too low.
 */
final class CapitalGainsFullValue {

    static final RuleSetId DEEMING = RuleSetIds.RS_CG_FULL_VALUE;

    private static final ItemFactId ASSET = new ItemFactId("capitalgains.asset");

    private CapitalGainsFullValue() {
    }

    /**
     * The full value taken, and the stamp duty value it was compared with.
     *
     * @param amount the full value of the consideration
     * @param stampDutyValue the value compared with the price; empty where no row compared one
     */
    record Taken(Money amount, Optional<Money> stampDutyValue) {
    }

    /** The bucket's full value of the consideration, with a measure line naming the row where one reaches it. */
    static Taken of(NodeContext ctx, CapitalGainsInput.Bucket bucket, List<TraceLine> lines) {
        Optional<RuleRow> buyback = ctx.optionalRuleOf(RuleSetIds.RS_CG_BUYBACK, DisposalActionFacts.of(bucket));
        if (buyback.isPresent()) {
            RuleRow row = buyback.get();
            Money result = TemporallyApportionedCap.apply(row, ctx.inputs().temporal(),
                    CapContext.of(new BaseId("CONSIDERATION"), bucket.consideration())).value();
            lines.add(ctx.traceLine(lines.size() + 1, row.id(), StepKind.MEASURE, bucket.consideration(), result));
            return new Taken(result, Optional.empty());
        }
        Optional<RuleRow> reaching = ctx.optionalRuleOf(DEEMING, factsOf(bucket));
        if (reaching.isEmpty() || bucket.stampDutyValue().isEmpty()) {
            return new Taken(bucket.consideration(), Optional.empty());
        }
        RuleRow row = reaching.get();
        DeemedConsideration deeming = deemingIn(ctx, row);
        Optional<CapitalGainsInput.Agreement> agreement = bucket.agreement()
                .filter(entered -> isTakeable(deeming, entered, bucket));
        Money stampDutyValue = agreement.map(CapitalGainsInput.Agreement::stampDutyValue)
                .orElse(bucket.stampDutyValue().get());
        Money fullValue = deeming.fullValue(bucket.consideration(), stampDutyValue);
        boolean deemed = !fullValue.equals(bucket.consideration());
        Map<String, ReasonFact> facts = new HashMap<>(Map.of("price", new ReasonFact.MoneyFact(bucket.consideration()),
                "value", new ReasonFact.MoneyFact(stampDutyValue)));
        agreement.ifPresent(taken -> facts.put("on", new ReasonFact.DateFact(taken.agreedOn())));
        lines.add(ctx.traceLine(lines.size() + 1, row.id(), StepKind.MEASURE, bucket.consideration(), fullValue)
                .withLimitedBy("stamp duty value " + stampDutyValue
                        + agreement.map(taken -> " on the date of the agreement, " + taken.agreedOn() + ",").orElse("")
                        + (deemed ? " taken" : " not taken") + " as the full value of the consideration "
                        + bucket.consideration())
                .withReason(new Reason(codeOf(agreement.isPresent(), deemed), facts)));
        return new Taken(fullValue, Optional.of(stampDutyValue));
    }

    /** A notice where the row reaches the bucket but no stamp duty value was entered for it; none otherwise. */
    static Optional<Notice> missingValueOf(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        if (bucket.stampDutyValue().isPresent()) {
            return Optional.empty();
        }
        return ctx.optionalRuleOf(DEEMING, factsOf(bucket)).map(row -> Notice.about(Severity.ACTION_REQUIRED,
                "No stamp duty value was entered for this sale, so it is computed on its price; where the stamp duty"
                        + " value is higher it may stand in place of the price and raise the tax. Remove the sale and"
                        + " enter it again with its stamp duty value.",
                row.id()));
    }

    /**
     * A notice where an agreement was entered but its value cannot be taken, saying why; none where it is taken, where
     * none was entered and where the row does not reach the bucket. The figure stands on the registration's value.
     */
    static Optional<Notice> refusedAgreementOf(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        if (bucket.agreement().isEmpty() || bucket.stampDutyValue().isEmpty()) {
            return Optional.empty();
        }
        CapitalGainsInput.Agreement agreement = bucket.agreement().get();
        return ctx.optionalRuleOf(DEEMING, factsOf(bucket))
                .filter(row -> !isTakeable(deemingIn(ctx, row), agreement, bucket))
                .map(row -> Notice.about(Severity.ATTENTION, "The stamp duty value on the date of the agreement, "
                        + agreement.agreedOn() + ", is not taken: "
                        + (deemingIn(ctx, row).isAgreementApart(agreement.agreedOn(), bucket.facts().transferredOn())
                                ? "no part of the price was paid on or before that date by account payee cheque or"
                                        + " draft, a bank's electronic clearing system or another electronic mode the"
                                        + " Rules list"
                                : "the agreement and the registration are on the same day")
                        + ". The stamp duty value on the registration is compared with the price instead.", row.id()));
    }

    private static boolean isTakeable(DeemedConsideration deeming, CapitalGainsInput.Agreement agreement,
            CapitalGainsInput.Bucket bucket) {
        return deeming.isAgreementApart(agreement.agreedOn(), bucket.facts().transferredOn())
                && agreement.payments().stream().anyMatch(payment ->
                        deeming.isPaidByAgreement(agreement.agreedOn(), payment.paidOn(), payment.mode()));
    }

    private static ReasonCode codeOf(boolean onAgreement, boolean deemed) {
        if (onAgreement) {
            return deemed ? ReasonCodes.CG_STAMP_DUTY_VALUE_ON_AGREEMENT_TAKEN
                    : ReasonCodes.CG_STAMP_DUTY_VALUE_ON_AGREEMENT_NOT_TAKEN;
        }
        return deemed ? ReasonCodes.CG_STAMP_DUTY_VALUE_TAKEN : ReasonCodes.CG_STAMP_DUTY_VALUE_NOT_TAKEN;
    }

    private static DeemedConsideration deemingIn(NodeContext ctx, RuleRow row) {
        return RuleDefinitions.require(TemporallyApportionedCap.governingVersion(row, ctx.inputs().temporal())
                .definition(), DeemedConsideration.class, row.id());
    }

    private static ItemFacts factsOf(CapitalGainsInput.Bucket bucket) {
        return new ItemFacts(Map.of(ASSET, bucket.facts().assetKind()), Map.of(), Map.of());
    }
}
