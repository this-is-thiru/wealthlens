package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.PreviousOwnerModes;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.trace.Notice;
import com.thiru.wealthlens.tax.engine.trace.Severity;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

/**
 * Whether a capital-gains bucket's previous owner stands for its seller (2025 s.73(1) Table Sl. 1, s.2(101)(c)(B)(I);
 * 1961 s.49(1), s.2(42A) Explanation 1(i)(b); W-226): where {@code RS-CG-PREVIOUS-OWNER}'s row reaches the bucket and
 * lists its acquisition mode, the previous owner's cost, charges and improvements are the seller's, and the holding is
 * counted from the previous owner's date — for the term, the indexation's first year (D-1216 C4a) and the 1-4-2001
 * option. Whether land was acquired before the date the indexed limb is offered for stays the seller's own date
 * (D-1216 C5a), so {@link CapitalGainsIndexation}'s qualifier is not given this date.
 *
 * <p>Which assets and modes are reached is the row's, so no mode is written here.
 */
final class CapitalGainsPreviousOwner {

    static final RuleSetId STANDING = RuleSetIds.RS_CG_PREVIOUS_OWNER;

    static final RuleSetId VALUE = RuleSetIds.RS_CG_PREVIOUS_OWNER_VALUE;

    private static final ItemFactId ASSET = new ItemFactId("capitalgains.asset");

    private CapitalGainsPreviousOwner() {
    }

    /**
     * The row that lets the bucket's previous owner stand for its seller; empty where none reaches it or lists its mode,
     * or where the value taxed as the seller's income on receipt (D-1219 C5a) or the value on a liquidation's distribution
     * (D-1220 C5a) is taken as the cost instead.
     */
    static Optional<RuleRow> rowOf(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        if (bucket.previousOwner().isEmpty() || isCostedOnReceipt(ctx, bucket)) {
            return Optional.empty();
        }
        return ctx.optionalRuleOf(STANDING, new ItemFacts(Map.of(ASSET, bucket.facts().assetKind()), Map.of(), Map.of()))
                .filter(row -> modesIn(ctx, row).isPreviousOwnersFor(bucket.facts().acquisitionMode(),
                        bucket.facts().acquiredOn()));
    }

    /** The previous owner whose cost, charges, improvements and date are the seller's; empty where the row does not say so. */
    static Optional<CapitalGainsInput.PreviousOwner> standingOf(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        return rowOf(ctx, bucket).flatMap(row -> bucket.previousOwner());
    }

    /**
     * The row that lets a standing previous owner's fair market value on the day they acquired the asset stand for a cost
     * that cannot be ascertained (2025 s.90(11); 1961 s.55(3); W-453a); empty where they entered a cost or no row reaches.
     */
    static Optional<RuleRow> valueRowOf(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        return standingOf(ctx, bucket).filter(owner -> owner.cost().isEmpty())
                .flatMap(owner -> ctx.optionalRuleOf(VALUE, new ItemFacts(Map.of(), Map.of(), Map.of())));
    }

    /**
     * A standing previous owner's cost of acquisition: what they paid; or, where that cannot be ascertained, the value on
     * the day they acquired the asset where a row lets it stand, else nil with {@link #valueNoticeOf}'s notice (D-1218 C4a).
     */
    static Money costOf(NodeContext ctx, CapitalGainsInput.Bucket bucket, CapitalGainsInput.PreviousOwner owner) {
        return owner.cost().orElseGet(() -> valueRowOf(ctx, bucket).flatMap(row -> owner.fairMarketValue())
                .orElse(Money.ZERO));
    }

    /**
     * The notice for a standing previous owner whose cost was not entered and whose value no row lets stand, so the sale
     * is computed at a nil cost (D-1218 C4a); none otherwise.
     */
    static Optional<Notice> valueNoticeOf(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        Optional<CapitalGainsInput.PreviousOwner> owner = standingOf(ctx, bucket);
        if (owner.isEmpty() || owner.get().cost().isPresent() || valueRowOf(ctx, bucket).isPresent()) {
            return Optional.empty();
        }
        return Optional.of(Notice.of(Severity.ATTENTION, "The previous owner's cost was not entered, and no provision"
                + " lets the fair market value entered for " + owner.get().acquiredOn() + " stand in its place, so this"
                + " sale is computed at a nil cost."));
    }

    /** The date the holding is counted from: the previous owner's where they stand for the seller, else the seller's own. */
    static LocalDate heldSince(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        return standingOf(ctx, bucket).map(CapitalGainsInput.PreviousOwner::acquiredOn).orElse(bucket.facts().acquiredOn());
    }

    /**
     * The notice the bucket's previous owner calls for: one entered that no row lets stand, so the sale is computed on the
     * seller's own date and cost; or one that stands while the indexed limb is not offered, since that turns on the date
     * the seller acquired the property (D-1216 C5a). None otherwise.
     */
    static Optional<Notice> noticeOf(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        if (bucket.previousOwner().isEmpty() || isCostedOnReceipt(ctx, bucket)) {
            return Optional.empty();
        }
        Optional<RuleRow> row = rowOf(ctx, bucket);
        if (row.isEmpty()) {
            return Optional.of(Notice.of(Severity.ATTENTION, "The previous owner entered for this sale is not taken: no"
                    + " provision lets a property acquired by " + bucket.facts().acquisitionMode() + " be costed at its"
                    + " previous owner's cost, so it is computed on your own date and cost."));
        }
        LocalDate ownDate = bucket.facts().acquiredOn();
        LocalDate previousDate = bucket.previousOwner().get().acquiredOn();
        boolean indexedOnOwnDate = CapitalGainsIndexation.isOfferedFor(ctx, bucket, ownDate);
        if (!indexedOnOwnDate && CapitalGainsIndexation.isOfferedFor(ctx, bucket, previousDate)) {
            return Optional.of(Notice.about(Severity.ATTENTION, "The previous owner acquired this property on "
                    + previousDate + ", but the indexed figure for land or building turns on when you acquired it, "
                    + ownDate + ", and is not offered for that date; the tax is computed without it.", row.get().id()));
        }
        return Optional.empty();
    }

    /** Whether a value taken on the day the seller received the asset is its cost, so no previous owner stands. */
    private static boolean isCostedOnReceipt(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        return CapitalGainsTaxedOnReceipt.rowOf(ctx, bucket).isPresent()
                || CapitalGainsLiquidationValue.rowOf(ctx, bucket).isPresent();
    }

    private static PreviousOwnerModes modesIn(NodeContext ctx, RuleRow row) {
        return RuleDefinitions.require(TemporallyApportionedCap.governingVersion(row, ctx.inputs().temporal())
                .definition(), PreviousOwnerModes.class, row.id());
    }
}
