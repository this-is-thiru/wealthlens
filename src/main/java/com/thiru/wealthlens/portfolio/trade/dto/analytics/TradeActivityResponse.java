package com.thiru.wealthlens.portfolio.trade.dto.analytics;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.StockRealisedProfit;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * What a user's recorded trades add up to, over all time or between two dates, so a page can show the totals without fetching every
 * trade (W-649). Voided and held trades are not recorded trades. A bonus or demerger entry counts as a trade and adds no rupees: no
 * money was paid for it.
 *
 * @param firstTradeOn        the first trade counted, left out of the answer when there is none
 * @param profitByStock       delivery sales of the period, the largest profit first; squared-off trades never reach a holding and are in
 *                            {@code intradayProfitByStock}
 * @param stocksWithoutProfit stocks left out of {@code profitByStock} because what some of the sold shares cost is not known
 * @param intradayProfitByStock the period's squared-off intraday days, the largest profit first (W-838)
 * @param stocksNotSquaredOff stocks with an intraday day whose bought and sold shares differ; that day is in no profit
 * @param stockNames          the name on file of each stock in {@code stocksWithoutProfit} and {@code stocksNotSquaredOff}, by its code; one
 *                            with no name on file is absent (W-840)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TradeActivityResponse(long buys, long sells, double boughtRupees, double soldRupees, double chargesRupees,
                                    LocalDate firstTradeOn, List<TradeActivityGroup> byBroker, List<TradeActivityGroup> byExchange,
                                    List<TradeActivityGroup> byAssetType, List<TradesByKind> byInstrumentKind,
                                    List<TradeActivityGroup> byMonth,
                                    List<StockRealisedProfit> profitByStock, List<String> stocksWithoutProfit,
                                    List<IntradayStockProfit> intradayProfitByStock, List<String> stocksNotSquaredOff,
                                    Map<String, String> stockNames) {
}
