package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import java.time.LocalDate;

/**
 * Projection of one stored sale row for P&amp;L exact-sum folding and cost-evidence reporting, so reading a holder's
 * year does not load {@link TradeOutcomeEntity} instances into the persistence context (W-604 p3, D-1480).
 */
public record TradeOutcomeYearRow(String id, String stockCode, double corporateActionAdjustedBuyPrice,
                                  Double buyQuantity, Double sellQuantity, double sellPrice, double totalSellValue,
                                  double netProfit, double buyBrokerCharges, double sellBrokerCharges,
                                  double buyMiscCharges, double sellMiscCharges, LocalDate sellDate,
                                  AssetType assetType, TradeSegment segment, CostEvidence costEvidence,
                                  String stockName, BrokerName brokerName, String accountHolderId) {

    public static TradeOutcomeYearRow of(TradeOutcomeEntity row) {
        return new TradeOutcomeYearRow(row.getId(), row.getStockCode(), row.getCorporateActionAdjustedBuyPrice(),
                row.getBuyQuantity(), row.getSellQuantity(), row.getSellPrice(), row.getTotalSellValue(),
                row.getNetProfit(), row.getBuyBrokerCharges(), row.getSellBrokerCharges(), row.getBuyMiscCharges(),
                row.getSellMiscCharges(), row.getSellDate(), row.getAssetType(), row.getSegment(),
                row.getCostEvidence(), row.getStockName(), row.getBrokerName(), row.getAccountHolderId());
    }
}
