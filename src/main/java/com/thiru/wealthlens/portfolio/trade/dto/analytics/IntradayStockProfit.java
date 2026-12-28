package com.thiru.wealthlens.portfolio.trade.dto.analytics;

/**
 * What one stock's squared-off intraday days earned after charges (W-838).
 *
 * @param stockName the name on file, null while there is none
 * @param days how many days are counted, each broker's and each holder's apart
 */
public record IntradayStockProfit(String stockCode, String stockName, long days, double soldRupees, double profitRupees) {
}
