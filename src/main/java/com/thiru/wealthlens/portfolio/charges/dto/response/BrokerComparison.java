package com.thiru.wealthlens.portfolio.charges.dto.response;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.util.Optional;

/**
 * What a trade costs at one broker (W-771).
 *
 * @param sellingCharges on a purchase, what selling it all at the same price on the same day would be charged; empty on any other event, and
 *                       where either trade's charge is not known
 * @param buyingCharges on a sale that states its lots, what buying them was charged at this broker, each on its own day's rates; empty on any
 *                      other event, and where a charge is not known (W-846)
 * @param breakEvenPrice the sale price from which there is no loss after the charges of both sides. Absent if the sale cannot be repriced reliably
 */
public record BrokerComparison(BrokerName brokerName, ChargeBreakdownResponse charges, Optional<Double> sellingCharges,
        Optional<Double> buyingCharges, Optional<Double> breakEvenPrice) {
}
