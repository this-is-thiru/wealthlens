package com.thiru.wealthlens.portfolio.trade.dto.analytics;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.StockRealisedProfit;
import java.time.LocalDate;
import java.util.List;

/**
 * What a user's recorded trades add up to, over all time or between two dates, so a page can show the totals without fetching every
 * trade (W-649). Voided and held trades are not recorded trades. A bonus or demerger entry counts as a trade and adds no rupees: no
 * money was paid for it.
 *
 * @param firstTradeOn        the first trade counted, left out of the answer when there is none
 * @param profitByStock       delivery sales of the period, the largest profit first; squared-off trades never reach a holding and are not here
 * @param stocksWithoutProfit stocks left out of {@code profitByStock} because what some of the sold shares cost is not known
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TradeActivityResponse(long buys, long sells, double boughtRupees, double soldRupees, double chargesRupees,
                                    LocalDate firstTradeOn, List<TradeActivityGroup> byBroker, List<TradeActivityGroup> byExchange,
                                    List<TradeActivityGroup> byAssetType, List<TradesByKind> byInstrumentKind,
                                    List<TradeActivityGroup> byMonth,
                                    List<StockRealisedProfit> profitByStock, List<String> stocksWithoutProfit) {
}
