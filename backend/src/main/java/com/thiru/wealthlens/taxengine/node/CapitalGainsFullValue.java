package com.thiru.wealthlens.taxengine.node;

import com.thiru.wealthlens.taxengine.input.CapitalGainsInput;
import com.thiru.wealthlens.taxengine.pipeline.NodeContext;
import com.thiru.wealthlens.taxengine.rules.condition.ItemFacts;
import com.thiru.wealthlens.taxengine.rules.definition.DeemedConsideration;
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
import com.thiru.wealthlens.taxengine.trace.Notice;
import com.thiru.wealthlens.taxengine.trace.Severity;
import com.thiru.wealthlens.taxengine.trace.StepKind;
import com.thiru.wealthlens.taxengine.trace.TraceLine;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A capital-gains bucket's full value of the consideration: what its sale fetched, or the stamp duty value where the law
 * deems that instead (2025 s.78(1); 1961 s.50C(1); W-088g6).
 *
 * <p>Which buckets the deeming reaches, and the tolerance within which the price stands, are {@code RS-CG-FULL-VALUE}'s
 * row's, so no asset kind or share is written here. A bucket the row reaches with no stamp duty value entered — a sale
 * stored before the value was asked for — keeps its price and carries a notice, since its figure may be too low.
 */
final class CapitalGainsFullValue {

    static final RuleSetId DEEMING = RuleSetIds.RS_CG_FULL_VALUE;

    private static final ItemFactId ASSET = new ItemFactId("capitalgains.asset");

    private CapitalGainsFullValue() {
    }

    /** The bucket's full value of the consideration, with a measure line naming the row where one reaches it. */
    static Money of(NodeContext ctx, CapitalGainsInput.Bucket bucket, List<TraceLine> lines) {
        Optional<RuleRow> reaching = ctx.optionalRuleOf(DEEMING, factsOf(bucket));
        if (reaching.isEmpty() || bucket.stampDutyValue().isEmpty()) {
            return bucket.consideration();
        }
        RuleRow row = reaching.get();
        DeemedConsideration deeming = RuleDefinitions.require(TemporallyApportionedCap.governingVersion(row,
                ctx.inputs().temporal()).definition(), DeemedConsideration.class, row.id());
        Money stampDutyValue = bucket.stampDutyValue().get();
        Money fullValue = deeming.fullValue(bucket.consideration(), stampDutyValue);
        boolean deemed = !fullValue.equals(bucket.consideration());
        lines.add(ctx.traceLine(lines.size() + 1, row.id(), StepKind.MEASURE, bucket.consideration(), fullValue)
                .withLimitedBy("stamp duty value " + stampDutyValue + (deemed ? " taken" : " not taken")
                        + " as the full value of the consideration " + bucket.consideration())
                .withReason(new Reason(deemed ? ReasonCodes.CG_STAMP_DUTY_VALUE_TAKEN
                        : ReasonCodes.CG_STAMP_DUTY_VALUE_NOT_TAKEN, Map.of("price",
                        new ReasonFact.MoneyFact(bucket.consideration()), "value", new ReasonFact.MoneyFact(stampDutyValue)))));
        return fullValue;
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

    private static ItemFacts factsOf(CapitalGainsInput.Bucket bucket) {
        return new ItemFacts(Map.of(ASSET, bucket.facts().assetKind()), Map.of(), Map.of());
    }
}
