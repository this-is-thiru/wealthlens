package com.thiru.wealthlens.portfolio.profitloss.dto.analytics;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.Underlying;
import java.util.List;

/**
 * How much of what the user paid is in one thing, whatever it was bought as (W-785).
 *
 * @param underlying null for the funds nobody has said the holding of yet
 * @param unknownCostStocks the stocks whose cost is not known, which add nothing to the amounts
 */
public record UnderlyingAllocation(Underlying underlying, double investedRupees, double percentage, List<String> unknownCostStocks) {
}
