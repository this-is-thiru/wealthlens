package com.thiru.wealthlens.portfolio.service.parser;

import com.thiru.wealthlens.portfolio.dto.BrokerTrade;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.poi.ooxml.POIXMLException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Reads a Zerodha tradebook, equity or mutual fund, exactly as the owner's sample exports write it (W-440c1, D-1058;
 * {@code plans/W-440.md} §3): one sheet; a header row of these 13 names, in this order, wherever it sits; below it one trade per row.
 * Strict until the owner eases it (D-1057 C3a): any cell other than the samples show refuses the file, naming its row, column and
 * value. The rows above the header (client id, name) are never read.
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
        try (Workbook book = new XSSFWorkbook(file)) {
            if (book.getNumberOfSheets() != 1) {
                throw new BadRequestException("A Zerodha tradebook has one sheet; this file has " + book.getNumberOfSheets());
            }
            return read(book.getSheetAt(0));
        } catch (IOException | POIXMLException unreadable) {
            throw new BadRequestException("The file is not an .xlsx workbook: " + unreadable.getMessage());
        }
    }

    private static List<BrokerTrade> read(Sheet sheet) {
        int headerRow = -1;
        int firstColumn = -1;
        for (Row row : sheet) {
            firstColumn = headerStart(row);
            if (firstColumn >= 0) {
                headerRow = row.getRowNum();
                break;
            }
        }
        if (headerRow < 0) {
            throw new BadRequestException("No Zerodha tradebook header found: a row reading " + String.join(", ", HEADER));
        }
        List<BrokerTrade> trades = new ArrayList<>();
        for (int index = headerRow + 1; index <= sheet.getLastRowNum(); index++) {
            Row row = sheet.getRow(index);
            if (row != null && !isBlank(row)) {
                requireNothingBeyond(row, firstColumn);
                trades.add(new ZerodhaRow(row, firstColumn).trade());
            }
        }
        if (trades.isEmpty()) {
            throw new BadRequestException("The tradebook holds no trade below its header");
        }
        return trades;
    }

    /** The column the header starts in when this row is the header, else -1. */
    private static int headerStart(Row row) {
        List<String> texts = new ArrayList<>();
        int first = -1;
        for (Cell cell : row) {
            if (cell.getCellType() == CellType.STRING && !cell.getStringCellValue().isBlank()) {
                if (first < 0) {
                    first = cell.getColumnIndex();
                }
                texts.add(cell.getStringCellValue());
            } else if (cell.getCellType() != CellType.BLANK) {
                return -1;
            }
        }
        if (!texts.equals(HEADER)) {
            return -1;
        }
        for (int column = 0; column < HEADER.size(); column++) {
            Cell cell = row.getCell(first + column);
            if (cell == null || !HEADER.get(column).equals(cell.getStringCellValue())) {
                return -1;
            }
        }
        return first;
    }

    private static boolean isBlank(Row row) {
        for (Cell cell : row) {
            if (cell.getCellType() != CellType.BLANK
                    && !(cell.getCellType() == CellType.STRING && cell.getStringCellValue().isEmpty())) {
                return false;
            }
        }
        return true;
    }

    private static void requireNothingBeyond(Row row, int firstColumn) {
        for (Cell cell : row) {
            int column = cell.getColumnIndex();
            boolean outside = column < firstColumn || column >= firstColumn + HEADER.size();
            if (outside && cell.getCellType() != CellType.BLANK) {
                throw new BadRequestException("Row " + (row.getRowNum() + 1) + ": a value outside the tradebook's 13 columns");
            }
        }
    }

    /** One data row's cells, each read as the samples write it. */
    private record ZerodhaRow(Row row, int firstColumn) {

        BrokerTrade trade() {
            String symbol = required("Symbol");
            String isin = required("ISIN");
            LocalDate tradeDate = date();
            String exchange = oneOf("Exchange", EXCHANGES);
            String segment = oneOf("Segment", SEGMENTS.keySet());
            oneOf("Series", SERIES.get(segment));
            TransactionType side = SIDES.get(oneOf("Trade Type", SIDES.keySet()));
            requireNoAuction();
            AssetType assetType = SEGMENTS.get(segment);
            double quantity = quantity(assetType);
            double price = positive("Price");
            required("Trade ID");
            String orderId = required("Order ID");
            return new BrokerTrade(number(), symbol, isin, tradeDate, exchange, assetType, side, quantity, price, orderId,
                    executedAt(tradeDate));
        }

        private int number() {
            return row.getRowNum() + 1;
        }

        private Cell cell(String column) {
            return row.getCell(firstColumn + HEADER.indexOf(column));
        }

        private BadRequestException refused(String column, Object value, String reason) {
            return new BadRequestException("Row " + number() + ", " + column + ": \"" + value + "\" — " + reason);
        }

        private String text(String column) {
            Cell cell = cell(column);
            if (cell == null || cell.getCellType() == CellType.BLANK) {
                return "";
            }
            if (cell.getCellType() != CellType.STRING) {
                throw refused(column, cell, "the tradebook writes this column as text");
            }
            return cell.getStringCellValue();
        }

        private String required(String column) {
            String value = text(column);
            if (value.isBlank()) {
                throw refused(column, value, "blank; every trade carries it");
            }
            return value;
        }

        private String oneOf(String column, Set<String> accepted) {
            String value = text(column);
            if (!accepted.contains(value)) {
                throw refused(column, value, "not one of " + accepted + ", which is all the tradebook writes here");
            }
            return value;
        }

        private LocalDate date() {
            String value = required("Trade Date");
            try {
                return LocalDate.parse(value);
            } catch (DateTimeParseException notADate) {
                throw refused("Trade Date", value, "the tradebook writes a date as yyyy-MM-dd");
            }
        }

        private LocalDateTime executedAt(LocalDate tradeDate) {
            String value = required("Order Execution Time");
            LocalDateTime executedAt;
            try {
                executedAt = LocalDateTime.parse(value);
            } catch (DateTimeParseException notATime) {
                throw refused("Order Execution Time", value, "the tradebook writes a time as yyyy-MM-ddTHH:mm:ss");
            }
            if (!executedAt.toLocalDate().equals(tradeDate)) {
                throw refused("Order Execution Time", value, "not on the row's Trade Date " + tradeDate);
            }
            return executedAt;
        }

        private void requireNoAuction() {
            Cell cell = cell("Auction");
            if (cell == null || cell.getCellType() != CellType.BOOLEAN || cell.getBooleanCellValue()) {
                throw refused("Auction", cell, "only a non-auction trade (false) is imported until auction trades are ruled on");
            }
        }

        private double positive(String column) {
            Cell cell = cell(column);
            if (cell == null || cell.getCellType() != CellType.NUMERIC) {
                throw refused(column, cell, "the tradebook writes this column as a number");
            }
            double value = cell.getNumericCellValue();
            if (!(value > 0)) {
                throw refused(column, value, "must be above 0");
            }
            return value;
        }

        /** Shares trade whole; a fund's units are fractional, as the samples show. */
        private double quantity(AssetType assetType) {
            double value = positive("Quantity");
            if (assetType == AssetType.EQUITY && value != Math.rint(value)) {
                throw refused("Quantity", value, "shares trade in whole numbers");
            }
            return value;
        }
    }
}
