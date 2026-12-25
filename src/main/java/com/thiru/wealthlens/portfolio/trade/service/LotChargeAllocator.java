package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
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
        RemainingCharges remaining = remainingCharges(parent, lotFacts);
        carryRemainingShare(parent, child, secondaryPricePercentage, remaining);
        if (!remaining.originalBreakup().isEmpty()) {
            child.setBrokerCharges(TMoney.sum(child.getBuyChargeBreakup().values()));
            Map<String, Double> parentBreakup = new LinkedHashMap<>();
            remaining.originalBreakup().forEach((code, originalAmount) -> {
                double original = originalAmount == null ? 0.0 : originalAmount;
                parentBreakup.put(code, TMoney.scale(original - child.getBuyChargeBreakup().get(code)));
            });
            parent.setBuyChargeBreakup(parentBreakup);
        }
        parent.setBrokerCharges(TMoney.scale(parent.getBrokerCharges() - child.getBrokerCharges()));
        parent.setMiscCharges(TMoney.scale(parent.getMiscCharges() - child.getMiscCharges()));
    }

    /**
     * Gives a new lot its share of what remains of a source lot's buy charges and per-code breakdown after earlier sales, leaving the
     * source as it was so each leg of a split reads the same remainder (W-573). A conversion carries the whole remainder to its
     * target; a segregated portfolio carries each leg's cost share.
     */
    public static void carryRemainingShare(AssetEntity source, AssetEntity target, double sharePercent,
                                           SaleApportionment.LotFacts lotFacts) {
        carryRemainingShare(source, target, sharePercent, remainingCharges(source, lotFacts));
    }

    private static void carryRemainingShare(AssetEntity source, AssetEntity target, double sharePercent, RemainingCharges remaining) {
        if (!remaining.originalBreakup().isEmpty()) {
            Map<String, Double> share = new LinkedHashMap<>();
            remaining.remainingBreakup().forEach((code, amount) -> share.put(code,
                    TMoney.scale(amount * sharePercent / 100.0)));
            Map<String, Double> targetBreakup = target.getBuyChargeBreakup() == null
                    || target.getBuyChargeBreakup().isEmpty() ? new LinkedHashMap<>()
                    : new LinkedHashMap<>(target.getBuyChargeBreakup());
            share.forEach((code, amount) -> targetBreakup.merge(code, amount, TMoney::add));
            target.setBuyChargeBreakup(targetBreakup);
        }
        target.setBrokerCharges(TMoney.add(target.getBrokerCharges(),
                TMoney.scale(remaining.remainingBroker() * sharePercent / 100.0)));
        target.setMiscCharges(TMoney.add(target.getMiscCharges(),
                TMoney.scale(remaining.remainingMisc() * sharePercent / 100.0)));
    }

    /**
     * The share of a lot's remaining broker and misc charges and per-code breakdown that moves with {@code take} units,
     * and the breakdown left on the source lot after a partial move. The breakdown by code is the lot's own or, when it
     * has none, the buy's recorded breakdown less what earlier sales took; the moved and remaining parts add up to the
     * paid total to the paisa.
     */
    public static ChargeShare shareForTake(AssetEntity source, double take, Map<String, Double> fullBreakup,
                                           Map<String, Double> takenBreakup) {
        double quantity = source.getQuantity();
        boolean wholeLot = take >= quantity || DoubleUtil.equal(take, quantity);
        double ratio = wholeLot ? 1.0 : take / quantity;
        double remainingBroker = TMoney.scale(Math.max(0.0, source.getBrokerCharges() - source.getAllocatedBuyCharges()));
        double remainingMisc = TMoney.scale(Math.max(0.0, source.getMiscCharges() - source.getAllocatedBuyMiscCharges()));
        double movedBroker = wholeLot ? remainingBroker : TMoney.scale(remainingBroker * ratio);
        double movedMisc = wholeLot ? remainingMisc : TMoney.scale(remainingMisc * ratio);
        Map<String, Double> full = fullBreakup == null ? Map.of() : fullBreakup;
        if (full.isEmpty()) {
            return new ChargeShare(movedBroker, movedMisc, null, null);
        }
        Map<String, Double> taken = takenBreakup == null ? Map.of() : takenBreakup;
        Map<String, Double> moved = new LinkedHashMap<>();
        Map<String, Double> sourceAfter = new LinkedHashMap<>();
        full.forEach((code, amount) -> {
            double original = amount == null ? 0.0 : amount;
            double remaining = TMoney.scale(Math.max(0.0, original - taken.getOrDefault(code, 0.0)));
            double share = wholeLot ? remaining : TMoney.scale(remaining * ratio);
            moved.put(code, share);
            sourceAfter.put(code, TMoney.scale(original - share));
        });
        return new ChargeShare(movedBroker, movedMisc, moved, sourceAfter);
    }

    /** What moved with a take, and what stays on the source lot's breakdown by code. */
    public record ChargeShare(double brokerCharges, double miscCharges, Map<String, Double> breakup,
                              Map<String, Double> sourceBreakup) {
    }

    private static RemainingCharges remainingCharges(AssetEntity lot, SaleApportionment.LotFacts lotFacts) {
        Map<String, Double> originalBreakup = lotFacts.buyBreakup(lot);
        Map<String, Double> remainingBreakup = new LinkedHashMap<>();
        if (!originalBreakup.isEmpty()) {
            Map<String, Double> taken = lot.getId() == null ? Map.of() : lotFacts.buyChargesTaken(lot);
            originalBreakup.forEach((code, originalAmount) -> {
                double original = originalAmount == null ? 0.0 : originalAmount;
                remainingBreakup.put(code, TMoney.scale(original - taken.getOrDefault(code, 0.0)));
            });
        }
        double remainingBroker = TMoney.scale(lot.getBrokerCharges() - lot.getAllocatedBuyCharges());
        double remainingMisc = TMoney.scale(lot.getMiscCharges() - lot.getAllocatedBuyMiscCharges());
        return new RemainingCharges(originalBreakup, remainingBreakup, remainingBroker, remainingMisc);
    }

    private record RemainingCharges(Map<String, Double> originalBreakup, Map<String, Double> remainingBreakup,
                                    double remainingBroker, double remainingMisc) {
    }
}
