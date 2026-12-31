package com.thiru.wealthlens.tax.engine.pipeline;

import com.thiru.wealthlens.tax.engine.input.UnusedCapitalLoss;
import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.List;
import java.util.Map;

/**
 * Each head's loss brought into the year and left to carry out of it, as amounts — r.164(2)(b) and (d) of the
 * Income-tax Rules, 2026 bar a form on either, and before W-090c1b2 (D-528) both were only trace text.
 *
 * <p>A loss is under the head its carry-forward row sets it off against. Brought forward is what the law still carries
 * into the year — within its span and, where the row asks, determined in a return filed in time — before set-off,
 * including a portion the new regime then deems given full effect to. To carry forward is this year's loss left and
 * each carried-in loss still carried. A capital or intraday loss of the year whose return is late is not carried (S2 s.121; 1961
 * s.80); it is stated as lapsed instead (W-630).
 *
 * @param broughtForward each head's loss brought forward, nil or more; a head the set-off did not read is absent
 * @param toCarryForward each head's loss left to carry forward, nil or more; a head the set-off did not read is absent
 * @param lapsed each head's loss of the year that a late return ends, nil or more; a head the set-off did not read is absent
 * @param capitalLosses the capital loss left to carry forward by the year it arose, oldest first (W-964)
 */
public record LossesAcrossYears(Map<HeadCode, Money> broughtForward, Map<HeadCode, Money> toCarryForward,
        Map<HeadCode, Money> lapsed, List<UnusedCapitalLoss> capitalLosses) {

    /** No losses recorded: a set-off value built without them, whose reads throw for every head. */
    public static final LossesAcrossYears NONE = new LossesAcrossYears(Map.of(), Map.of(), Map.of());

    /** Losses by head alone, as a hand-built test value is; the set-off node always records the capital losses by year. */
    public LossesAcrossYears(Map<HeadCode, Money> broughtForward, Map<HeadCode, Money> toCarryForward, Map<HeadCode, Money> lapsed) {
        this(broughtForward, toCarryForward, lapsed, List.of());
    }

    public LossesAcrossYears {
        if (broughtForward == null || toCarryForward == null || lapsed == null) {
            throw new IllegalArgumentException("LossesAcrossYears needs its three maps; pass empty ones");
        }
        requireNotNegative(broughtForward, "brought forward");
        requireNotNegative(toCarryForward, "to carry forward");
        requireNotNegative(lapsed, "lapsed");
        broughtForward = Map.copyOf(broughtForward);
        toCarryForward = Map.copyOf(toCarryForward);
        lapsed = Map.copyOf(lapsed);
        capitalLosses = List.copyOf(capitalLosses);
    }

    private static void requireNotNegative(Map<HeadCode, Money> losses, String what) {
        losses.forEach((head, loss) -> {
            if (loss.isLessThan(Money.ZERO)) {
                throw new IllegalArgumentException("A loss " + what + " is nil or more, but under " + head + " was "
                        + loss);
            }
        });
    }
}
