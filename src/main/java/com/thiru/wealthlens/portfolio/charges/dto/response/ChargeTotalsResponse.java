package com.thiru.wealthlens.portfolio.charges.dto.response;

import java.util.List;

/**
 * What the charge history adds up to over the same filters, so a page of the history can be shown beside totals of all of it (W-648).
 *
 * @param charges       how many charge rows the totals cover
 * @param withoutFigure how many of them the engine has no figure for: their charge is not known, and the totals do not hold it
 * @param turnover      what the trades were worth, those without a figure included (W-768)
 * @param turnoverWithoutFigure how much of it is theirs: a rate of the charges is on the rest
 * @param byCode        one row a charge code, the largest amount first
 */
public record ChargeTotalsResponse(long charges, long withoutFigure, double totalCharges, double turnover, double turnoverWithoutFigure,
        List<ChargeCodeTotal> byCode) {

    public ChargeTotalsResponse {
        byCode = List.copyOf(byCode);
    }
}
