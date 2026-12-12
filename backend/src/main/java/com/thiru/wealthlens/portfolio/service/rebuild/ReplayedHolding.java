package com.thiru.wealthlens.portfolio.service.rebuild;

import com.thiru.wealthlens.portfolio.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import java.util.List;
import java.util.Map;

/**
 * A holding as its entries make it: every lot, sold out or not, each with its buy transaction's id as its own, and each sale's
 * rows in lot order.
 *
 * @param rowsBySale each replayed sale's rows, by the sale's transaction id
 * @param refusedSales each sale the replay could not take from the lots it held, with the reason, by the sale's transaction id
 */
public record ReplayedHolding(List<AssetEntity> lots, Map<String, List<TradeOutcomeContext>> rowsBySale,
        Map<String, String> refusedSales) {

    public ReplayedHolding {
        lots = List.copyOf(lots);
        rowsBySale = Map.copyOf(rowsBySale);
        refusedSales = Map.copyOf(refusedSales);
    }
}
