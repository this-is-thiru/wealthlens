package com.thiru.wealthlens.portfolio.importing.service.parser;

import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal.Reason;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.apache.poi.UnsupportedFileFormatException;
import org.apache.poi.ooxml.POIXMLException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * What every broker tradebook shares, as the owner's samples show it (W-440c, D-1058 – D-1060): one sheet; a header row of one of the
 * export's layouts, its exact names in order, wherever it sits; one trade per row below it, nothing outside the header's columns, but
 * for a notice the layout names. The rows above the header
 * (client id, name, PAN) are never read.
 */
final class TradebookSheet {

    private TradebookSheet() {
    }

    /**
     * Each non-blank row below the header of whichever of {@code layouts} the sheet carries, read into a trade; a refusal names row,
     * column and value.
     */
    static <T> List<T> read(InputStream file, String export, List<TradebookLayout<T>> layouts, boolean allowEmpty) {
        try (Workbook book = new XSSFWorkbook(file)) {
            if (book.getNumberOfSheets() != 1) {
                throw FileRefusal.of(Reason.NOT_THIS_BROKERS_FILE, "A " + export + " has one sheet; this file has " + book.getNumberOfSheets());
            }
            return read(book.getSheetAt(0), export, layouts, allowEmpty);
        } catch (IOException | POIXMLException | UnsupportedFileFormatException unreadable) {
            throw FileRefusal.of(Reason.NOT_THIS_BROKERS_FILE, "The file is not an .xlsx workbook that can be read; export it from the broker again");
        }
    }

    private static <T> List<T> read(Sheet sheet, String export, List<TradebookLayout<T>> layouts, boolean allowEmpty) {
        for (Row row : sheet) {
            for (TradebookLayout<T> layout : layouts) {
                int firstColumn = headerStart(row, layout.header());
                if (firstColumn >= 0) {
                    return rowsBelow(sheet, row.getRowNum(), firstColumn, export, layout, allowEmpty);
                }
            }
        }
        throw FileRefusal.of(Reason.NOT_THIS_BROKERS_FILE, "No " + export + " header found: a row reading "
                + String.join(" or ", layouts.stream().map(layout -> String.join(", ", layout.header())).toList()));
    }

    private static <T> List<T> rowsBelow(Sheet sheet, int headerRow, int firstColumn, String export, TradebookLayout<T> layout,
                                         boolean allowEmpty) {
        List<T> trades = new ArrayList<>();
        for (int index = headerRow + 1; index <= sheet.getLastRowNum(); index++) {
            Row row = sheet.getRow(index);
            if (row != null && !isBlank(row) && !isNotice(row, firstColumn, layout)) {
                requireNothingBeyond(row, firstColumn, layout.header().size());
                trades.add(layout.reader().apply(new TradebookRow(row, firstColumn, layout.header())));
            }
        }
        if (trades.isEmpty() && !allowEmpty) {
            throw FileRefusal.of(Reason.NOTHING_IN_FILE, "The " + export + " holds no trade below its header");
        }
        return trades;
    }

    /** A row holding nothing but one of the layout's notices, in its first column. */
    private static boolean isNotice(Row row, int firstColumn, TradebookLayout<?> layout) {
        Cell first = row.getCell(firstColumn);
        if (first == null || first.getCellType() != CellType.STRING || !layout.notices().contains(first.getStringCellValue())) {
            return false;
        }
        for (Cell cell : row) {
            if (cell.getColumnIndex() != firstColumn && cell.getCellType() != CellType.BLANK) {
                return false;
            }
        }
        return true;
    }

    /** The column the header starts in when this row is the header, else -1; a holdings statement finds its headers so too (W-355b). */
    static int headerStart(Row row, List<String> header) {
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

    /** A row with nothing in it; a holdings statement skips its blank rows so too (W-355b, W-355c). */
    static boolean isBlank(Row row) {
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
                throw FileRefusal.atRow(Reason.ROW_NOT_READ, row.getRowNum() + 1,
                        "Row " + (row.getRowNum() + 1) + ": a value outside the tradebook's " + columns + " columns");
            }
        }
    }
}
