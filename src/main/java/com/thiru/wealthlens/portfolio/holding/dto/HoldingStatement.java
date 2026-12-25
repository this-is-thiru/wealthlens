package com.thiru.wealthlens.portfolio.holding.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * A broker's holdings statement, read and checked (W-355a, D-1181).
 *
 * @param statementDate    the day the statement says its holdings stand at
 * @param quantityDecimals the decimals the statement writes quantities to; the app's quantity is compared at that scale (C2a)
 * @param cutsFundUnits    whether the statement writes a fund's units cut to {@code quantityDecimals} rather than as held (Upstox:
 *                         its valuation is not quantity × rate on any fund row of the sample), so a fund's units are equal when they
 *                         differ by less than one step of that scale (C5a)
 */
public record HoldingStatement(LocalDate statementDate, int quantityDecimals, boolean cutsFundUnits, List<BrokerHolding> holdings) {

    public HoldingStatement {
        holdings = List.copyOf(holdings);
    }
}
