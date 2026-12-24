package com.thiru.wealthlens.portfolio.dto;

/**
 * What a fold of one instrument's codes moved (W-532), place by place, so the owner's check after the call compares counts. A
 * second fold of the same code answers 0 everywhere.
 */
public record StockCodeFold(int lots, int transactions, int heldTrades, int saleOutcomes, int aliases, int fundShares, int bondFacts,
        int maturities, int chargeProfiles, int recordedCharges, int corporateActions, int guards, int securityMovements, int custodyTransfers) {

    /** These counts with the corporate side's, which the corporate module moves. */
    public StockCodeFold withCorporate(int movedActions, int movedGuards) {
        return new StockCodeFold(lots, transactions, heldTrades, saleOutcomes, aliases, fundShares, bondFacts, maturities, chargeProfiles,
                recordedCharges, movedActions, movedGuards, securityMovements, custodyTransfers);
    }
}
