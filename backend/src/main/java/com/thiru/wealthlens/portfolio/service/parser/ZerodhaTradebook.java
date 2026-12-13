package com.thiru.wealthlens.portfolio.service.parser;

import com.thiru.wealthlens.portfolio.dto.BrokerTrade;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;

/**
 * Reads a Zerodha tradebook, equity or mutual fund, exactly as the owner's sample exports write it (W-440c1, D-1058;
 * {@code plans/W-440.md} §3): the sheet, header and row rules of {@link TradebookSheet}, and each cell as below. Strict until the owner
 * eases it (D-1057 C3a).
 */
public final class ZerodhaTradebook {

    static final List<String> HEADER = List.of("Symbol", "ISIN", "Trade Date", "Exchange", "Segment", "Series", "Trade Type",
            "Auction", "Quantity", "Price", "Trade ID", "Order ID", "Order Execution Time");

    private static final Set<String> EXCHANGES = Set.of("NSE", "BSE");

    /** The series each segment's rows carry in the samples: equity on NSE {@code EQ}, on BSE {@code B}; funds none. */
    private static final Map<String, Set<String>> SERIES = Map.of("EQ", Set.of("EQ", "B"), "MF", Set.of(""));

    private static final Map<String, AssetType> SEGMENTS = Map.of("EQ", AssetType.EQUITY, "MF", AssetType.MUTUAL_FUND);

    private static final Map<String, TransactionType> SIDES = Map.of("buy", TransactionType.BUY, "sell", TransactionType.SELL);

    private ZerodhaTradebook() {
    }

    public static List<BrokerTrade> read(InputStream file) {
        return TradebookSheet.read(file, "Zerodha tradebook", List.of(new TradebookLayout<>(HEADER, Set.of(), ZerodhaTradebook::trade)));
    }

    private static BrokerTrade trade(TradebookRow row) {
        String symbol = row.required("Symbol");
        String isin = row.required("ISIN");
        LocalDate tradeDate = date(row);
        String exchange = row.oneOf("Exchange", EXCHANGES);
        String segment = row.oneOf("Segment", SEGMENTS.keySet());
        row.oneOf("Series", SERIES.get(segment));
        TransactionType side = SIDES.get(row.oneOf("Trade Type", SIDES.keySet()));
        requireNoAuction(row);
        AssetType assetType = SEGMENTS.get(segment);
        double quantity = row.quantity("Quantity", assetType);
        double price = row.positive("Price");
        row.required("Trade ID");
        String orderId = row.required("Order ID");
        return new BrokerTrade(row.number(), symbol, InstrumentAliasKind.ISIN, isin, tradeDate, exchange, assetType, side, quantity,
                price, orderId, executedAt(row, tradeDate), null, TradeNature.DELIVERY, null);
    }

    private static LocalDate date(TradebookRow row) {
        String value = row.required("Trade Date");
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException notADate) {
            throw row.refused("Trade Date", value, "the tradebook writes a date as yyyy-MM-dd");
        }
    }

    private static LocalDateTime executedAt(TradebookRow row, LocalDate tradeDate) {
        String value = row.required("Order Execution Time");
        LocalDateTime executedAt;
        try {
            executedAt = LocalDateTime.parse(value);
        } catch (DateTimeParseException notATime) {
            throw row.refused("Order Execution Time", value, "the tradebook writes a time as yyyy-MM-ddTHH:mm:ss");
        }
        if (!executedAt.toLocalDate().equals(tradeDate)) {
            throw row.refused("Order Execution Time", value, "not on the row's Trade Date " + tradeDate);
        }
        return executedAt;
    }

    private static void requireNoAuction(TradebookRow row) {
        Cell cell = row.cell("Auction");
        if (cell == null || cell.getCellType() != CellType.BOOLEAN || cell.getBooleanCellValue()) {
            throw row.refused("Auction", cell, "only a non-auction trade (false) is imported until auction trades are ruled on");
        }
    }
}
