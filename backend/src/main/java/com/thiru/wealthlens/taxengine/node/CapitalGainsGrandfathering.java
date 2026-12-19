package com.thiru.wealthlens.taxengine.node;

import com.thiru.wealthlens.taxengine.input.CapitalGainsInput.Bucket;
import com.thiru.wealthlens.taxengine.input.CapitalGainsInput.InstrumentValues;
import com.thiru.wealthlens.taxengine.input.CapitalGainsInput.Valuation;
import com.thiru.wealthlens.taxengine.node.CapitalGainsCharges.Gain;
import com.thiru.wealthlens.taxengine.pipeline.NodeContext;
import com.thiru.wealthlens.taxengine.rules.condition.ItemFacts;
import com.thiru.wealthlens.taxengine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.taxengine.rules.definition.GrandfatheredCost;
import com.thiru.wealthlens.taxengine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.taxengine.rules.generated.RuleSetIds;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/** Applies the mandatory historic valuation to the cost before reliefs and loss set-off. */
final class CapitalGainsGrandfathering {

    static final RuleSetId COST = RuleSetIds.RS_CG_COST_GRANDFATHER;

    private CapitalGainsGrandfathering() {
    }

    static Gain apply(NodeContext ctx, int position, ItemFacts facts, Supplier<CapitalGainsPart> part, Gain gain,
                      List<TraceLine> lines) {
        Optional<RuleRow> rule = ctx.optionalRuleOf(COST, facts);
        if (rule.isEmpty()) {
            return gain;
        }
        RuleRow row = rule.get();
        GrandfatheredCost definition = RuleDefinitions.require(TemporallyApportionedCap.governingVersion(row,
                ctx.inputs().temporal()).definition(), GrandfatheredCost.class, row.id());
        if (!definition.part().equals(part.get())) {
            return gain;
        }
        Money value = valueOn(ctx, position, definition.valuedOn());
        Money adjusted = Money.max(gain.costOfAcquisition(), Money.min(value, gain.fullValue()));
        lines.add(ctx.traceLine(lines.size() + 1, row.id(), StepKind.MEASURE, gain.costOfAcquisition(), adjusted)
                .withReason(new Reason(ReasonCodes.CG_GRANDFATHERED_COST, Map.of(
                        "value", new ReasonFact.MoneyFact(value), "on", new ReasonFact.DateFact(definition.valuedOn()),
                        "consideration", new ReasonFact.MoneyFact(gain.fullValue())))));
        return new Gain(gain.gain().minus(adjusted.minus(gain.costOfAcquisition())), gain.netConsideration(),
                gain.fullValue(), adjusted, gain.improvements());
    }

    private static Money valueOn(NodeContext ctx, int position, LocalDate date) {
        Bucket bucket = ctx.inputs().capitalGains().buckets().get(position);
        InstrumentValues values = ctx.inputs().capitalGains().valuationsByBucket().getOrDefault(position,
                new InstrumentValues(List.of(), List.of(), Map.of(), List.of()));
        String instruments = values.stockCodes().isEmpty() ? bucket.facts().assetKind() : String.join(", ", values.stockCodes());
        String sale = "The sale of " + instruments + " on " + bucket.facts().transferredOn() + " acquired on "
                + bucket.facts().acquiredOn();
        String refusal = values.unavailable().get(date);
        if (refusal != null) {
            throw new IllegalArgumentException(sale + " needs its value on " + date + "; " + refusal);
        }
        if (values.nilValues().contains(date)) {
            return Money.ZERO;
        }
        return values.values().stream().filter(value -> value.valuedOn().equals(date)).findFirst()
                .map(Valuation::fairMarketValue).orElseThrow(() -> new IllegalArgumentException(sale + " needs its value on "
                        + date + "; register it at POST /api/v1/admin/portfolio/instrument-valuations"));
    }
}
