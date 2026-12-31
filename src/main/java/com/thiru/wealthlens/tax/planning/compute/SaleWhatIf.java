package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * What a sale would do to a year's tax, made now or once its units are long-term (W-957, W-958). The sale is only tried: nothing of it is
 * kept, and nothing here says whether to make it.
 *
 * @param revision the draft's revision the sale was tried on
 * @param before the year as it stands
 * @param sale the sale on the day asked for
 * @param waiting the same sale on the first day all of its units are long-term
 * @param coarse whether any onboarding step is still unanswered
 * @param says while coarse, the year's sentence saying so
 * @param notIncluded what the figures do not take into account
 */
public record SaleWhatIf(int revision, DraftWhatIf.Side before, Sale sale, Waiting waiting, boolean coarse, Optional<String> says,
        List<String> notIncluded) {

    public SaleWhatIf {
        notIncluded = List.copyOf(notIncluded);
    }

    /**
     * One sale and the year with it.
     *
     * @param lots what it takes from each purchase, the oldest first, each with its own gain and term
     * @param saleValue the price times the units
     * @param charges what the sale itself is charged
     * @param chargesPriced whether the rate cards on file priced it in full; where not, {@code charges} is short
     * @param after the year with the sale made
     * @param change the bill after less the bill before
     * @param leftInHand the sale value less the charges and the change in the bill, in the regime the person stands in
     * @param fundSharesFrom the earlier year, such as {@code 2025-2026}, whose holdings shares the fund's tax was estimated from, since
     *     the year's own are not registered; empty where nothing was estimated
     */
    public record Sale(LocalDate soldOn, List<RealisedSale> lots, Money saleValue, Money charges, boolean chargesPriced,
            DraftWhatIf.Side after, DraftWhatIf.Change change, Money leftInHand, Optional<String> fundSharesFrom) {

        public Sale {
            lots = List.copyOf(lots);
        }
    }

    /**
     * The same units at the same price, sold once all of them are long-term.
     *
     * @param longTermFrom the first day all of them are; empty where there is none, or the year deciding it has no rules yet
     * @param sale the sale on that day; empty where it is no later than the one asked for, or cannot be tried
     * @param says why there is no sale to compare; empty where there is one
     */
    public record Waiting(Optional<LocalDate> longTermFrom, Optional<Sale> sale, Optional<String> says) {
    }
}
