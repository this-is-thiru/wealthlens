package com.thiru.wealthlens.portfolio.event.service;

import com.thiru.wealthlens.portfolio.event.dto.SplitRatio;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;

/**
 * Whole new shares given on the running total of one holder's lots, as a depository credits them (W-475, W-573). A new share made
 * up of several lots' part-shares carries each part's cost, and its cost rests on the weakest of them; only a last part-share that
 * completes no share leaves its cost out. One calculation for a demerger and a merger, so the two cannot differ (W-540q5).
 */
final class WholeShareAllotment {

    /** What one lot completes: no share at all when its part only waits for the next lot's. */
    record Shares(double quantity, double price, CostEvidence costEvidence) {
    }

    private final SplitRatio ratio;
    private double held;
    private double allotted;
    private double costWaiting;
    private CostEvidence evidenceWaiting = CostEvidence.COMPLETE;

    WholeShareAllotment(SplitRatio ratio) {
        this.ratio = ratio;
    }

    /** The shares completed by the next lot, in the order the lots were acquired. */
    Shares next(double quantity, double costPerNewShare, CostEvidence evidence) {
        held += quantity;
        double entitled = ratio.quantityAfter(held);
        double whole = Math.floor(entitled);
        double completed = whole - allotted;
        allotted = whole;
        costWaiting += ratio.quantityAfter(quantity) * costPerNewShare;
        evidenceWaiting = evidenceWaiting.weaker(evidence);
        if (completed <= 0) {
            return new Shares(0, 0, evidenceWaiting);
        }
        double partLeft = entitled - whole;
        double costOfPartLeft = partLeft * costPerNewShare;
        Shares shares = new Shares(completed, (costWaiting - costOfPartLeft) / completed, evidenceWaiting);
        costWaiting = costOfPartLeft;
        evidenceWaiting = partLeft > 0 ? evidence : CostEvidence.COMPLETE;
        return shares;
    }
}
