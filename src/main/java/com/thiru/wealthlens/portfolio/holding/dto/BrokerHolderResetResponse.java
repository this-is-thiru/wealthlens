package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.util.List;

/** Rows deleted, by table, when one broker and holder's portfolio data is reset (W-586g g3, D-1473 C1). */
public record BrokerHolderResetResponse(
        String accountHolderId,
        BrokerName brokerName,
        long lots,
        long tradeOutcomes,
        long transactions,
        long tradeAmendments,
        long holdingCorrections,
        long securityMovements,
        long deletedHeldTrades,
        long pendingTrades,
        long coveredPeriods,
        long brokerImportStarts,
        long userCharges,
        long appliedCorporateActions,
        long corporateActionWatermarks,
        List<String> recomputedFinancialYears) {

    public BrokerHolderResetResponse {
        recomputedFinancialYears = List.copyOf(recomputedFinancialYears);
    }
}
