package com.thiru.wealthlens.portfolio.profitloss.dto.analytics;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.Underlying;
import java.util.List;
import java.util.Map;

/**
 * How much of what the user paid is in one thing, whatever it was bought as (W-785).
 *
 * @param underlying null for the funds nobody has said the holding of yet
 * @param unknownCostStocks the stocks whose cost is not known, which add nothing to the amounts
 * @param stockNames the names on file of {@code unknownCostStocks}, by stock code; one with no name is absent (W-845)
 */
public record UnderlyingAllocation(Underlying underlying, double investedRupees, double percentage, List<String> unknownCostStocks,
        Map<String, String> stockNames) {
}
