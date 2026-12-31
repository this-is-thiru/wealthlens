package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.List;
import java.util.Optional;

/**
 * The same sale made in a draft's year or in the next, over the tax of both (W-965). The sale is only tried: nothing of it is kept, and
 * nothing here says when to make it.
 *
 * @param revision the draft's revision the sale was tried on
 * @param nextYear the next tax year, such as {@code 2027-28}
 * @param nextYearEstimated whether that year has no law of its own yet and was worked out on this year's
 * @param noSale both years with no sale
 * @param soldThisYear the sale made in the draft's year
 * @param soldNextYear the sale made in the next
 * @param waitingSaves the two years' tax with the sale made this year, less with it made next; below nil where waiting costs tax
 * @param leftOutOfNextYear what was entered this year and taken not to happen again, in words
 * @param coarse whether any onboarding step is still unanswered
 * @param says while coarse, the year's sentence saying so
 * @param notIncluded what the figures do not take into account
 */
public record SaleAcrossYears(int revision, String nextYear, boolean nextYearEstimated, BothYears noSale, Timing soldThisYear,
        Timing soldNextYear, Money waitingSaves, List<String> leftOutOfNextYear, boolean coarse, Optional<String> says,
        List<String> notIncluded) {

    public SaleAcrossYears {
        leftOutOfNextYear = List.copyOf(leftOutOfNextYear);
        notIncluded = List.copyOf(notIncluded);
    }

    /**
     * The two years.
     *
     * @param bill both years' bills together, each in the regime the person stands in now
     */
    public record BothYears(DraftWhatIf.Side thisYear, DraftWhatIf.Side nextYear, Money bill) {

        static BothYears of(DraftWhatIf.Side thisYear, DraftWhatIf.Side nextYear) {
            return new BothYears(thisYear, nextYear, thisYear.asItStands().bill().plus(nextYear.asItStands().bill()));
        }
    }

    /**
     * The sale on one of the two days.
     *
     * @param sale the sale, its change and what it leaves in hand counted in its own year alone
     * @param years both years with it made
     * @param leftInHandOverBoth the sale value less its charges and less what it adds to the two years' bills
     */
    public record Timing(SaleWhatIf.Sale sale, BothYears years, Money leftInHandOverBoth) {

        static Timing of(SaleWhatIf.Sale sale, BothYears years, BothYears noSale) {
            return new Timing(sale, years, sale.saleValue().minus(sale.charges()).minus(years.bill().minus(noSale.bill())));
        }
    }
}
