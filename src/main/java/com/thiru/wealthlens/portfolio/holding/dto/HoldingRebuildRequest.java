package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** The holding to rebuild: a stock at a broker for one account holder (W-540d2a). */
public record HoldingRebuildRequest(@NotBlank String stockCode, @NotNull BrokerName brokerName, @NotBlank String accountHolderId) {
}
