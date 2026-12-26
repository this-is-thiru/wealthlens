package com.thiru.wealthlens.portfolio.holding.dto;

/**
 * What merging one account holder into another would do (W-746): the rows that would name {@code intoId}, by table, and those the
 * merge leaves naming the holder it removes.
 */
public record AccountHolderMergeEffect(String mergedId, String intoId, Moved moved, LeftBehind leftBehind) {

    public record Moved(long lots, long transactions, long tradeOutcomes, long pendingTrades, long coveredPeriods, long brokerImportStarts,
            long securityMovements, long custodyTransfers, long appliedCorporateActions, long userCharges, long chargeAccounts) {
    }

    /** Rows {@code AccountHolderMoved} has no listener for: a year's profit and loss, a held trade and a holding correction. */
    public record LeftBehind(long profitAndLossYears, long heldTrades, long holdingCorrections) {
    }
}
