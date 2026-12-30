package com.thiru.wealthlens.portfolio.importing.service.parser;

import com.thiru.wealthlens.portfolio.holding.dto.BrokerHolding;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingStatement;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal.Reason;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.poi.UnsupportedFileFormatException;
import org.apache.poi.ooxml.POIXMLException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Reads a Zerodha Console holdings workbook exactly as the owner's 2026-12-03 sample writes it (W-355b, D-1181; {@code plans/W-355.md (tag docs-history-m6)}
 * §4): three sheets — {@code Equity}, {@code Mutual Funds} (Coin's funds) and {@code Combined} — each with a title row naming its
 * statement date, a summary, and its header and holdings from column B. The holdings are the first two sheets' rows; {@code Combined}
 * must repeat them exactly (C6a). Only what the sample shows is accepted: no discrepant or pledged quantity, whole shares.
 */
public final class ZerodhaHoldings {

    static final List<String> EQUITY_HEADER = List.of("Symbol", "ISIN", "Sector", "Quantity Available", "Quantity Discrepant",
            "Quantity Long Term", "Quantity Pledged (Margin)", "Quantity Pledged (Loan)", "Average Price", "Previous Closing Price",
            "Unrealized P&L", "Unrealized P&L Pct.");

    static final List<String> FUND_HEADER = List.of("Symbol", "ISIN", "Instrument Type", "Quantity Available", "Quantity Discrepant",
            "Quantity Pledged (Margin)", "Quantity Pledged (Loan)", "Average Price", "Previous Closing Price", "Unrealized P&L",
            "Unrealized P&L Pct.");

    /** As the sample writes it, the last column's name spelled {@code Unrealize}. */
    static final List<String> COMBINED_HEADER = List.of("Symbol", "ISIN", "Sector", "Instrument Type", "Quantity Available",
            "Quantity Discrepant", "Quantity Long Term", "Quantity Pledged (Margin)", "Quantity Pledged (Loan)", "Average Price",
            "Previous Closing Price", "Unrealized P&L", "Unrealize P&L Pct.");

    private static final List<String> SHEETS = List.of("Equity", "Mutual Funds", "Combined");

    private static final Pattern TITLE = Pattern.compile("(Equity|Mutual Funds|Combined) Holdings Statement as on (\\d{4}-\\d{2}-\\d{2})");

    /** Zero on every row of the sample; a holding with any of them is refused until a statement showing one is read. */
    private static final List<String> ZERO_COLUMNS = List.of("Quantity Discrepant", "Quantity Pledged (Margin)", "Quantity Pledged (Loan)");

    /** The sample's fund units carry at most three decimals; its shares are whole. */
    private static final int QUANTITY_DECIMALS = 3;

    private ZerodhaHoldings() {
    }

    public static HoldingStatement read(InputStream file) {
        try (Workbook book = new XSSFWorkbook(file)) {
            List<String> names = new ArrayList<>();
            book.forEach(sheet -> names.add(sheet.getSheetName()));
            if (!names.equals(SHEETS)) {
                throw FileRefusal.of(Reason.NOT_THIS_BROKERS_FILE, "A Zerodha holdings workbook has the sheets " + SHEETS + "; this file has " + names);
            }
            LocalDate statementDate = statementDate(book.getSheet("Equity"));
            for (String name : List.of("Mutual Funds", "Combined")) {
                LocalDate other = statementDate(book.getSheet(name));
                if (!other.equals(statementDate)) {
                    throw FileRefusal.ofSheet(Reason.SHEETS_DISAGREE, name, "Sheet " + name + " stands at " + other + ", sheet Equity at " + statementDate);
                }
            }
            List<BrokerHolding> holdings = new ArrayList<>(holdings(book.getSheet("Equity"), EQUITY_HEADER, AssetType.EQUITY));
            holdings.addAll(holdings(book.getSheet("Mutual Funds"), FUND_HEADER, AssetType.MUTUAL_FUND));
            requireCombinedRepeats(holdings, holdings(book.getSheet("Combined"), COMBINED_HEADER, AssetType.MUTUAL_FUND));
            requireEachIsinOnce(holdings);
            return new HoldingStatement(statementDate, QUANTITY_DECIMALS, false, holdings);
        } catch (IOException | POIXMLException | UnsupportedFileFormatException unreadable) {
            throw FileRefusal.of(Reason.NOT_THIS_BROKERS_FILE, "The file is not an .xlsx workbook that can be read; export it from the broker again");
        }
    }

    private static LocalDate statementDate(Sheet sheet) {
        for (Row row : sheet) {
            for (Cell cell : row) {
                Matcher title = cell.getCellType() == CellType.STRING ? TITLE.matcher(cell.getStringCellValue()) : null;
                if (title != null && title.matches()) {
                    if (!title.group(1).equals(sheet.getSheetName())) {
                        throw FileRefusal.ofSheet(Reason.NOT_THIS_BROKERS_FILE, sheet.getSheetName(), "Sheet " + sheet.getSheetName() + " is titled " + title.group(1));
                    }
                    try {
                        return LocalDate.parse(title.group(2));
                    } catch (DateTimeParseException notADate) {
                        throw FileRefusal.ofSheet(Reason.NOT_THIS_BROKERS_FILE, sheet.getSheetName(),
                                "Sheet " + sheet.getSheetName() + ": \"" + title.group(2) + "\" is not a date");
                    }
                }
            }
        }
        throw FileRefusal.ofSheet(Reason.NOT_THIS_BROKERS_FILE, sheet.getSheetName(), "Sheet " + sheet.getSheetName() + " has no row reading \"" + sheet.getSheetName()
                + " Holdings Statement as on yyyy-MM-dd\"");
    }

    /**
     * Each non-blank row below the sheet's header; a refusal names the sheet, row, column and value. Combined's fund rows are fractional
     * and its share rows whole, so it is read as funds and its share rows are held to whole numbers by being equal to Equity's.
     */
    private static List<BrokerHolding> holdings(Sheet sheet, List<String> header, AssetType assetType) {
        Optional<Row> headerRow = headerRow(sheet, header);
        if (headerRow.isEmpty()) {
            throw FileRefusal.ofSheet(Reason.NOT_THIS_BROKERS_FILE, sheet.getSheetName(),
                    "Sheet " + sheet.getSheetName() + " has no header reading " + String.join(", ", header));
        }
        int firstColumn = TradebookSheet.headerStart(headerRow.get(), header);
        List<BrokerHolding> holdings = new ArrayList<>();
        for (int index = headerRow.get().getRowNum() + 1; index <= sheet.getLastRowNum(); index++) {
            Row row = sheet.getRow(index);
            if (row != null && !TradebookSheet.isBlank(row)) {
                try {
                    holdings.add(holding(new TradebookRow(row, firstColumn, header), header.size(), assetType));
                } catch (ExplainedRefusalException refused) {
                    throw FileRefusal.onSheet(sheet.getSheetName(), refused);
                }
            }
        }
        if (holdings.isEmpty()) {
            throw FileRefusal.ofSheet(Reason.NOTHING_IN_FILE, sheet.getSheetName(), "Sheet " + sheet.getSheetName() + " holds no holding below its header");
        }
        return holdings;
    }

    private static Optional<Row> headerRow(Sheet sheet, List<String> header) {
        for (Row row : sheet) {
            if (TradebookSheet.headerStart(row, header) >= 0) {
                return Optional.of(row);
            }
        }
        return Optional.empty();
    }

    private static BrokerHolding holding(TradebookRow row, int columns, AssetType assetType) {
        for (Cell cell : row.row()) {
            boolean outside = cell.getColumnIndex() < row.firstColumn() || cell.getColumnIndex() >= row.firstColumn() + columns;
            if (outside && cell.getCellType() != CellType.BLANK) {
                throw FileRefusal.atRow(Reason.ROW_NOT_READ, row.number(),
                        "Row " + row.number() + ": a value outside the statement's " + columns + " columns");
            }
        }
        String symbol = row.required("Symbol");
        String isin = row.required("ISIN");
        if (!FyersHoldings.ISIN.matcher(isin).matches()) {
            throw row.refused("ISIN", isin, "an ISIN is 12 characters: 2 letters, 9 letters or digits, a digit");
        }
        double quantity = row.quantity("Quantity Available", assetType);
        for (String column : ZERO_COLUMNS) {
            if (row.number(column) != 0) {
                throw row.refused(column, row.number(column), "only 0 has been read in this column; a statement showing more is needed");
            }
        }
        double averagePrice = row.positive("Average Price");
        return new BrokerHolding(row.number(), symbol, isin, quantity, Optional.of(averagePrice), Optional.of(assetType));
    }

    private static void requireCombinedRepeats(List<BrokerHolding> holdings, List<BrokerHolding> combined) {
        List<List<Object>> expected = holdings.stream().map(ZerodhaHoldings::content).toList();
        List<List<Object>> actual = combined.stream().map(ZerodhaHoldings::content).toList();
        if (!expected.equals(actual)) {
            throw FileRefusal.ofSheet(Reason.SHEETS_DISAGREE, "Combined", "Sheet Combined is not the Equity rows then the Mutual Funds rows: " + expected.size()
                    + " holdings in those, " + actual.size() + " in Combined, or a symbol, ISIN, quantity or average differs");
        }
    }

    private static List<Object> content(BrokerHolding holding) {
        return List.of(holding.name(), holding.isin(), holding.quantity(), holding.averagePrice());
    }

    private static void requireEachIsinOnce(List<BrokerHolding> holdings) {
        Map<String, Integer> rowOfIsin = new HashMap<>();
        for (BrokerHolding holding : holdings) {
            Integer earlier = rowOfIsin.putIfAbsent(holding.isin(), holding.row());
            if (earlier != null) {
                throw FileRefusal.atRow(Reason.HOLDING_LISTED_TWICE, holding.row(), "Rows " + earlier + " and " + holding.row() + " both hold ISIN " + holding.isin()
                        + "; the statement lists each holding once");
            }
        }
    }
}
