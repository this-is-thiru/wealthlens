package com.thiru.wealthlens.portfolio.instrument.dto;

import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentFundSharesEntity;

/** A fund's registered shares for one tax year as the owner reads them back (W-437a). */
public record InstrumentFundSharesResponse(String stockCode, String taxYear, int listedEquityBasisPoints,
        int debtAndMoneyMarketBasisPoints, int exchangeTradedFundUnitsBasisPoints, int exchangeTradedFundEquityBasisPoints,
        int debtFundUnitsBasisPoints) {

    public static InstrumentFundSharesResponse from(InstrumentFundSharesEntity row) {
        return new InstrumentFundSharesResponse(row.getStockCode(), row.getTaxYear(), row.getListedEquityBasisPoints(),
                row.getDebtAndMoneyMarketBasisPoints(), row.getExchangeTradedFundUnitsBasisPoints(),
                row.getExchangeTradedFundEquityBasisPoints(), row.getDebtFundUnitsBasisPoints());
    }
}
