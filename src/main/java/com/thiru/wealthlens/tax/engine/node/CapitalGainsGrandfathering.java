package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Bucket;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.DateBound;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.InstrumentValues;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.OfferForSale;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.ShareChoice;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Term;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Valuation;
import com.thiru.wealthlens.tax.engine.node.CapitalGainsCharges.Gain;
import com.thiru.wealthlens.tax.engine.pipeline.BucketOutcome;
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

    /** A subsequent listing cannot determine the holding period at transfer. Only the historic offer case is covered. */
    static Optional<BucketOutcome.TermDecision> offerTerm(NodeContext ctx, int position, ItemFacts candidate,
                                                          Money gain, List<TraceLine> lines) {
        InstrumentValues values = ctx.inputs().capitalGains().valuationsByBucket().get(position);
        if (values == null || values.offer().isEmpty()) {
            return Optional.empty();
        }
        Bucket bucket = ctx.inputs().capitalGains().buckets().get(position);
        RuleRow row = ctx.optionalRuleOf(COST, candidate)
                .orElseThrow(() -> new IllegalArgumentException("The offer falls outside the historical share provision"));
        GrandfatheredCost definition = definitionOf(ctx, row);
        OfferForSale offer = values.offer().get();
        if (!offer.transferredOn().equals(bucket.facts().transferredOn()) || !offer.listedOn().isAfter(offer.transferredOn())
                || !definition.unlisted().listingExchanges().contains(offer.exchange())
                || !values.notListedOn().contains(definition.valuedOn())) {
            throw new IllegalArgumentException("The IPO sale needs an unlisted share and a documented later listing");
        }
        if (!definition.indexedAcquisitions().contains(bucket.facts().acquisitionMode())
                || !bucket.facts().sttOnTransfer().equals("PAID")) {
            throw new IllegalArgumentException("An IPO offer needs a direct acquisition and recorded seller STT");
        }
        if (!offer.transferValue().isGreaterThan(Money.ZERO) || offer.transferValue().isGreaterThan(bucket.consideration())) {
            throw new IllegalArgumentException("The IPO transfer value must be positive and cannot exceed the recorded price");
        }
        BucketOutcome.TermDecision decision = CapitalGainsTerm.measured(ctx, row, bucket, gain, lines, definition.unlisted().months());
        if (decision.term() != Term.LONG_TERM) {
            throw new IllegalArgumentException("A short-term IPO offer is not covered by the historic valuation");
        }
        return Optional.of(decision);
    }

    private static GrandfatheredCost definitionOf(NodeContext ctx, RuleRow row) {
        return RuleDefinitions.require(TemporallyApportionedCap.governingVersion(row,
                ctx.inputs().temporal()).definition(), GrandfatheredCost.class, row.id());
    }

    static Gain apply(NodeContext ctx, int position, ItemFacts facts, Supplier<CapitalGainsPart> part, Gain gain,
                      List<TraceLine> lines) {
        Optional<RuleRow> rule = ctx.optionalRuleOf(COST, facts);
        if (rule.isEmpty()) {
            return gain;
        }
        RuleRow row = rule.get();
        GrandfatheredCost definition = definitionOf(ctx, row);
        InstrumentValues values = ctx.inputs().capitalGains().valuationsByBucket().getOrDefault(position,
                new InstrumentValues(List.of(), List.of(), Map.of(), List.of(), List.of()));
        if (!definition.part().equals(part.get())) {
            if (values.offer().isPresent() || values.choice().isPresent()) {
                throw new IllegalArgumentException("The stated share evidence does not qualify for the historical cost rule");
            }
            return gain;
        }
        Bucket bucket = ctx.inputs().capitalGains().buckets().get(position);
        Money cost = gain.costOfAcquisition();
        Money value;
        if (values.notListedOn().contains(definition.valuedOn()) && !values.unavailable().containsKey(definition.valuedOn())) {
            cost = indexedBasis(bucket, values, definition, cost);
            TaxYearId year = firstYear(bucket.facts().acquiredOn(), definition);
            IndexByYear index = CapitalGainsIndexation.index(ctx);
            value = cost.scaledBy(index.of(definition.indexedToYear()), index.of(year));
            if (values.choice().isPresent() || values.offer().isPresent()) {
                lines.add(ctx.traceLine(lines.size() + 1, row.id(), StepKind.MEASURE, cost, value)
                        .withLimitedBy("Index " + cost + " from " + year.label() + " to " + definition.indexedToYear().label()
                                + values.choice().flatMap(ShareChoice::valuedOn).map(day -> " using the elected value on " + day).orElse("")
                                + values.offer().map(offer -> " for an IPO offer listed on " + offer.listedOn()).orElse(""))
                        .withReason(new Reason(ReasonCodes.CG_COST_INDEXED, Map.of("cost", new ReasonFact.MoneyFact(cost),
                                "from", new ReasonFact.TaxYearFact(year), "to", new ReasonFact.TaxYearFact(definition.indexedToYear()),
                                "indexed", new ReasonFact.MoneyFact(value)))));
            }
        } else {
            value = valueOn(bucket, values, definition);
            if (values.choice().isPresent()) {
                throw new IllegalArgumentException("An unlisted share election needs an unlisted observation on " + definition.valuedOn());
            }
        }
        Money adjusted = Money.max(cost, Money.min(value, gain.fullValue()));
        lines.add(ctx.traceLine(lines.size() + 1, row.id(), StepKind.MEASURE, cost, adjusted)
                .withReason(new Reason(ReasonCodes.CG_GRANDFATHERED_COST, Map.of(
                        "value", new ReasonFact.MoneyFact(value), "on", new ReasonFact.DateFact(definition.valuedOn()),
                        "consideration", new ReasonFact.MoneyFact(gain.fullValue())))));
        return new Gain(gain.gain().minus(adjusted.minus(gain.costOfAcquisition())), gain.netConsideration(),
                gain.value(), adjusted, gain.improvements());
    }

    private static Money valueOn(Bucket bucket, InstrumentValues values, GrandfatheredCost definition) {
        LocalDate date = definition.valuedOn();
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

    private static TaxYearId firstYear(LocalDate date, GrandfatheredCost definition) {
        return TaxYearId.containing(date.isBefore(definition.indexedFromDate()) ? definition.indexedFromDate() : date);
    }

    private static Money indexedBasis(Bucket bucket, InstrumentValues values, GrandfatheredCost definition, Money cost) {
        LocalDate acquired = bucket.facts().acquiredOn();
        String mode = bucket.facts().acquisitionMode();
        String sale = "The sale of " + values.stockCodes() + " acquired on " + acquired + " by " + mode + " (W-599b)";
        if (bucket.facts().acquiredOnBound() != DateBound.EXACT) {
            throw new IllegalArgumentException(sale + " needs an exact date instead of " + bucket.facts().acquiredOnBound());
        }
        Optional<ShareChoice> choice = values.choice();
        if (choice.isPresent() && !choice.get().acquiredOn().equals(acquired)) {
            throw new IllegalArgumentException(sale + " conflicts with the recorded acquisition date");
        }
        requireSource(bucket, definition, choice, sale);
        if (acquired.isBefore(definition.indexedFromDate()) && choice.isEmpty()) {
            throw new IllegalArgumentException(sale + " needs the holder's cost choice for " + definition.indexedFromDate());
        }
        if (choice.isEmpty()) {
            return cost;
        }
        ShareChoice stated = choice.get();
        if (stated.valuedOn().isPresent() != stated.electedValue().isPresent()
                || stated.valuedOn().filter(day -> !day.equals(definition.indexedFromDate()) || !acquired.isBefore(day)).isPresent()
                || stated.electedValue().filter(amount -> !amount.isGreaterThan(Money.ZERO)).isPresent()) {
            throw new IllegalArgumentException(sale + " cannot use that valuation for " + definition.indexedFromDate());
        }
        return stated.electedValue().orElse(cost);
    }

    private static void requireSource(Bucket bucket, GrandfatheredCost definition, Optional<ShareChoice> choice, String sale) {
        String mode = bucket.facts().acquisitionMode();
        LocalDate acquired = bucket.facts().acquiredOn();
        Optional<LocalDate> received = choice.flatMap(ShareChoice::receivedOn);
        if (definition.unlisted().previousOwnerModes().contains(mode)) {
            LocalDate day = received.orElseThrow(() -> new IllegalArgumentException(sale + " needs the recipient date"));
            if (day.isBefore(acquired) || day.isAfter(definition.valuedOn())
                    || !firstYear(acquired, definition).equals(firstYear(day, definition))
                    || bucket.taxedOnReceipt().isPresent()) {
                throw new IllegalArgumentException(sale + " needs an unambiguous holding year and previous owner's cost");
            }
        } else if (!definition.indexedAcquisitions().contains(mode) || received.isPresent()) {
            throw new IllegalArgumentException(sale + " is not covered for indexed valuation");
        }
    }
}
