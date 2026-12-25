package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Whether the capital-gains head takes a bucket at all, decided by rule data before its term (W-160a, D-363).
 *
 * <p>A bucket a row of {@code RS-CG-NOT-COMPUTED} reaches is income of another head this engine does not compute — a
 * speculative transaction, a derivative (2025 s.66(31), (33); 1961 s.43(5)) — and is refused, naming the row. One a
 * row of {@code RS-CG-ELSEWHERE} reaches is income another head charges and is entered there — a deposit's interest —
 * and is left out with a nil line naming the row. One a row of {@code RS-CG-NOT-TRANSFER} reaches is no transfer at all — a
 * sovereign gold bond's redemption by an individual (1961 s.47(viic); 2025 s.70(1)(x); W-437b, D-1086) — and is left out the same
 * way. Which buckets each reaches is the rows' conditions on the asset, the venues and the dates, so none is named here.
 */
final class CapitalGainsScope {

    static final RuleSetId NOT_COMPUTED = RuleSetIds.RS_CG_NOT_COMPUTED;

    static final RuleSetId ELSEWHERE = RuleSetIds.RS_CG_ELSEWHERE;

    static final RuleSetId NOT_TRANSFER = RuleSetIds.RS_CG_NOT_TRANSFER;

    /** Whether the Act exempts the bucket's income, such as a buy-back the company paid the tax on (W-636). */
    static final RuleSetId EXEMPT_INCOME = RuleSetIds.RS_CG_EXEMPT_INCOME;

    private static final String UNRECORDED = "UNRECORDED";

    private static final ItemFactId ASSET = new ItemFactId("capitalgains.asset");

    private static final ItemFactId TRANSFER_SEGMENT = new ItemFactId("trade.transfer.segment");

    private static final ItemFactId TRANSFER_EXCHANGE = new ItemFactId("trade.transfer.exchange");

    private static final ItemFactId ACQUISITION_EXCHANGE = new ItemFactId("trade.acquisition.exchange");

    private static final ItemFactId ACQUISITION = new ItemFactId("capitalgains.acquisition");

    private static final ItemFactId ACQUIRED_ON = new ItemFactId("capitalgains.acquired.on");

    private static final ItemFactId TRANSFERRED_ON = new ItemFactId("capitalgains.transferred.on");

    private static final ItemFactId MATURES_ON = new ItemFactId("capitalgains.matures.on");

    private CapitalGainsScope() {
    }

    /**
     * The row that leaves the bucket of {@code gain} to another head, traced as left out on {@code lines}; empty where the head
     * takes it.
     *
     * @throws IllegalArgumentException where the bucket is income of a head this engine does not compute
     */
    static Optional<RuleId> leftOutBy(NodeContext ctx, CapitalGainsInput.Bucket bucket, Money gain, List<TraceLine> lines) {
        BucketFacts facts = bucket.facts();
        ItemFacts item = itemOf(facts);
        Optional<RuleRow> notComputed = ctx.optionalRuleOf(NOT_COMPUTED, item);
        if (notComputed.isPresent()) {
            throw new IllegalArgumentException("Capital gains of " + gain + " (" + facts + ") are reached by "
                    + notComputed.get().id() + " in TY " + ctx.pack().taxYear().label() + ": income of a head this"
                    + " engine does not compute, so they cannot be taxed here. Where they are futures or options, enter the year's result from the"
                    + " broker's tax report with the draft instead");
        }
        Optional<RuleRow> notTransfer = ctx.optionalRuleOf(NOT_TRANSFER, item);
        if (notTransfer.isPresent()) {
            lines.add(ctx.traceLine(lines.size() + 1, notTransfer.get().id(), StepKind.MEASURE, gain, Money.ZERO)
                    .withLimitedBy("left out of the head: " + notTransfer.get().id() + " — not a transfer, so no capital gain")
                    .withReason(new Reason(ReasonCodes.CG_NOT_A_TRANSFER, Map.of())));
            return notTransfer.map(RuleRow::id);
        }
        Optional<RuleRow> exempt = ctx.optionalRuleOf(EXEMPT_INCOME, item);
        if (exempt.isPresent()) {
            lines.add(ctx.traceLine(lines.size() + 1, exempt.get().id(), StepKind.MEASURE, gain, Money.ZERO)
                    .withLimitedBy("left out of the head: " + exempt.get().id() + " — exempt income"));
            return exempt.map(RuleRow::id);
        }
        Optional<RuleRow> elsewhere = ctx.optionalRuleOf(ELSEWHERE, item);
        elsewhere.ifPresent(row -> lines.add(ctx.traceLine(lines.size() + 1, row.id(), StepKind.MEASURE,
                        gain, Money.ZERO)
                .withLimitedBy("left out of the head: " + row.id() + " — another head charges it, entered there")
                .withReason(new Reason(ReasonCodes.CG_LEFT_TO_ANOTHER_HEAD, Map.of()))));
        return elsewhere.map(RuleRow::id);
    }

    /** The bucket's facts the scope rows read: the asset, how it was acquired, the venues, and its dates, the maturity where the record has one. */
    private static ItemFacts itemOf(BucketFacts facts) {
        Map<ItemFactId, LocalDate> dates = new HashMap<>(Map.of(ACQUIRED_ON, facts.acquiredOn(), TRANSFERRED_ON, facts.transferredOn()));
        facts.maturesOn().ifPresent(maturesOn -> dates.put(MATURES_ON, maturesOn));
        return new ItemFacts(Map.of(ASSET, facts.assetKind(), ACQUISITION, facts.acquisitionMode(),
                TRANSFER_SEGMENT, facts.transferVenue().segment().orElse(UNRECORDED),
                TRANSFER_EXCHANGE, facts.transferVenue().exchange().orElse(UNRECORDED),
                ACQUISITION_EXCHANGE, facts.acquisitionVenue().exchange().orElse(UNRECORDED),
                DisposalActionFacts.ACTION, DisposalActionFacts.actionOf(facts)), Map.of(), dates);
    }
}
