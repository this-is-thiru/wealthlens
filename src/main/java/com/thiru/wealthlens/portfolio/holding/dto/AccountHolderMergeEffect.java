package com.thiru.wealthlens.portfolio.holding.dto;

/**
 * What merging one account holder into another would do (W-746): the rows that would name {@code intoId}, by table. A year of profit and
 * loss both holders have becomes one (W-750).
 */
public record AccountHolderMergeEffect(String mergedId, String intoId, Moved moved) {

    public record Moved(long lots, long transactions, long tradeOutcomes, long pendingTrades, long coveredPeriods, long brokerImportStarts,
            long securityMovements, long custodyTransfers, long appliedCorporateActions, long userCharges, long chargeAccounts,
            long profitAndLossYears, long heldTrades, long holdingCorrections) {
    }
}
