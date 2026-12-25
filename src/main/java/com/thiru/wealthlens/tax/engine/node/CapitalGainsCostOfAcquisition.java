package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.FairMarketValueOption;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A capital-gains bucket's cost of acquisition: its price with the charges {@code RS-CG-CHARGE} classes as cost of
 * acquisition, or — where the taxpayer entered a fair market value that {@code RS-CG-FAIR-MARKET-VALUE}'s row lets stand —
 * that value, capped where the row says (2025 s.90(9)(a), (10); 1961 s.55(2)(b)(i) and its proviso; W-088g8). The value
 * is the cost of acquisition, so it replaces the price and those charges alike (D-1214).
 *
 * <p>Which buckets the row reaches, the date the value must be for and the cap are the row's, so no asset kind or date is
 * written here. The option is the taxpayer's: a value that can stand is taken even below the price, with a notice saying
 * it raises the tax; one that cannot leaves the price standing, with a notice saying why (D-1214 C1a, C4a).
 */
final class CapitalGainsCostOfAcquisition {

    static final RuleSetId OPTION = RuleSetIds.RS_CG_FAIR_MARKET_VALUE;

    private static final ItemFactId ASSET = new ItemFactId("capitalgains.asset");

    private static final ItemFactId ACQUIRED_ON = new ItemFactId("capitalgains.acquired.on");

    private CapitalGainsCostOfAcquisition() {
    }

    /** The cost taken, with the kind of substituted cost where acquisition charges are excluded. */
    record Taken(Money cost, Optional<SubstitutedCost> substitution) {
    }

    /** The basis that stood in for the price with its acquisition charges. */
    enum SubstitutedCost {
        FAIR_MARKET_VALUE("the fair market value", ReasonCodes.CG_CHARGE_IN_FAIR_MARKET_VALUE),
        LIQUIDATION_VALUE("the value on liquidation", ReasonCodes.CG_CHARGE_IN_LIQUIDATION_VALUE),
        TAXED_ON_RECEIPT("the cost determined from the amount taxed on receipt", ReasonCodes.CG_CHARGE_IN_COST_TAXED_ON_RECEIPT),
        PREVIOUS_OWNER_VALUE("the previous owner's fair market value", ReasonCodes.CG_CHARGE_IN_PREVIOUS_OWNER_VALUE);

        private final String description;
        private final ReasonCode reason;

        SubstitutedCost(String description, ReasonCode reason) {
            this.description = description;
            this.reason = reason;
        }

        String description() {
            return description;
        }

        Reason reason() {
            return new Reason(reason, Map.of());
        }
    }

    /** The bucket's cost of acquisition, with a measure line naming the row where the fair market value is taken. */
    static Taken of(NodeContext ctx, CapitalGainsInput.Bucket bucket, List<TraceLine> lines) {
        CapitalGainsTaxedOnReceipt.rowOf(ctx, bucket).ifPresent(row -> lines.add(receiptLine(ctx, bucket, row,
                lines.size() + 1)));
        CapitalGainsLiquidationValue.rowOf(ctx, bucket).ifPresent(row -> lines.add(distributionLine(ctx, bucket, row,
                lines.size() + 1)));
        CapitalGainsPreviousOwner.rowOf(ctx, bucket).ifPresent(row -> lines.add(previousOwnerLine(ctx, bucket, row,
                lines.size() + 1)));
        Taken taken = priceOf(ctx, bucket);
        Money price = taken.cost();
        Optional<RuleRow> reaching = bucket.valuation().flatMap(valuation -> ctx.optionalRuleOf(OPTION,
                factsOf(ctx, bucket)));
        if (reaching.isEmpty() || CapitalGainsLiquidationValue.rowOf(ctx, bucket).isPresent()) {
            return taken;
        }
        RuleRow row = reaching.get();
        FairMarketValueOption option = optionIn(ctx, row);
        CapitalGainsInput.Valuation valuation = bucket.valuation().get();
        if (!option.isValuedOnBaseDate(valuation.valuedOn())) {
            return taken;
        }
        Money cost = option.costOf(valuation.fairMarketValue(), valuation.stampDutyValue());
        boolean capped = !cost.equals(valuation.fairMarketValue());
        lines.add(ctx.traceLine(lines.size() + 1, row.id(), StepKind.MEASURE, price, cost)
                .withLimitedBy("fair market value " + valuation.fairMarketValue() + " on " + valuation.valuedOn()
                        + (capped ? ", capped at the stamp-duty value then" : "") + ", taken as the cost of acquisition in"
                        + " place of " + price)
                .withReason(reasonOf(valuation, cost, capped)));
        return new Taken(cost, Optional.of(SubstitutedCost.FAIR_MARKET_VALUE));
    }

    /**
     * The notice the bucket's valuation, or its absence, calls for: a value the taxpayer may still enter, one that cannot
     * be taken, or one taken below the price; none where a value is taken at or above the price, or no row reaches a
     * bucket that has none, or where the valuation is the value on a liquidation's distribution taken as the cost (W-453c).
     */
    static Optional<Notice> noticeOf(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        if (CapitalGainsLiquidationValue.rowOf(ctx, bucket).isPresent()) {
            return Optional.empty();
        }
        Optional<RuleRow> reaching = ctx.optionalRuleOf(OPTION, factsOf(ctx, bucket));
        if (reaching.isEmpty()) {
            return bucket.valuation().map(valuation -> Notice.of(Severity.ATTENTION, "The fair market value entered for"
                    + " this sale is not taken: no provision lets a value for " + valuation.valuedOn() + " stand in"
                    + " place of the cost of a property acquired on " + CapitalGainsPreviousOwner.heldSince(ctx, bucket)
                    + ", so it is computed"
                    + " on its price."));
        }
        RuleRow row = reaching.get();
        FairMarketValueOption option = optionIn(ctx, row);
        if (bucket.valuation().isEmpty()) {
            return Optional.of(Notice.about(Severity.ATTENTION, "This property was held before " + option.baseDate()
                    + ", so its fair market value on that date may be taken as its cost of acquisition"
                    + (option.capByStampDutyValue() ? ", no more than its stamp-duty value then" : "") + ". It is computed"
                    + " on its price; where the value is higher, remove the sale and enter it again with the value.",
                    row.id()));
        }
        CapitalGainsInput.Valuation valuation = bucket.valuation().get();
        if (!option.isValuedOnBaseDate(valuation.valuedOn())) {
            return Optional.of(Notice.about(Severity.ATTENTION, "The fair market value entered is for "
                    + valuation.valuedOn() + ", but only one for " + option.baseDate() + " can be taken as the cost of"
                    + " acquisition, so this sale is computed on its price.", row.id()));
        }
        Money cost = option.costOf(valuation.fairMarketValue(), valuation.stampDutyValue());
        Money price = priceOf(ctx, bucket).cost();
        return cost.isLessThan(price) ? Optional.of(Notice.about(Severity.ATTENTION, "The fair market value taken as the"
                + " cost, " + cost + ", is below the price paid with its charges, " + price + ", so taking it raises the"
                + " tax on this sale. The option is yours: remove the sale and enter it again without the value to be"
                + " taxed on the price.", row.id())) : Optional.empty();
    }

    /**
     * The price with its cost-of-acquisition charges: the previous owner's where they stand for the seller (2025 s.73(1)
     * Table Sl. 1; 1961 s.49(1); W-226), else the seller's own. A previous owner's value taken for a cost that cannot be
     * ascertained is their whole cost of acquisition, so their charges are not added to it (W-453a, D-1218 C3a); so is
     * the value taken into account when the asset was taxed as the seller's income on receipt (W-453b, D-1219 C4a), and
     * the value on a liquidation's distribution the seller was assessed on (W-453c, D-1220 C6a).
     */
    private static Taken priceOf(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        if (CapitalGainsLiquidationValue.rowOf(ctx, bucket).isPresent()) {
            return new Taken(CapitalGainsLiquidationValue.costOf(bucket), Optional.of(SubstitutedCost.LIQUIDATION_VALUE));
        }
        if (CapitalGainsTaxedOnReceipt.rowOf(ctx, bucket).isPresent()) {
            return new Taken(CapitalGainsTaxedOnReceipt.costOf(bucket), Optional.of(SubstitutedCost.TAXED_ON_RECEIPT));
        }
        if (CapitalGainsPreviousOwner.valueRowOf(ctx, bucket).isPresent()) {
            return new Taken(bucket.previousOwner().flatMap(CapitalGainsInput.PreviousOwner::fairMarketValue)
                    .orElseThrow(), Optional.of(SubstitutedCost.PREVIOUS_OWNER_VALUE));
        }
        Money cost = CapitalGainsPreviousOwner.standingOf(ctx, bucket)
                .map(owner -> CapitalGainsPreviousOwner.costOf(ctx, bucket, owner)).orElse(bucket.cost());
        return new Taken(cost.plus(CapitalGainsCharges.acquisitionCostOf(ctx, bucket)), Optional.empty());
    }

    /**
     * The measure line saying the previous owner's cost is taken in place of the seller's own (W-226) — or, where their
     * cost cannot be ascertained, the value on the day they acquired it, on that row (W-453a).
     */
    private static TraceLine previousOwnerLine(NodeContext ctx, CapitalGainsInput.Bucket bucket, RuleRow row, int number) {
        CapitalGainsInput.PreviousOwner owner = bucket.previousOwner().orElseThrow();
        Money cost = CapitalGainsPreviousOwner.costOf(ctx, bucket, owner);
        Optional<RuleRow> valueRow = CapitalGainsPreviousOwner.valueRowOf(ctx, bucket);
        ReasonFact on = new ReasonFact.DateFact(owner.acquiredOn());
        Reason reason = valueRow.isPresent()
                ? new Reason(ReasonCodes.CG_PREVIOUS_OWNER_VALUE_TAKEN, Map.of("value", new ReasonFact.MoneyFact(cost), "on", on))
                : new Reason(ReasonCodes.CG_PREVIOUS_OWNER_COST_TAKEN, Map.of("cost", new ReasonFact.MoneyFact(cost), "on", on));
        return ctx.traceLine(number, valueRow.orElse(row).id(), StepKind.MEASURE, bucket.cost(), cost)
                .withLimitedBy("acquired by " + bucket.facts().acquisitionMode() + " on " + bucket.facts().acquiredOn()
                        + ": the previous owner's " + (valueRow.isPresent() ? "value " + cost + " on the day they acquired"
                        + " it, their cost not ascertainable," : "cost " + cost + ", paid") + " on " + owner.acquiredOn()
                        + ", taken as the cost, the holding counted from that date")
                .withReason(reason);
    }

    /**
     * The measure line saying the value taxed as the seller's income on receipt, with what they paid, is taken as the
     * cost — in place of a previous owner's where one was entered (W-453b, D-1219 C5a).
     */
    private static TraceLine receiptLine(NodeContext ctx, CapitalGainsInput.Bucket bucket, RuleRow row, int number) {
        Money cost = CapitalGainsTaxedOnReceipt.costOf(bucket);
        return ctx.traceLine(number, row.id(), StepKind.MEASURE, bucket.cost(), cost)
                .withLimitedBy("acquired by " + bucket.facts().acquisitionMode() + " on " + bucket.facts().acquiredOn()
                        + ": " + bucket.taxedOnReceipt().orElseThrow() + " taxed as income on receipt, with "
                        + bucket.cost() + " paid, taken as the cost"
                        + (bucket.previousOwner().isPresent() ? " in place of the previous owner's," : ",")
                        + " the holding counted from that date")
                .withReason(new Reason(ReasonCodes.CG_COST_TAXED_ON_RECEIPT, Map.of("value",
                        new ReasonFact.MoneyFact(cost))));
    }

    /**
     * The measure line saying the fair market value on the date of a liquidation's distribution is taken as the cost — in
     * place of the company's, entered as previous owner (W-453c, D-1220 C5a).
     */
    private static TraceLine distributionLine(NodeContext ctx, CapitalGainsInput.Bucket bucket, RuleRow row, int number) {
        Money cost = CapitalGainsLiquidationValue.costOf(bucket);
        return ctx.traceLine(number, row.id(), StepKind.MEASURE, bucket.cost(), cost)
                .withLimitedBy("acquired by " + bucket.facts().acquisitionMode() + " on " + bucket.facts().acquiredOn()
                        + ": the fair market value " + cost + " on the date of distribution taken as the cost"
                        + (bucket.previousOwner().isPresent() ? " in place of the previous owner's," : ",")
                        + " the holding counted from that date")
                .withReason(new Reason(ReasonCodes.CG_COST_LIQUIDATION_VALUE_TAKEN, Map.of("value",
                        new ReasonFact.MoneyFact(cost), "on", new ReasonFact.DateFact(bucket.facts().acquiredOn()))));
    }

    private static FairMarketValueOption optionIn(NodeContext ctx, RuleRow row) {
        return RuleDefinitions.require(TemporallyApportionedCap.governingVersion(row, ctx.inputs().temporal())
                .definition(), FairMarketValueOption.class, row.id());
    }

    private static Reason reasonOf(CapitalGainsInput.Valuation valuation, Money cost, boolean capped) {
        ReasonFact value = new ReasonFact.MoneyFact(valuation.fairMarketValue());
        ReasonFact on = new ReasonFact.DateFact(valuation.valuedOn());
        return capped ? new Reason(ReasonCodes.CG_FAIR_MARKET_VALUE_CAPPED, Map.of("value", value, "on", on, "cost",
                new ReasonFact.MoneyFact(cost)))
                : new Reason(ReasonCodes.CG_FAIR_MARKET_VALUE_TAKEN, Map.of("value", value, "on", on));
    }

    /** The asset and the date the holding counts from: the previous owner's where they stand (s.90(9)(b); s.55(2)(b)(ii)). */
    private static ItemFacts factsOf(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        return new ItemFacts(Map.of(ASSET, bucket.facts().assetKind()), Map.of(),
                Map.of(ACQUIRED_ON, CapitalGainsPreviousOwner.heldSince(ctx, bucket)));
    }
}
