package com.thiru.wealthlens.portfolio.importing.service.parser;

import com.thiru.wealthlens.portfolio.holding.dto.BrokerHolding;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingStatement;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal.Reason;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.poi.UnsupportedFileFormatException;
import org.apache.poi.ooxml.POIXMLException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Reads an Upstox holdings statement exactly as the owner's 2026-12-02 sample writes it (W-355c, D-1181; {@code plans/W-355.md (tag docs-history-m6)} §4):
 * one sheet {@code HOLDING}; the broker's name in A1; label rows (UCC, name, PAN, demat id — never read) and {@code Report Date Till};
 * the 11-column header from column A, one holding per row, and the broker's transition notice below. The statement gives no average,
 * and writes fund units cut to two decimals (C5a). Only what the sample shows is accepted: {@code Current Qty} the sum of its five parts,
 * none of them frozen, pledged or in remat.
 */
public final class UpstoxHoldings {

    static final List<String> HEADER = List.of("ISIN", "Scrip Name", "Current Qty", "Free Qty", "Freeze Qty", "Locked Qty", "Pledge Qty",
            "Remat Qty", "Value Date", "Rate", "Valuation");

    private static final String BROKER = "UPSTOX SECURITIES PRIVATE LIMITED";

    private static final String DATE_LABEL = "Report Date Till";

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd-MM-uuuu").withResolverStyle(ResolverStyle.STRICT);

    private static final List<String> PARTS = List.of("Free Qty", "Freeze Qty", "Locked Qty", "Pledge Qty", "Remat Qty");

    /** Zero on every row of the sample; a holding with any of them is refused until a statement showing one is read. */
    private static final List<String> ZERO_COLUMNS = List.of("Freeze Qty", "Pledge Qty", "Remat Qty");

    /** The sample writes every quantity to at most two decimals. */
    private static final int QUANTITY_DECIMALS = 2;

    private UpstoxHoldings() {
    }

    public static HoldingStatement read(InputStream file) {
        try (Workbook book = new XSSFWorkbook(file)) {
            if (book.getNumberOfSheets() != 1 || !book.getSheetAt(0).getSheetName().equals("HOLDING")) {
                throw FileRefusal.of(Reason.NOT_THIS_BROKERS_FILE, "An Upstox holdings statement has one sheet, HOLDING");
            }
            Sheet sheet = book.getSheetAt(0);
            Cell first = sheet.getRow(0) == null ? null : sheet.getRow(0).getCell(0);
            if (first == null || first.getCellType() != CellType.STRING || !first.getStringCellValue().equals(BROKER)) {
                throw FileRefusal.of(Reason.NOT_THIS_BROKERS_FILE, "Not an Upstox holdings statement: A1 does not read " + BROKER);
            }
            return new HoldingStatement(statementDate(sheet), QUANTITY_DECIMALS, true, holdings(sheet));
        } catch (IOException | POIXMLException | UnsupportedFileFormatException unreadable) {
            throw FileRefusal.of(Reason.NOT_THIS_BROKERS_FILE, "The file is not an .xlsx workbook that can be read; export it from the broker again");
        }
    }

    private static LocalDate statementDate(Sheet sheet) {
        for (Row row : sheet) {
            Cell label = row.getCell(0);
            if (label != null && label.getCellType() == CellType.STRING && label.getStringCellValue().equals(DATE_LABEL)) {
                Cell value = row.getCell(1);
                String text = value != null && value.getCellType() == CellType.STRING ? value.getStringCellValue() : String.valueOf(value);
                try {
                    return LocalDate.parse(text, DATE);
                } catch (DateTimeParseException notADate) {
                    throw FileRefusal.atCell(row.getRowNum() + 1, DATE_LABEL, "Row " + (row.getRowNum() + 1) + ", " + DATE_LABEL + ": \"" + text
                            + "\" — the statement writes it as text, 02-12-2026");
                }
            }
        }
        throw FileRefusal.of(Reason.NOT_THIS_BROKERS_FILE, "The Upstox holdings statement has no " + DATE_LABEL + " row");
    }

    private static List<BrokerHolding> holdings(Sheet sheet) {
        Optional<Row> header = headerRow(sheet);
        if (header.isEmpty()) {
            throw FileRefusal.of(Reason.NOT_THIS_BROKERS_FILE, "No Upstox holdings header found: a row reading " + String.join(", ", HEADER));
        }
        int firstColumn = TradebookSheet.headerStart(header.get(), HEADER);
        List<BrokerHolding> holdings = new ArrayList<>();
        Map<String, Integer> rowOfIsin = new HashMap<>();
        for (int index = header.get().getRowNum() + 1; index <= sheet.getLastRowNum(); index++) {
            Row row = sheet.getRow(index);
            if (row == null || TradebookSheet.isBlank(row) || isNotice(row)) {
                continue;
            }
            BrokerHolding holding = holding(new TradebookRow(row, firstColumn, HEADER));
            Integer earlier = rowOfIsin.putIfAbsent(holding.isin(), holding.row());
            if (earlier != null) {
                throw FileRefusal.atRow(Reason.HOLDING_LISTED_TWICE, holding.row(), "Rows " + earlier + " and " + holding.row() + " both hold ISIN " + holding.isin()
                        + "; the statement lists each holding once");
            }
            holdings.add(holding);
        }
        if (holdings.isEmpty()) {
            throw FileRefusal.of(Reason.NOTHING_IN_FILE, "The Upstox holdings statement holds no holding below its header");
        }
        return holdings;
    }

    private static Optional<Row> headerRow(Sheet sheet) {
        for (Row row : sheet) {
            if (TradebookSheet.headerStart(row, HEADER) >= 0) {
                return Optional.of(row);
            }
        }
        return Optional.empty();
    }

    private static BrokerHolding holding(TradebookRow row) {
        String isin = row.required("ISIN");
        if (!FyersHoldings.ISIN.matcher(isin).matches()) {
            throw row.refused("ISIN", isin, "an ISIN is 12 characters: 2 letters, 9 letters or digits, a digit");
        }
        String name = row.required("Scrip Name");
        double quantity = row.quantity("Current Qty", AssetType.MUTUAL_FUND);
        for (String column : ZERO_COLUMNS) {
            if (row.number(column) != 0) {
                throw row.refused(column, row.number(column), "only 0 has been read in this column; a statement showing more is needed");
            }
        }
        BigDecimal parts = BigDecimal.ZERO;
        for (String column : PARTS) {
            parts = parts.add(BigDecimal.valueOf(row.number(column)));
        }
        if (parts.compareTo(BigDecimal.valueOf(quantity)) != 0) {
            throw row.refused("Current Qty", quantity, "not the sum of " + String.join(", ", PARTS) + " (" + parts + ")");
        }
        return new BrokerHolding(row.number(), name, isin, quantity, Optional.empty(), Optional.empty());
    }

    /** A row holding nothing but the broker's transition notice, in column A, as the sample's last row does. */
    private static boolean isNotice(Row row) {
        Cell first = row.getCell(0);
        if (first == null || first.getCellType() != CellType.STRING || !first.getStringCellValue().equals(UpstoxTradebook.TRANSITION_NOTICE)) {
            return false;
        }
        for (Cell cell : row) {
            if (cell.getColumnIndex() != 0 && cell.getCellType() != CellType.BLANK) {
                return false;
            }
        }
        return true;
    }
}
