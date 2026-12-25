package com.thiru.wealthlens.shared.util.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** A workbook of more rows than are held in memory at once keeps every row, in order (W-671). */
@Tag("unit")
class ExcelWorkbooksTest {

    private static final LocalDate FIRST_DAY = LocalDate.of(2026, 1, 1);

    @Test
    void toStream_whenRowsExceedThoseHeldInMemory_writesEveryRowInOrder() throws IOException {
        // Given two sheets of 250 rows, more than twice the rows held at once
        List<Integer> rows = IntStream.range(0, 250).boxed().toList();
        List<ExcelColumn<Integer>> columns = List.of(new ExcelColumn<>("name", "NAME", row -> "row " + row),
                new ExcelColumn<>("day", "DAY", row -> FIRST_DAY.plusDays(row)));

        // When
        try (XSSFWorkbook read = new XSSFWorkbook(ExcelWorkbooks.toStream(
                List.of(new ExcelSheet<>("ONE", columns, rows), new ExcelSheet<>("TWO", columns, rows))))) {

            // Then
            for (String name : List.of("ONE", "TWO")) {
                Sheet sheet = read.getSheet(name);
                assertEquals(250, sheet.getLastRowNum());
                assertEquals("NAME", sheet.getRow(0).getCell(0).getStringCellValue());
                for (int row : rows) {
                    assertEquals("row " + row, sheet.getRow(row + 1).getCell(0).getStringCellValue());
                    assertEquals(FIRST_DAY.plusDays(row), sheet.getRow(row + 1).getCell(1).getLocalDateTimeCellValue().toLocalDate());
                }
            }
        }
    }
}
