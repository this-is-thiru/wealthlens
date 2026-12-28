package com.thiru.wealthlens.portfolio.importing.service.parser;

import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerCredit;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerTrade;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerTradebook;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSettlement;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;

/**
 * Reads Upstox's trade statements in the three layouts of the owner's samples (W-440c2, W-440c3; D-1059, D-1060; {@code plans/W-440.md (tag docs-history-m6)}
 * §3): C, equity (2022-23); A, funds with units to 3 decimals (2023-24); B, funds with units and NAV to 2 decimals (2025-26). Each
 * by the sheet, header and row rules of {@link TradebookSheet}, and each cell as its sample writes it. Upstox names no order, so a
 * trade carries none; its instrument is its scrip code, registered for UPSTOX (W-440b). Every sample lists the newest day first, and
 * within a day the earliest trade first; a row dated after the one above it is refused, and the trades are returned oldest first.
 * The 2024-25 statement writes shares and funds together in layout B, so there a row is read by its {@code Segment}; a purchase
 * with neither trade number nor time is an allotment, returned as a credit (W-540q8).
 */
public final class UpstoxTradebook {

    static final List<String> EQUITY_HEADER = List.of("Date", "Company", "Amount", "Exchange", "Segment", "Scrip Code",
            "Instrument Type", "Trade Num", "Trade Time", "Side", "Quantity", "Price");

    static final List<String> FUND_HEADER_A = List.of("Date", "Company", "Amount", "Exchange", "Segment", "Scrip Code",
            "Instrument Type", "Trade Num", "Trade Time", "Side", "Quantity", "Price", "Multiply", "Strike Price", "Expiry");

    static final List<String> FUND_HEADER_B = List.of("Date", "Company", "Amount", "Exchange", "Segment", "Scrip Code",
            "Instrument Type", "Strike Price", "Expiry", "Trade Num", "Trade Time", "Side", "Quantity", "Price");

    /** The one row below the trades the 2025-26 statement carries. */
    static final String TRANSITION_NOTICE = "From 19-Jul-2025, our Broking operations were transitioned from RKSV Commodities India"
            + " Pvt. Ltd. to Upstox Securities Pvt. Ltd.";

    /** {@code Buy} as every layout writes it; {@code Sell} as the 2025-26 statement writes it. */
    private static final Map<String, TransactionType> SIDES = Map.of("Buy", TransactionType.BUY, "Sell", TransactionType.SELL);

    private static final Set<String> EQUITY_EXCHANGES = Set.of("NSE", "BSE");

    /** What the company name of a sovereign gold bond holds; every other cell of its row is written as a share's. */
    private static final String GOLD_BOND_NAME = "GOLDBONDS";

    /** The 2024-25 statement's time on a sale to the company, which has no trading time. */
    private static final String NO_TRADING_TIME = "00:00";

    /** Half a paisa: an equity {@code Amount} is written to the paisa, and equals quantity × price on every row of its sample. */
    private static final double HALF_PAISA = 0.005;

    /** A fund trade's venue as recorded (D-1057 C10a): the statements write {@code BMF}, and D-826 accepts NSE or BSE only. */
    private static final String FUND_EXCHANGE = "BSE";

    /** The 2025-26 statement writes units to 2 decimals, and its {@code Amount} is not units × NAV on any row (§3 finding 2). */
    private static final int LAYOUT_B_UNIT_DECIMALS = 2;

    private UpstoxTradebook() {
    }

    public static BrokerTradebook read(InputStream file, boolean allowEmpty) {
        List<Row> newestFirst = new ArrayList<>(TradebookSheet.read(file, "Upstox trade statement", List.of(
                new TradebookLayout<>(EQUITY_HEADER, Set.of(), UpstoxTradebook::equity),
                new TradebookLayout<>(FUND_HEADER_A, Set.of(), row -> new TradeRow(fund(row, null))),
                new TradebookLayout<>(FUND_HEADER_B, Set.of(TRANSITION_NOTICE), UpstoxTradebook::shareOrFund)), allowEmpty));
        for (int index = 1; index < newestFirst.size(); index++) {
            Row row = newestFirst.get(index);
            if (row.date().isAfter(newestFirst.get(index - 1).date())) {
                throw FileRefusal.atCell(row.number(), "Date", "Row " + row.number() + ", Date: " + row.date() + " is after the row above it;"
                        + " an Upstox statement lists the newest trade first");
            }
        }
        // Oldest day first; within a day the file's own order, which is oldest first (the 2022-23 sample's one day with two trades
        // lists 10:46:58 above 10:47:02); a stable sort keeps it
        newestFirst.sort(Comparator.comparing(Row::date));
        List<BrokerTrade> trades = new ArrayList<>();
        List<BrokerCredit> credits = new ArrayList<>();
        for (Row row : newestFirst) {
            switch (row) {
                case TradeRow(BrokerTrade trade) -> trades.add(trade);
                case CreditRow(BrokerCredit credit) -> credits.add(credit);
            }
        }
        return new BrokerTradebook(trades, credits);
    }

    private static Row shareOrFund(TradebookRow row) {
        if ("MF".equals(row.oneOf("Segment", Set.of("EQ", "MF")))) {
            return new TradeRow(fund(row, LAYOUT_B_UNIT_DECIMALS));
        }
        requireNoDerivative(row);
        return equity(row);
    }

    private static Row equity(TradebookRow row) {
        LocalDate tradeDate = date(row);
        String company = row.required("Company");
        String exchange = row.oneOf("Exchange", EQUITY_EXCHANGES);
        row.oneOf("Segment", Set.of("EQ"));
        String scripCode = row.required("Scrip Code");
        row.oneOf("Instrument Type", Set.of("Equity"));
        AssetType assetType = company.contains(GOLD_BOND_NAME) ? AssetType.GOLD_BOND : AssetType.EQUITY;
        TransactionType side = SIDES.get(row.oneOf("Side", SIDES.keySet()));
        double quantity = row.quantity("Quantity", AssetType.EQUITY);
        double price = row.positive("Price");
        double amount = row.number("Amount");
        if (Math.abs(amount - quantity * price) >= HALF_PAISA) {
            throw row.refused("Amount", amount, "not Quantity × Price (" + quantity * price + "), as every row of this layout is");
        }
        if (side == TransactionType.BUY && row.text("Trade Num").isBlank() && row.text("Trade Time").isBlank()) {
            return new CreditRow(new BrokerCredit(row.number(), company, InstrumentAliasKind.SCRIP_CODE, scripCode, tradeDate, quantity,
                    price, MovementReasonCode.IPO_CREDIT, assetType));
        }
        row.required("Trade Num");
        return new TradeRow(new BrokerTrade(row.number(), company, InstrumentAliasKind.SCRIP_CODE, scripCode, tradeDate, exchange,
                assetType, side, quantity, price, null, LocalDateTime.of(tradeDate, time(row, side)), null, TradeNature.DELIVERY, null,
                TradeSettlement.NETTED));
    }

    /** A fund row: its money is its {@code Amount}, the price recorded is that over its units (D-1057 C6a). */
    private static BrokerTrade fund(TradebookRow row, Integer unitDecimals) {
        LocalDate tradeDate = date(row);
        String company = row.required("Company");
        double amount = row.positive("Amount");
        row.oneOf("Exchange", Set.of("BMF"));
        row.oneOf("Segment", Set.of("MF"));
        String scripCode = row.required("Scrip Code");
        row.oneOf("Instrument Type", Set.of("MF"));
        row.oneOf("Trade Num", Set.of(""));
        row.oneOf("Trade Time", Set.of(""));
        TransactionType side = SIDES.get(row.oneOf("Side", SIDES.keySet()));
        double units = row.quantity("Quantity", AssetType.MUTUAL_FUND);
        row.positive("Price");
        requireNoDerivative(row);
        if (row.header().contains("Multiply")) {
            requireNumber(row, "Multiply", 1);
        }
        return new BrokerTrade(row.number(), company, InstrumentAliasKind.SCRIP_CODE, scripCode, tradeDate, FUND_EXCHANGE,
                AssetType.MUTUAL_FUND, side, units, amount / units, null, tradeDate.atStartOfDay(), unitDecimals, TradeNature.DELIVERY, null,
                TradeSettlement.NETTED);
    }

    private static void requireNoDerivative(TradebookRow row) {
        requireNumber(row, "Strike Price", 0);
        row.oneOf("Expiry", Set.of(""));
    }

    private static void requireNumber(TradebookRow row, String column, double expected) {
        double value = row.number(column);
        if (value != expected) {
            throw row.refused(column, value, "every row of the statement writes " + expected);
        }
    }

    /** A whole day number in a cell formatted as a date, as the samples write it ({@code dd-MM-yyyy}). */
    private static LocalDate date(TradebookRow row) {
        Cell cell = row.cell("Date");
        if (cell == null || cell.getCellType() != CellType.NUMERIC || !DateUtil.isCellDateFormatted(cell)
                || cell.getNumericCellValue() != Math.rint(cell.getNumericCellValue())) {
            throw row.refused("Date", cell, "the statement writes a date as a date cell holding a whole day");
        }
        return cell.getLocalDateTimeCellValue().toLocalDate();
    }

    private static LocalTime time(TradebookRow row, TransactionType side) {
        String value = row.required("Trade Time");
        if (side == TransactionType.SELL && NO_TRADING_TIME.equals(value)) {
            return LocalTime.MIDNIGHT;
        }
        if (value.length() != "HH:mm:ss".length()) {
            throw row.refused("Trade Time", value, "the statement writes a time as HH:mm:ss");
        }
        try {
            return LocalTime.parse(value);
        } catch (DateTimeParseException notATime) {
            throw row.refused("Trade Time", value, "the statement writes a time as HH:mm:ss");
        }
    }

    private sealed interface Row permits TradeRow, CreditRow {

        int number();

        LocalDate date();
    }

    private record TradeRow(BrokerTrade trade) implements Row {

        @Override
        public int number() {
            return trade.row();
        }

        @Override
        public LocalDate date() {
            return trade.tradeDate();
        }
    }

    private record CreditRow(BrokerCredit credit) implements Row {

        @Override
        public int number() {
            return credit.row();
        }

        @Override
        public LocalDate date() {
            return credit.statementDate();
        }
    }
}
