package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.input.UnusedCapitalLoss;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * The capital losses a draft's year leaves for later years (W-964).
 *
 * @param revision the draft's revision
 * @param returnDueOn the day the return must be filed by for this year's loss to be carried
 * @param losses what is left, by the year it arose, oldest first; none where nothing is
 * @param coarse whether any onboarding step is still unanswered
 * @param says while coarse, the year's sentence saying so
 * @param notIncluded what the figures do not take into account
 */
public record LossesToCarry(int revision, LocalDate returnDueOn, List<Loss> losses, boolean coarse, Optional<String> says,
        List<String> notIncluded) {

    public LossesToCarry {
        losses = List.copyOf(losses);
        notIncluded = List.copyOf(notIncluded);
    }

    /**
     * One year's loss.
     *
     * @param arose the tax year it arose in, such as {@code 2026-27}
     * @param shortTerm what may be set off against any later gain
     * @param longTerm what may be set off against later long-term gains alone
     * @param lastUsableIn the last tax year it may be used in
     */
    public record Loss(String arose, Money shortTerm, Money longTerm, String lastUsableIn) {

        static Loss of(UnusedCapitalLoss loss) {
            return new Loss(loss.arose().label(), loss.shortTerm(), loss.longTerm(), loss.lastUsableIn().label());
        }
    }
}
