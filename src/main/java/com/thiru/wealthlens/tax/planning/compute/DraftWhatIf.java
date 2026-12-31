package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.RegimeComparison;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.List;
import java.util.Optional;

/**
 * A year's tax before and after a change that is only tried (W-939): full computations from one read of the person's trades, so
 * the difference is the change's alone.
 *
 * @param revision the draft's revision the change was tried on
 * @param before the draft as it stands
 * @param after the draft with the change
 * @param change what the change does to the bill
 * @param coarse whether any onboarding step is still unanswered
 * @param says while coarse, the year's sentence saying so
 * @param notIncluded what the figures do not take into account
 */
public record DraftWhatIf(int revision, Side before, Side after, Change change, boolean coarse, Optional<String> says,
        List<String> notIncluded) {

    public DraftWhatIf {
        notIncluded = List.copyOf(notIncluded);
    }

    /**
     * One side, under the regime the person is in and under the one that costs least, so a saving that comes from moving regime is not
     * taken for the change's.
     *
     * @param asItStands under the regime that applies with nothing done, or the one the draft was filed under
     * @param cheapest under the regime that costs least
     * @param priced every regime open to the person with its bill
     */
    public record Side(RegimeFigures asItStands, RegimeFigures cheapest, List<RegimeComparison.Priced> priced) {

        public Side {
            priced = List.copyOf(priced);
        }
    }

    /**
     * The year under one regime.
     *
     * @param regime the regime's code
     * @param regimeName the regime in plain words
     * @param totalIncome total income, rounded
     * @param bill the tax, surcharge and cess, before anything already paid and before interest and fees
     */
    public record RegimeFigures(String regime, String regimeName, Money totalIncome, Money bill) {
    }

    /**
     * The bill after less the bill before; below nil where the change saves tax.
     *
     * @param asItStands staying in the regime each side stands on
     * @param cheapest taking the regime that costs least on each side
     */
    public record Change(Money asItStands, Money cheapest) {

        static Change between(Side before, Side after) {
            return new Change(after.asItStands().bill().minus(before.asItStands().bill()),
                    after.cheapest().bill().minus(before.cheapest().bill()));
        }

        Change plus(Change other) {
            return new Change(asItStands.plus(other.asItStands), cheapest.plus(other.cheapest));
        }
    }
}
