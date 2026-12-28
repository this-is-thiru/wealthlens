package com.thiru.wealthlens.portfolio.importing.service.parser;

import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import java.util.List;
import java.util.Set;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;

/**
 * One data row of a broker tradebook, its cells read by column name and refused as the file writes them (W-440c, D-1057 C3a): each
 * refusal names the sheet's row, the column and the value.
 */
record TradebookRow(Row row, int firstColumn, List<String> header) {

    int number() {
        return row.getRowNum() + 1;
    }

    Cell cell(String column) {
        return row.getCell(firstColumn + header.indexOf(column));
    }

    ExplainedRefusalException refused(String column, Object value, String reason) {
        return FileRefusal.atCell(number(), column, "Row " + number() + ", " + column + ": \"" + value + "\" — " + reason);
    }

    String text(String column) {
        Cell cell = cell(column);
        if (cell == null || cell.getCellType() == CellType.BLANK) {
            return "";
        }
        if (cell.getCellType() != CellType.STRING) {
            throw refused(column, cell, "the tradebook writes this column as text");
        }
        return cell.getStringCellValue();
    }

    String required(String column) {
        String value = text(column);
        if (value.isBlank()) {
            throw refused(column, value, "blank; every trade carries it");
        }
        return value;
    }

    String oneOf(String column, Set<String> accepted) {
        String value = text(column);
        if (!accepted.contains(value)) {
            throw refused(column, value, "not one of " + accepted + ", which is all the tradebook writes here");
        }
        return value;
    }

    double number(String column) {
        Cell cell = cell(column);
        if (cell == null || cell.getCellType() != CellType.NUMERIC) {
            throw refused(column, cell, "the tradebook writes this column as a number");
        }
        return cell.getNumericCellValue();
    }

    double positive(String column) {
        double value = number(column);
        if (!(value > 0)) {
            throw refused(column, value, "must be above 0");
        }
        return value;
    }

    /** Shares trade whole; a fund's units are fractional, as the samples show. */
    double quantity(String column, AssetType assetType) {
        double value = positive(column);
        if (assetType == AssetType.EQUITY && value != Math.rint(value)) {
            throw refused(column, value, "shares trade in whole numbers");
        }
        return value;
    }
}
