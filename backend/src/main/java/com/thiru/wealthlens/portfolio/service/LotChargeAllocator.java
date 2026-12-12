package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Deducts a buy-side charge from a lot, once, across however many sells consume it.
 *
 * <p><b>The bug this replaces (B-7, B-8).</b> A sell divided the lot's <em>full</em> charge by the
 * quantity still remaining, and nothing recorded what had already been taken. A 3-unit lot carrying
 * ₹10, sold one unit at a time, deducted ₹3.33, then ₹5.00 — half of the whole ₹10 again — then
 * ₹10.00. ₹18.33 against ₹10.00 paid, inflating the cost base and understating the gain, which is
 * the direction that under-reports tax.
 *
 * <p>Taking a share of what is <em>left</em> fixes it, and makes the final sell take the remainder
 * by arithmetic rather than by a special case: when the sell consumes the whole remaining quantity
 * the share is the whole remainder.
 *
 * <p><b>One implementation on purpose.</b> A second copy is how two writers eventually disagree — the
 * same reasoning that collapsed three copies of paise rounding into {@code TMoney}.
 *
 * <p><b>Deduct once per sell.</b> This mutates the lot, so calling it twice for one sell deducts
 * twice. A sell's figure feeds both the trade outcome and the profit-and-loss record: compute it once
 * and hand it to both, rather than letting each ask.
 */
public final class LotChargeAllocator {

    private LotChargeAllocator() {
    }

    /**
     * @param sellQuantity      how much of the lot this sell takes
     * @param remainingQuantity how much the lot held before this sell
     */
    public static double deductBroker(AssetEntity lot, double sellQuantity, double remainingQuantity) {
        double share = shareOf(lot.getBrokerCharges(), lot.getAllocatedBuyCharges(), sellQuantity, remainingQuantity);
        lot.setAllocatedBuyCharges(TMoney.add(lot.getAllocatedBuyCharges(), share));
        return share;
    }

    /** As {@link #deductBroker}, for the user-entered miscellaneous charge. */
    public static double deductMisc(AssetEntity lot, double sellQuantity, double remainingQuantity) {
        double share = shareOf(lot.getMiscCharges(), lot.getAllocatedBuyMiscCharges(), sellQuantity, remainingQuantity);
        lot.setAllocatedBuyMiscCharges(TMoney.add(lot.getAllocatedBuyMiscCharges(), share));
        return share;
    }

    private static double shareOf(double paid, double alreadyDeducted, double sellQuantity, double remainingQuantity) {
        if (remainingQuantity <= 0) {
            return 0.0;
        }
        double remaining = TMoney.scale(paid - alreadyDeducted);
        if (remaining <= 0) {
            return 0.0;
        }
        return TMoney.scale(remaining * sellQuantity / remainingQuantity);
    }

    /**
     * Splits a parent lot's remaining buy charges and per-code breakdown between the parent and a demerged child lot in
     * the demerger's cost-of-acquisition ratio (W-474; 1961 s.49(2C)-(2D); 2025 s.73(1) Sl. 14-15). The lot's past is read through
     * {@code lotFacts}: the stores on the live path, the replay's history in a replay (W-540d1b2).
     */
    public static void splitForDemerger(AssetEntity parent, AssetEntity child, double secondaryPricePercentage,
                                        SaleApportionment.LotFacts lotFacts) {
        Map<String, Double> originalBreakup = lotFacts.buyBreakup(parent);
        if (!originalBreakup.isEmpty()) {
            Map<String, Double> taken = parent.getId() == null ? Map.of() : lotFacts.buyChargesTaken(parent);
            Map<String, Double> childBreakup = new LinkedHashMap<>();
            Map<String, Double> parentBreakup = new LinkedHashMap<>();
            originalBreakup.forEach((code, originalAmount) -> {
                double original = originalAmount == null ? 0.0 : originalAmount;
                double remaining = TMoney.scale(original - taken.getOrDefault(code, 0.0));
                double childShare = TMoney.scale(remaining * secondaryPricePercentage / 100.0);
                childBreakup.put(code, childShare);
                parentBreakup.put(code, TMoney.scale(original - childShare));
            });
            child.setBuyChargeBreakup(childBreakup);
            parent.setBuyChargeBreakup(parentBreakup);
            double childBroker = TMoney.sum(childBreakup.values());
            child.setBrokerCharges(childBroker);
            parent.setBrokerCharges(TMoney.scale(parent.getBrokerCharges() - childBroker));
        } else {
            double remainingBroker = TMoney.scale(parent.getBrokerCharges() - parent.getAllocatedBuyCharges());
            double childBroker = TMoney.scale(remainingBroker * secondaryPricePercentage / 100.0);
            child.setBrokerCharges(childBroker);
            parent.setBrokerCharges(TMoney.scale(parent.getBrokerCharges() - childBroker));
        }
        double remainingMisc = TMoney.scale(parent.getMiscCharges() - parent.getAllocatedBuyMiscCharges());
        double childMisc = TMoney.scale(remainingMisc * secondaryPricePercentage / 100.0);
        child.setMiscCharges(childMisc);
        parent.setMiscCharges(TMoney.scale(parent.getMiscCharges() - childMisc));
    }
}
