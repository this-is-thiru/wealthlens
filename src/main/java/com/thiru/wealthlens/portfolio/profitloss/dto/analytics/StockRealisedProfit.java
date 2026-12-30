package com.thiru.wealthlens.portfolio.profitloss.dto.analytics;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;

/**
 * What the sales of one stock earned after charges, from the sale rows and so with bonuses and splits counted.
 *
 * @param instrumentKind what the stock is, as on file now; null while its kind is not on file (W-913)
 */
public record StockRealisedProfit(String stockCode, String stockName, AssetType assetType, long sales, double soldRupees,
                                  double profitRupees, InstrumentKind instrumentKind) {
}
