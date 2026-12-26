package com.thiru.wealthlens.portfolio.charges.dto.response;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.util.Optional;

/**
 * What a trade costs at one broker (W-771).
 *
 * @param sellingCharges on a purchase, what selling it all at the same price on the same day would be charged; empty on any other event, and
 *                       where either trade's charge is not known
 * @param breakEvenPrice the price of one unit that covers both charges, empty as {@code sellingCharges} is. A sale at that price is itself
 *                       charged a little more than one at the price bought, which is left out
 */
public record BrokerComparison(BrokerName brokerName, ChargeBreakdownResponse charges, Optional<Double> sellingCharges,
        Optional<Double> breakEvenPrice) {
}
