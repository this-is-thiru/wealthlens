package com.thiru.wealthlens.portfolio.trade.dto;

import java.util.Optional;

/**
 * One stock's intraday trades of one holder at one broker on one day, and what they earned (W-838).
 *
 * @param soldRupees what the sales fetched, charges apart
 * @param profitRupees sales less purchases less charges; empty while the day is not squared off, being neither a profit nor a loss
 */
public record IntradayDayProfit(String stockCode, double soldRupees, Optional<Double> profitRupees) {
}
