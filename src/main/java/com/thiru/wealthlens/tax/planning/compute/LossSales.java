package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.List;
import java.util.Optional;

/**
 * What the losses in some holdings would do to a year's tax (W-960). Nothing of any sale is kept, and nothing here says to make one.
 *
 * @param revision the draft's revision the sales were tried on
 * @param before the year as it stands
 * @param sales each holding sold by itself, in the order asked for
 * @param together every one of them sold
 * @param coarse whether any onboarding step is still unanswered
 * @param says while coarse, the year's sentence saying so
 * @param notIncluded what the figures do not take into account
 */
public record LossSales(int revision, DraftWhatIf.Side before, List<OneSale> sales, AllSales together, boolean coarse, Optional<String> says,
        List<String> notIncluded) {

    public LossSales {
        sales = List.copyOf(sales);
        notIncluded = List.copyOf(notIncluded);
    }

    /** What a sale's loss does this year, in the regime the person stands in. */
    public enum LossUse {
        /** The bill falls, by ₹10 or more: less is rounding. */
        CUTS_TAX,
        /** It is set against gains, and the bill stays: those gains bore no tax this year anyway. */
        MEETS_UNTAXED_GAINS,
        /** No gain of the year is there to take it. */
        LEFT_OVER,
        /** The sale makes no loss. */
        NO_LOSS
    }

    /**
     * One holding sold by itself.
     *
     * @param sale its figures, as a tried sale gives them
     * @param gain its lots' gains together; below nil for a loss
     * @param lossSetOff how much of its loss the year's gains take
     * @param lossLeft how much they do not
     */
    public record OneSale(String stockCode, BrokerName brokerName, SaleWhatIf.Sale sale, Money gain, Money lossSetOff, Money lossLeft,
            LossUse use) {
    }

    /**
     * Every holding sold, whose saving can be less than the sales' own savings added up.
     *
     * @param lossLeft how much of the year's capital loss no gain takes, any other sale's included
     */
    public record AllSales(DraftWhatIf.Side after, DraftWhatIf.Change change, Money lossLeft) {
    }
}
