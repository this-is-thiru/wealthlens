package com.thiru.wealthlens.portfolio.trade.dto;

/** The rows clearing a user's whole portfolio would delete, by table (W-745). */
public record UserRecordCounts(
        long lots,
        long tradeOutcomes,
        long transactions,
        long tradeAmendments,
        long profitAndLossYears,
        long pendingTrades,
        long heldTrades,
        long holdingCorrections,
        long securityMovements,
        long custodyTransfers,
        long userCharges,
        long chargeAccounts,
        long brokerImportStarts,
        long coveredPeriods,
        long appliedCorporateActions,
        long corporateActionWatermarks,
        long accountHolders) {
}
