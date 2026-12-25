package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.EmployerAssetTransfer;
import com.thiru.wealthlens.tax.engine.input.EmployerAssetUse;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.cap.CapContext;
import com.thiru.wealthlens.tax.engine.rules.cap.CapResult;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.ExcludedAssets;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.definition.WearAndTear;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.BaseId;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The use and the transfer of an employer's movable assets, for {@link PerquisiteNode} (S4 r.15(5) Table IV Sl. 7–8;
 * Rules 1962 r.3(7)(vii)–(viii); D-119).
 *
 * <p>Use: the share of cost from {@code PERQ-ASSET-USE} for the months used, or the rent paid, less the recovery; the
 * kinds the year excludes are nil. Transfer: the cost less wear and tear for the completed years, at the rate and by the
 * method the asset's row of {@code RS-PERQ-ASSET-TRANSFER} states (W-154f), less the price.
 */
final class AssetPerquisite {

    static final Set<RuleSetId> RULES = Set.of(RuleSetIds.RS_PERQ_ASSET_USE, RuleSetIds.RS_PERQ_ASSET_USE_EXCLUDED,
            RuleSetIds.RS_PERQ_ASSET_TRANSFER);

    private static final BaseId ASSET_COST = new BaseId("ASSET_COST");

    /** What a transferred asset's wear-and-tear row is chosen by (D-253). */
    private static final ItemFactId ASSET_KIND = new ItemFactId("asset.kind");

    private AssetPerquisite() {
    }

    /** One line per asset lent, then one per asset transferred, numbered from {@code firstSequence}. */
    static List<TraceLine> lines(NodeContext ctx, int firstSequence) {
        List<TraceLine> lines = new ArrayList<>();
        for (EmployerAssetUse use : ctx.inputs().entered().assetsLent()) {
            PerquisiteNode.requireEnteredEmployment(ctx, use.employment(), "asset lent");
            lines.add(used(ctx, use, firstSequence + lines.size()));
        }
        for (EmployerAssetTransfer transfer : ctx.inputs().entered().assetsTransferred()) {
            PerquisiteNode.requireEnteredEmployment(ctx, transfer.employment(), "asset transferred");
            lines.add(transferred(ctx, transfer, firstSequence + lines.size()));
        }
        return lines;
    }

    private static TraceLine used(NodeContext ctx, EmployerAssetUse use, int sequence) {
        TemporalContext t = ctx.inputs().temporal();
        if (excludedAssets(ctx, t).excludes(use.kind())) {
            return ctx.traceLine(sequence, ctx.ruleIdOf(RuleSetIds.RS_PERQ_ASSET_USE_EXCLUDED), StepKind.INCOME,
                            use.cost().or(use::rentPaid).orElseThrow(), Money.ZERO)
                    .withLimitedBy("not a perquisite: the use of a " + use.kind() + " is excluded this year")
                    .withReason(new Reason(ReasonCodes.EXCLUDED_BY_RULE, Map.of()));
        }
        RuleRow row = ctx.ruleOf(RuleSetIds.RS_PERQ_ASSET_USE);
        Optional<CapResult> share = use.cost().map(cost -> TemporallyApportionedCap.apply(row, t,
                CapContext.of(ASSET_COST, cost.apportioned(use.months(), 12))));
        Money charged = share.map(CapResult::value).orElseGet(() -> use.rentPaid().orElseThrow());
        Money value = charged.minus(use.recovered()).floorAtZero();
        String basis = share.map(cap -> cap.limitedBy() + " for " + use.months() + " months").orElse("the rent paid");
        return ctx.traceLine(sequence, row.id(), StepKind.INCOME,
                        use.cost().or(use::rentPaid).orElseThrow(), value)
                .withLimitedBy(basis + ", less the recovery " + use.recovered())
                .withReason(use.cost().isPresent()
                        ? new Reason(ReasonCodes.ASSET_USE_COST_SHARE, Map.of("months", new ReasonFact.CountFact(use.months()), "recovered", new ReasonFact.MoneyFact(use.recovered())))
                        : new Reason(ReasonCodes.ASSET_USE_RENT, Map.of("recovered", new ReasonFact.MoneyFact(use.recovered()))));
    }

    /** The cost written down by the wear and tear its row states — the rate and the method (W-154f) — less the price. */
    private static TraceLine transferred(NodeContext ctx, EmployerAssetTransfer transfer, int sequence) {
        RuleId ruleId = ctx.ruleIdOf(RuleSetIds.RS_PERQ_ASSET_TRANSFER, ItemFacts.of(ASSET_KIND, transfer.kind().name()));
        RuleVersion version = TemporallyApportionedCap.governingVersion(ctx.rule(ruleId), ctx.inputs().temporal());
        WearAndTear wearAndTear = RuleDefinitions.require(version.definition(), WearAndTear.class, ruleId);
        Rate rate = wearAndTear.rate();
        Money cost = transfer.cost();
        int years = transfer.completedYears();
        Money written = switch (wearAndTear.method()) {
            case REDUCING_BALANCE -> rate.leftAfter(cost, years);
            case SHARE_OF_COST_EACH_YEAR -> cost.minus(rate.ofShare(cost, years, 1)).floorAtZero();
        };
        String applied = switch (wearAndTear.method()) {
            case REDUCING_BALANCE -> " on the reducing balance";
            case SHARE_OF_COST_EACH_YEAR -> " of the cost";
        };
        Money value = written.minus(transfer.pricePaid()).floorAtZero();
        return ctx.traceLine(sequence, ruleId, StepKind.INCOME, cost, value)
                .withLimitedBy("written down to " + written + " after " + years + " completed years at " + rate
                        + applied + ", less the price " + transfer.pricePaid())
                .withReason(new Reason(ReasonCodes.ASSET_TRANSFER_WRITTEN_DOWN, Map.of("written", new ReasonFact.MoneyFact(written), "years", new ReasonFact.CountFact(years), "price", new ReasonFact.MoneyFact(transfer.pricePaid()))));
    }

    private static ExcludedAssets excludedAssets(NodeContext ctx, TemporalContext t) {
        RuleId ruleId = ctx.ruleIdOf(RuleSetIds.RS_PERQ_ASSET_USE_EXCLUDED);
        return RuleDefinitions.require(ctx.rule(ruleId).versionAt(t).definition(), ExcludedAssets.class, ruleId);
    }

}
