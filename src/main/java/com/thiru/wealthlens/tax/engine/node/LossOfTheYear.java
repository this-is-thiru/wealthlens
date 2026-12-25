package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.definition.LossCarryForward;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.util.Map;
import java.util.Optional;

/**
 * Whether this year's loss leaves the year at all (W-630): where the row that carries it needs a return filed in time, a late return
 * ends it (S2 s.121; 1961 s.80). {@link CarriedLossSetOff} asks the same row of a loss brought in from an earlier year.
 */
final class LossOfTheYear {

    private LossOfTheYear() {
    }

    /** The line saying the loss left is not carried, under the row that would carry it; empty where it is carried. */
    static Optional<TraceLine> lapsed(NodeContext ctx, RuleSetId carriedBy, Money left, int sequence) {
        GoverningRow row = GoverningRow.of(ctx, carriedBy);
        LossCarryForward carry = RuleDefinitions.require(row.version().definition(), LossCarryForward.class, row.id());
        if (!carry.requiresReturnFiledInTime()) {
            return Optional.empty();
        }
        return ctx.inputs().filing().lateBecause(ctx.inputs().asOfDate())
                .map(late -> ctx.traceLine(sequence, row.id(), StepKind.MEASURE, left, Money.ZERO)
                        .withLimitedBy("loss of the year not carried forward: " + late + " (S2 s.121; 1961 s.80)")
                        .withReason(new Reason(ReasonCodes.LOSS_LAPSED_RETURN_LATE, Map.of())));
    }
}
