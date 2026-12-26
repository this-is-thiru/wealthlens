package com.thiru.wealthlens.portfolio.charges.dto.request;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * One trade to price at several brokers (W-771).
 *
 * @param trade the trade, which names no broker of its own
 */
public record BrokerComparisonRequest(@NotEmpty List<@NotNull BrokerName> brokerNames, @NotNull @Valid ChargeSimulationRequest trade) {
}
