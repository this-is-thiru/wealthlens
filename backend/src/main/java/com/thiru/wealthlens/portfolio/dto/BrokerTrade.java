package com.thiru.wealthlens.portfolio.dto;

import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * One trade as a broker's export writes it, every cell already checked (W-440c1): the instrument still by the file's own value
 * ({@code isin}), resolved to the app's stock code only through the registry.
 *
 * @param row        the sheet's row number, as the owner sees it in the file
 * @param executedAt the row's execution time, local to India (D-1057 C11a)
 */
public record BrokerTrade(int row, String symbol, String isin, LocalDate tradeDate, String exchange, AssetType assetType,
        TransactionType side, double quantity, double price, String orderId, LocalDateTime executedAt) {
}
