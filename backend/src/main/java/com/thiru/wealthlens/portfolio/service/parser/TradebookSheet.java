package com.thiru.wealthlens.portfolio.service.parser;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.apache.poi.ooxml.POIXMLException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * What every broker tradebook shares, as the owner's samples show it (W-440c, D-1058, D-1059): one sheet; a header row of the layout's
 * exact names, in order, wherever it sits; one trade per row below it, nothing outside the header's columns. The rows above the header
 * (client id, name, PAN) are never read.
 */
final class TradebookSheet {

    private TradebookSheet() {
    }

    /** Each non-blank row below {@code header}, read into a trade by {@code reader}; a refusal names row, column and value. */
    static <T> List<T> read(InputStream file, String layout, List<String> header, Function<TradebookRow, T> reader) {
        try (Workbook book = new XSSFWorkbook(file)) {
            if (book.getNumberOfSheets() != 1) {
                throw new BadRequestException("A " + layout + " has one sheet; this file has " + book.getNumberOfSheets());
            }
            return read(book.getSheetAt(0), layout, header, reader);
        } catch (IOException | POIXMLException unreadable) {
            throw new BadRequestException("The file is not an .xlsx workbook: " + unreadable.getMessage());
        }
    }

    private static <T> List<T> read(Sheet sheet, String layout, List<String> header, Function<TradebookRow, T> reader) {
        int headerRow = -1;
        int firstColumn = -1;
        for (Row row : sheet) {
            firstColumn = headerStart(row, header);
            if (firstColumn >= 0) {
                headerRow = row.getRowNum();
                break;
            }
        }
        if (headerRow < 0) {
            throw new BadRequestException("No " + layout + " header found: a row reading " + String.join(", ", header));
        }
        List<T> trades = new ArrayList<>();
        for (int index = headerRow + 1; index <= sheet.getLastRowNum(); index++) {
            Row row = sheet.getRow(index);
            if (row != null && !isBlank(row)) {
                requireNothingBeyond(row, firstColumn, header.size());
                trades.add(reader.apply(new TradebookRow(row, firstColumn, header)));
            }
        }
        if (trades.isEmpty()) {
            throw new BadRequestException("The " + layout + " holds no trade below its header");
        }
        return trades;
    }

    /** The column the header starts in when this row is the header, else -1. */
    private static int headerStart(Row row, List<String> header) {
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
        if (!texts.equals(header)) {
            return -1;
        }
        for (int column = 0; column < header.size(); column++) {
            Cell cell = row.getCell(first + column);
            if (cell == null || !header.get(column).equals(cell.getStringCellValue())) {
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

    /** A cell the file left empty: no value, or text of nothing but spaces — the samples write both. */
    private static boolean isEmpty(Cell cell) {
        return cell.getCellType() == CellType.BLANK
                || cell.getCellType() == CellType.STRING && cell.getStringCellValue().isBlank();
    }

    private static void requireNothingBeyond(Row row, int firstColumn, int columns) {
        for (Cell cell : row) {
            int column = cell.getColumnIndex();
            boolean outside = column < firstColumn || column >= firstColumn + columns;
            if (outside && cell.getCellType() != CellType.BLANK) {
                throw new BadRequestException("Row " + (row.getRowNum() + 1) + ": a value outside the tradebook's " + columns + " columns");
            }
        }
    }
}
