package com.thiru.wealthlens.portfolio.profitloss.dto.analytics;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;

/** What the sales of one stock earned after charges, from the sale rows and so with bonuses and splits counted. */
public record StockRealisedProfit(String stockCode, String stockName, AssetType assetType, long sales, double soldRupees,
                                  double profitRupees) {
}
