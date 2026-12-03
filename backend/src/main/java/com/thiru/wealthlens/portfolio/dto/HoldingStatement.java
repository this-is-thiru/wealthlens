package com.thiru.wealthlens.portfolio.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * A broker's holdings statement, read and checked (W-355a, D-1181).
 *
 * @param statementDate     the day the statement says its holdings stand at
 * @param quantityDecimals  the decimals the statement writes quantities to; the app's quantity is compared at that scale (C2a)
 */
public record HoldingStatement(LocalDate statementDate, int quantityDecimals, List<BrokerHolding> holdings) {

    public HoldingStatement {
        holdings = List.copyOf(holdings);
    }
}
