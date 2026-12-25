package com.thiru.wealthlens.portfolio.instrument.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * One fund's holdings shares for one tax year, as the owner copies them from its factsheet (W-437a, D-1073), in basis points:
 * 6500 is 65%. A share the fund does not hold is 0, never left out.
 */
public record InstrumentFundSharesRequest(@NotBlank String stockCode, @NotBlank String taxYear,
        @NotNull Integer listedEquityBasisPoints, @NotNull Integer debtAndMoneyMarketBasisPoints,
        @NotNull Integer exchangeTradedFundUnitsBasisPoints, @NotNull Integer exchangeTradedFundEquityBasisPoints,
        @NotNull Integer debtFundUnitsBasisPoints) {

    public FundShares shares() {
        return new FundShares(listedEquityBasisPoints, debtAndMoneyMarketBasisPoints, exchangeTradedFundUnitsBasisPoints,
                exchangeTradedFundEquityBasisPoints, debtFundUnitsBasisPoints);
    }

    /** How a report and a refusal name the row: the fund and the year. */
    public String describe() {
        return stockCode + " " + taxYear;
    }
}
