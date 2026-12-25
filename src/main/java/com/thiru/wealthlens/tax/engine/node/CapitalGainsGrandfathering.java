package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Bucket;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.DateBound;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.InstrumentValues;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Valuation;
import com.thiru.wealthlens.tax.engine.node.CapitalGainsCharges.Gain;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.definition.GrandfatheredCost;
import com.thiru.wealthlens.tax.engine.rules.definition.IndexByYear;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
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
        Money value = valueOn(ctx, position, definition, gain.costOfAcquisition());
        Money adjusted = Money.max(gain.costOfAcquisition(), Money.min(value, gain.fullValue()));
        lines.add(ctx.traceLine(lines.size() + 1, row.id(), StepKind.MEASURE, gain.costOfAcquisition(), adjusted)
                .withReason(new Reason(ReasonCodes.CG_GRANDFATHERED_COST, Map.of(
                        "value", new ReasonFact.MoneyFact(value), "on", new ReasonFact.DateFact(definition.valuedOn()),
                        "consideration", new ReasonFact.MoneyFact(gain.fullValue())))));
        return new Gain(gain.gain().minus(adjusted.minus(gain.costOfAcquisition())), gain.netConsideration(),
                gain.value(), adjusted, gain.improvements());
    }

    private static Money valueOn(NodeContext ctx, int position, GrandfatheredCost definition, Money costOfAcquisition) {
        LocalDate date = definition.valuedOn();
        Bucket bucket = ctx.inputs().capitalGains().buckets().get(position);
        InstrumentValues values = ctx.inputs().capitalGains().valuationsByBucket().getOrDefault(position,
                new InstrumentValues(List.of(), List.of(), Map.of(), List.of(), List.of()));
        String instruments = values.stockCodes().isEmpty() ? bucket.facts().assetKind() : String.join(", ", values.stockCodes());
        String sale = "The sale of " + instruments + " on " + bucket.facts().transferredOn() + " acquired on "
                + bucket.facts().acquiredOn();
        String refusal = values.unavailable().get(date);
        if (refusal != null) {
            throw new IllegalArgumentException(sale + " needs its value on " + date + "; " + refusal);
        }
        if (values.notListedOn().contains(date)) {
            return indexedValue(ctx, bucket, definition, costOfAcquisition, sale);
        }
        if (values.nilValues().contains(date)) {
            return Money.ZERO;
        }
        List<Valuation> onDate = values.values().stream()
                .filter(value -> value.valuedOn().equals(date)).toList();
        if (onDate.isEmpty()) {
            throw new IllegalArgumentException(sale + " needs its value on " + date
                    + "; register it at POST /api/v1/admin/portfolio/instrument-valuations");
        }
        Optional<Valuation> hand = onDate.stream().filter(value -> value.exchange().isEmpty()).findFirst();
        if (hand.isPresent()) {
            return hand.get().fairMarketValue();
        }
        for (Valuation value : onDate) {
            if (!definition.lastTradedBefore() && value.quotedOn().filter(q -> q.isBefore(date)).isPresent()) {
                throw new IllegalArgumentException(sale + " has only a prior-day quote on " + value.quotedOn().get()
                        + " (" + value.exchange().get() + "), not on " + date);
            }
        }
        return switch (definition.acrossExchanges()) {
            case HIGHEST -> onDate.stream().map(Valuation::fairMarketValue).reduce(Money::max).orElseThrow();
        };
    }

    private static Money indexedValue(NodeContext ctx, Bucket bucket, GrandfatheredCost definition,
                                      Money costOfAcquisition, String sale) {
        LocalDate date = definition.valuedOn();
        if (bucket.facts().acquiredOnBound() != DateBound.EXACT) {
            throw new IllegalArgumentException(sale + " was not listed on " + date
                    + " and its acquisition date is bounded (" + bucket.facts().acquiredOnBound()
                    + "); an exact acquisition date is needed to index its cost (W-599b)");
        }
        if (bucket.facts().acquiredOn().isBefore(definition.indexedFromDate())) {
            throw new IllegalArgumentException(sale + " was not listed on " + date
                    + " and was acquired before " + definition.indexedFromDate()
                    + "; the 1-4-2001 fair-market-value option is not modelled yet (W-599b)");
        }
        if (!definition.indexedAcquisitions().contains(bucket.facts().acquisitionMode())) {
            throw new IllegalArgumentException(sale + " was not listed on " + date
                    + " and acquisition mode " + bucket.facts().acquisitionMode()
                    + " is not yet covered for indexed valuation (W-599b)");
        }
        IndexByYear index = CapitalGainsIndexation.index(ctx);
        TaxYearId acquiredYear = TaxYearId.containing(bucket.facts().acquiredOn());
        return costOfAcquisition.scaledBy(index.of(definition.indexedToYear()), index.of(acquiredYear));
    }
}
