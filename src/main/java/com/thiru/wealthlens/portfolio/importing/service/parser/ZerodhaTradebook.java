package com.thiru.wealthlens.portfolio.importing.service.parser;

import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerCredit;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerTrade;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerTradebook;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSettlement;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;

/**
 * Reads a Zerodha tradebook, equity or mutual fund, exactly as the owner's sample exports write it (W-440c1, D-1058;
 * {@code plans/W-440.md (tag docs-history-m6)} §3): the sheet, header and row rules of {@link TradebookSheet}, and each cell as below. A blank-ISIN row
 * whose Trade ID and Order ID are both {@code IPO} is an IPO credit, not a trade (W-540l2); one whose ids are both {@code BUYBACK}
 * is a sale to the company, on no exchange (W-540q8). Strict until the owner eases it (D-1057 C3a).
 */
public final class ZerodhaTradebook {

    static final List<String> HEADER = List.of("Symbol", "ISIN", "Trade Date", "Exchange", "Segment", "Series", "Trade Type",
            "Auction", "Quantity", "Price", "Trade ID", "Order ID", "Order Execution Time");

    private static final Set<String> EXCHANGES = Set.of("NSE", "BSE");

    /** The series each segment's rows carry: equity {@code EQ} and {@code RR} (REIT units) on NSE, {@code A}, {@code B} and {@code T} on BSE; funds none. */
    private static final Map<String, Set<String>> SERIES = Map.of("EQ", Set.of("EQ", "RR", "A", "B", "T"), "MF", Set.of(""));

    /** BSE's trade-for-trade group ({@code sources/2026-12-24-exchange-series.md}). */
    private static final String TRADE_FOR_TRADE_SERIES = "T";

    private static final Map<String, AssetType> SEGMENTS = Map.of("EQ", AssetType.EQUITY, "MF", AssetType.MUTUAL_FUND);

    private static final Map<String, TransactionType> SIDES = Map.of("buy", TransactionType.BUY, "sell", TransactionType.SELL);

    private static final String IPO_ID = "IPO";

    private static final String BUYBACK_ID = "BUYBACK";

    /** A trade must name an exchange, and a buyback row's is written {@code UNKNOWN}; the import says NSE was recorded. */
    private static final String BUYBACK_EXCHANGE = "NSE";

    private ZerodhaTradebook() {
    }

    public static BrokerTradebook read(InputStream file, boolean allowEmpty) {
        List<Row> rows = TradebookSheet.read(file, "Zerodha tradebook",
                List.of(new TradebookLayout<>(HEADER, Set.of(), ZerodhaTradebook::row)), allowEmpty);
        List<BrokerTrade> trades = new ArrayList<>();
        List<BrokerCredit> credits = new ArrayList<>();
        for (Row row : rows) {
            if (row instanceof TradeRow trade) {
                trades.add(trade.trade());
            } else if (row instanceof CreditRow credit) {
                credits.add(credit.credit());
            }
        }
        return new BrokerTradebook(trades, credits);
    }

    private static Row row(TradebookRow row) {
        String symbol = row.required("Symbol");
        String isin = row.text("ISIN");
        if (isin.isBlank() && carriesIds(row, IPO_ID)) {
            return new CreditRow(credit(row, symbol));
        }
        if (isin.isBlank() && carriesIds(row, BUYBACK_ID)) {
            return new TradeRow(buyback(row, symbol));
        }
        return new TradeRow(trade(row));
    }

    private static BrokerTrade trade(TradebookRow row) {
        String symbol = row.required("Symbol");
        String isin = row.required("ISIN");
        LocalDate tradeDate = date(row);
        String exchange = row.oneOf("Exchange", EXCHANGES);
        String segment = row.oneOf("Segment", SEGMENTS.keySet());
        String series = row.oneOf("Series", SERIES.get(segment));
        TransactionType side = SIDES.get(row.oneOf("Trade Type", SIDES.keySet()));
        requireNoAuction(row);
        AssetType assetType = SEGMENTS.get(segment);
        double quantity = row.quantity("Quantity", assetType);
        double price = row.positive("Price");
        row.required("Trade ID");
        String orderId = row.required("Order ID");
        return new BrokerTrade(row.number(), symbol, InstrumentAliasKind.ISIN, isin, tradeDate, exchange, assetType, side, quantity,
                price, orderId, executedAt(row, tradeDate), null, TradeNature.DELIVERY, null,
                TRADE_FOR_TRADE_SERIES.equals(series) ? TradeSettlement.TRADE_FOR_TRADE : TradeSettlement.NETTED);
    }

    private static BrokerTrade buyback(TradebookRow row, String symbol) {
        LocalDate tradeDate = date(row);
        row.oneOf("Exchange", Set.of("UNKNOWN"));
        row.oneOf("Segment", Set.of("EQ"));
        row.oneOf("Series", Set.of("EQ"));
        row.oneOf("Trade Type", Set.of("sell"));
        requireNoAuction(row);
        double quantity = row.quantity("Quantity", AssetType.EQUITY);
        double price = row.positive("Price");
        return new BrokerTrade(row.number(), symbol, InstrumentAliasKind.BROKER_SYMBOL, symbol, tradeDate, BUYBACK_EXCHANGE,
                AssetType.EQUITY, TransactionType.SELL, quantity, price, null, executedAt(row, tradeDate), null, TradeNature.DELIVERY,
                null, TradeSettlement.BUYBACK);
    }

    private static BrokerCredit credit(TradebookRow row, String symbol) {
        LocalDate tradeDate = date(row);
        row.oneOf("Exchange", Set.of("NSE"));
        row.oneOf("Segment", Set.of("EQ"));
        row.oneOf("Series", Set.of("EQ"));
        row.oneOf("Trade Type", Set.of("buy"));
        requireNoAuction(row);
        double quantity = row.quantity("Quantity", AssetType.EQUITY);
        double price = row.positive("Price");
        executedAt(row, tradeDate);
        return new BrokerCredit(row.number(), symbol, InstrumentAliasKind.BROKER_SYMBOL, symbol, tradeDate, quantity, price,
                MovementReasonCode.IPO_CREDIT, AssetType.EQUITY);
    }

    private static boolean carriesIds(TradebookRow row, String id) {
        return id.equals(textCell(row.cell("Trade ID"))) && id.equals(textCell(row.cell("Order ID")));
    }

    private static String textCell(Cell cell) {
        return cell != null && cell.getCellType() == CellType.STRING ? cell.getStringCellValue() : null;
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
            throw row.refused("Auction", cellValue(cell),
                    "only a non-auction trade (false) is imported until auction trades are ruled on");
        }
    }

    private static Object cellValue(Cell cell) {
        if (cell == null) {
            return "";
        }
        if (cell.getCellType() == CellType.BOOLEAN) {
            return cell.getBooleanCellValue();
        }
        if (cell.getCellType() == CellType.STRING) {
            return cell.getStringCellValue();
        }
        return cell.getCellType() == CellType.NUMERIC ? cell.getNumericCellValue() : cell.toString();
    }

    private sealed interface Row permits TradeRow, CreditRow {
    }

    private record TradeRow(BrokerTrade trade) implements Row {
    }

    private record CreditRow(BrokerCredit credit) implements Row {
    }
}
