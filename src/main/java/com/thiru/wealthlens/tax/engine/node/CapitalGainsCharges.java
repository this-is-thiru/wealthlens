package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Charge;
import com.thiru.wealthlens.tax.engine.pipeline.BucketOutcome;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.ChargeDeduction;
import com.thiru.wealthlens.tax.engine.rules.definition.ChargeDeductionLimb;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The gain of a capital-gains bucket: the full value of the consideration ({@link CapitalGainsFullValue}) less the cost of
 * acquisition ({@link CapitalGainsCostOfAcquisition}) less the charges the law deducts (2025 s.72;
 * 1961 s.48; W-162a, D-375).
 *
 * <p>The Acts deduct transfer expenditure and the cost of acquisition, and bar securities transaction tax; which charge on
 * a contract note is which they do not say. So each charge is put to {@code RS-CG-CHARGE} by its side and code, and the
 * row's limb decides. A charge no row covers refuses the computation rather than being counted or dropped unseen: a
 * charge the catalogue learns later needs its row first. Every charge is a trace line naming its row.
 */
final class CapitalGainsCharges {

    static final RuleSetId DEDUCTIONS = RuleSetIds.RS_CG_CHARGE;

    private static final ItemFactId SIDE = new ItemFactId("charge.side");

    private static final ItemFactId CODE = new ItemFactId("charge.code");

    private CapitalGainsCharges() {
    }

    /** The bucket's gain, each charge's line added to {@code lines}. */
    static Gain gainOf(NodeContext ctx, CapitalGainsInput.Bucket bucket, List<TraceLine> lines) {
        CapitalGainsFullValue.Taken value = CapitalGainsFullValue.of(ctx, bucket, lines);
        Money fullValue = value.amount();
        CapitalGainsCostOfAcquisition.Taken acquisition = CapitalGainsCostOfAcquisition.of(ctx, bucket, lines);
        List<CapitalGainsInput.Improvement> improvements = CapitalGainsImprovement.takenOf(ctx, bucket, lines);
        Money gain = fullValue.minus(acquisition.cost()).minus(CapitalGainsImprovement.costOf(improvements));
        Money netConsideration = fullValue;
        for (Charge charge : chargesOf(ctx, bucket)) {
            RuleRow row = rowOf(ctx, bucket, charge);
            ChargeDeductionLimb limb = limbIn(ctx, row);
            boolean inCost = limb == ChargeDeductionLimb.COST_OF_ACQUISITION;
            Optional<CapitalGainsCostOfAcquisition.SubstitutedCost> substitution = acquisition.substitution()
                    .filter(cost -> inCost);
            String explanation = substitution.map(cost -> ", excluded because the calculation uses " + cost.description())
                    .orElse("");
            lines.add(ctx.traceLine(lines.size() + 1, row.id(), StepKind.MEASURE, charge.amount(),
                            limb.deducts() && substitution.isEmpty() ? charge.amount() : Money.ZERO)
                    .withLimitedBy(charge.code() + " on the " + charge.side() + ": " + limb + explanation)
                    .withReason(substitution.map(CapitalGainsCostOfAcquisition.SubstitutedCost::reason)
                            .orElseGet(() -> reasonOf(limb))));
            if (limb.deducts() && !inCost) {
                gain = gain.minus(charge.amount());
            }
            if (limb == ChargeDeductionLimb.TRANSFER_EXPENDITURE) {
                netConsideration = netConsideration.minus(charge.amount());
            }
        }
        return new Gain(gain, netConsideration, value, acquisition.cost(), improvements);
    }

    /** How the law treats the charge, in words (W-327d2, D-688); its code and side are on the line's charge table. */
    private static Reason reasonOf(ChargeDeductionLimb limb) {
        return new Reason(switch (limb) {
            case TRANSFER_EXPENDITURE -> ReasonCodes.CG_CHARGE_TRANSFER_EXPENDITURE;
            case COST_OF_ACQUISITION -> ReasonCodes.CG_CHARGE_COST_OF_ACQUISITION;
            case NOT_DEDUCTED -> ReasonCodes.CG_CHARGE_NOT_DEDUCTED;
            case BUSINESS_EXPENSE -> throw new IllegalStateException(DEDUCTIONS + " classes a capital gain's charge as a business"
                    + " expense; the row is a pack defect");
        }, Map.of());
    }

    /** The bucket's charges a row classes under {@code limb}, added together (W-093a, D-658). */
    static Money chargesUnder(NodeContext ctx, CapitalGainsInput.Bucket bucket, ChargeDeductionLimb limb) {
        return chargesOf(ctx, bucket).stream().filter(charge -> limbIn(ctx, rowOf(ctx, bucket, charge)) == limb)
                .map(Charge::amount).reduce(Money.ZERO, Money::plus);
    }

    /** Each of the bucket's charges and the limb its row names (W-160g, D-444). */
    static List<BucketOutcome.ChargeOutcome> outcomesOf(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        return chargesOf(ctx, bucket).stream()
                .map(charge -> new BucketOutcome.ChargeOutcome(charge.side().name(), charge.code(), charge.amount(),
                        limbIn(ctx, rowOf(ctx, bucket, charge)).name()))
                .toList();
    }

    /**
     * The bucket's charges a row classes as cost of acquisition. They are cost, so a measure that indexes the cost indexes
     * them with it (2025 s.72(8)(b); 1961 s.48 Explanation (iii); D-434 C1a).
     */
    static Money acquisitionCostOf(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        Money total = Money.ZERO;
        for (Charge charge : chargesOf(ctx, bucket)) {
            if (limbIn(ctx, rowOf(ctx, bucket, charge)) == ChargeDeductionLimb.COST_OF_ACQUISITION) {
                total = total.plus(charge.amount());
            }
        }
        return total;
    }

    /**
     * The seller's charges and, where the previous owner stands for the seller, that owner's charges on acquiring the asset
     * (2025 s.73(1) Table Sl. 1; 1961 s.49(1); W-226): the cost they paid is the seller's, and so are its charges.
     */
    private static List<Charge> chargesOf(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        List<Charge> previousOwners = CapitalGainsPreviousOwner.standingOf(ctx, bucket)
                .map(CapitalGainsInput.PreviousOwner::charges).orElse(List.of());
        if (previousOwners.isEmpty()) {
            return bucket.charges();
        }
        List<Charge> charges = new ArrayList<>(previousOwners);
        charges.addAll(bucket.charges());
        return List.copyOf(charges);
    }

    private static ChargeDeductionLimb limbIn(NodeContext ctx, RuleRow row) {
        return RuleDefinitions.require(TemporallyApportionedCap.governingVersion(row, ctx.inputs().temporal())
                .definition(), ChargeDeduction.class, row.id()).limb();
    }

    private static RuleRow rowOf(NodeContext ctx, CapitalGainsInput.Bucket bucket, Charge charge) {
        return ctx.optionalRuleOf(DEDUCTIONS, new ItemFacts(Map.of(SIDE, charge.side().name(), CODE,
                charge.code()), Map.of(), Map.of()))
                .orElseThrow(() -> new IllegalArgumentException("The charge " + charge.code() + " on the "
                        + charge.side() + " of capital gains (" + bucket.facts() + ") falls in no row of "
                        + DEDUCTIONS + " for " + ctx.pack().taxYear().label()
                        + ", so whether it reduces the gain is unknown"));
    }

    /**
     * A bucket's gain, and the net consideration the house-reinvestment exemption is measured against: the full value
     * of the consideration less the transfer expenditure these rows deduct (2025 s.86(10); 1961 s.54F Explanation;
     * OQ-38's reading, approved with W-088i).
     *
     * @param gain the consideration less the cost, the cost of improvement and every charge a row deducts
     * @param netConsideration the consideration less the charges a row deducts as transfer expenditure
     * @param value the full value of the consideration the gain is measured from, and the stamp duty value compared with the
     *     price ({@link CapitalGainsFullValue})
     * @param costOfAcquisition the price with its cost-of-acquisition charges, or the cost substituted in their
     *     place ({@link CapitalGainsCostOfAcquisition})
     * @param improvements the improvements deducted as a cost of improvement ({@link CapitalGainsImprovement})
     */
    record Gain(Money gain, Money netConsideration, CapitalGainsFullValue.Taken value, Money costOfAcquisition,
            List<CapitalGainsInput.Improvement> improvements) {

        Gain {
            improvements = List.copyOf(improvements);
        }

        /** The full value of the consideration the gain is measured from. */
        Money fullValue() {
            return value.amount();
        }
    }
}
