package com.thiru.wealthlens.portfolio.trade.dto;

/** The rows clearing a user's whole portfolio would delete, or has deleted, by table (W-745, W-936). */
public record UserRecordCounts(
        long lots,
        long tradeOutcomes,
        long transactions,
        long tradeAmendments,
        long profitAndLossYears,
        long pendingTrades,
        long holdingCorrections,
        long securityMovements,
        long custodyTransfers,
        long userCharges,
        long chargeAccounts,
        long brokerImportStarts,
        long coveredPeriods,
        long appliedCorporateActions,
        long accountHolders) {
}
