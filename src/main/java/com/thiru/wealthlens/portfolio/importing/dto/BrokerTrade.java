package com.thiru.wealthlens.portfolio.importing.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSettlement;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * One trade as a broker's export writes it, every cell already checked (W-440c1 – W-440c3): the instrument still by the file's own
 * value, resolved to the app's stock code only through the registry (W-440b).
 *
 * @param row            the sheet's row number, as the owner sees it in the file
 * @param instrumentKind what the file names the instrument by: Zerodha an ISIN, Upstox its scrip code
 * @param price          the price per unit; for an Upstox fund, its {@code Amount} over its units (D-1057 C6a)
 * @param orderId        the broker's order id; Upstox's statements name none
 * @param executedAt     the row's execution time, local to India (D-1057 C11a); midnight where the file writes no time
 * @param unitDecimals   the decimals the file rounds units to, when it rounds them (Upstox's 2025-26 fund statement: 2); null when
 *                       its units are the holding's own
 * @param settlement     how the row says the trade was settled; only Zerodha's files say (W-540q8)
 */
public record BrokerTrade(int row, String name, InstrumentAliasKind instrumentKind, String instrument, LocalDate tradeDate,
        String exchange, AssetType assetType, TransactionType side, double quantity, double price, String orderId,
        LocalDateTime executedAt, Integer unitDecimals, TradeNature tradeNature, String product,
        TradeSettlement settlement) {
}
