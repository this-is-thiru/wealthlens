package com.thiru.wealthlens.portfolio.importing.service.parser;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.thiru.wealthlens.portfolio.holding.dto.BrokerHolding;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingStatement;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal.Reason;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/**
 * A Zerodha Console holdings workbook in the layout the owner's 2026-12-03 sample shows (W-355b, D-1181): sheets {@code Equity},
 * {@code Mutual Funds}, {@code Combined}; column A empty; the title on row 11; the header on row 23 and the holdings below it — with
 * made-up names, ISINs and figures; no sample row is copied.
 */
class ZerodhaHoldingsTest {

    private static final Object[] SHARE = {"ACME", "INE000A01011", "SOFTWARE", 4.0, 0.0, 4.0, 0.0, 0.0, 1190.875, 733.45, -1829.7, -38.41};
    private static final Object[] FUND = {"ACME FLEXI CAP FUND - DIRECT PLAN", "INF000A01AB1", "Equity - Flexi Cap", 147.166, 0.0, 0.0, 0.0,
        10.1921, 10.276, 12.345, 0.823};

    /** Combined's row for a share: Instrument Type "-" after Sector. */
    private static Object[] combinedShare(Object[] share) {
        List<Object> row = new ArrayList<>(List.of(share));
        row.add(3, "-");
        return row.toArray();
    }

    /** Combined's row for a fund: Sector "-" before Instrument Type, Long Term "-". */
    private static Object[] combinedFund(Object[] fund) {
        List<Object> row = new ArrayList<>(List.of(fund));
        row.add(2, "-");
        row.add(6, "-");
        return row.toArray();
    }

    private static byte[] workbook(Consumer<Workbook> change) {
        try (Workbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            sheet(book, "Equity", ZerodhaHoldings.EQUITY_HEADER, List.<Object[]>of(SHARE));
            sheet(book, "Mutual Funds", ZerodhaHoldings.FUND_HEADER, List.<Object[]>of(FUND));
            sheet(book, "Combined", ZerodhaHoldings.COMBINED_HEADER, List.of(combinedShare(SHARE), combinedFund(FUND)));
            change.accept(book);
            book.write(out);
            return out.toByteArray();
        } catch (IOException unwritable) {
            throw new UncheckedIOException(unwritable);
        }
    }

    private static void sheet(Workbook book, String name, List<String> header, List<Object[]> rows) {
        Sheet sheet = book.createSheet(name);
        sheet.createRow(6).createCell(1).setCellValue("Client ID");
        sheet.createRow(10).createCell(1).setCellValue(name + " Holdings Statement as on 2026-12-03");
        Row headerRow = sheet.createRow(22);
        for (int column = 0; column < header.size(); column++) {
            headerRow.createCell(column + 1).setCellValue(header.get(column));
        }
        for (int index = 0; index < rows.size(); index++) {
            Row row = sheet.createRow(23 + index);
            Object[] values = rows.get(index);
            for (int column = 0; column < values.length; column++) {
                if (values[column] instanceof Double number) {
                    row.createCell(column + 1).setCellValue(number);
                } else {
                    row.createCell(column + 1).setCellValue((String) values[column]);
                }
            }
        }
    }

    private static HoldingStatement read(byte[] file) {
        return ZerodhaHoldings.read(new ByteArrayInputStream(file));
    }

    @Test
    void read_whenTheSampleLayout_readsEquityThenFundsWithTheirRowsAndTheStatementDate() {
        // When
        HoldingStatement statement = read(workbook(book -> { }));

        // Then — the header is row 23, so each sheet's first holding is row 24
        assertThat(statement.statementDate()).isEqualTo(LocalDate.of(2026, 12, 3));
        assertThat(statement.quantityDecimals()).isEqualTo(3);
        assertThat(statement.holdings()).extracting(BrokerHolding::row, BrokerHolding::isin)
                .containsExactly(tuple(24, "INE000A01011"), tuple(24, "INF000A01AB1"));
        assertMoney(147.166, statement.holdings().get(1).quantity());
        assertMoney(1190.875, statement.holdings().get(0).averagePrice().orElseThrow());
    }

    @Test
    void read_whenACellIsNotWhatTheSampleWrites_refusesNamingSheetRowColumnAndValue() {
        // Given
        byte[] pledged = workbook(book -> book.getSheet("Equity").getRow(23).getCell(7).setCellValue(1.0));
        byte[] fractionalShare = workbook(book -> book.getSheet("Equity").getRow(23).getCell(4).setCellValue(4.5));
        byte[] badIsin = workbook(book -> book.getSheet("Mutual Funds").getRow(23).getCell(2).setCellValue("INF000"));
        byte[] noAverage = workbook(book -> book.getSheet("Mutual Funds").getRow(23).getCell(8).setCellValue(0.0));

        // When / Then
        assertThatThrownBy(() -> read(pledged)).isInstanceOf(BadRequestException.class)
                .hasMessageStartingWith("Sheet Equity, Row 24, Quantity Pledged (Margin):");
        assertThatThrownBy(() -> read(fractionalShare)).hasMessageStartingWith("Sheet Equity, Row 24, Quantity Available:");
        assertThatThrownBy(() -> read(badIsin)).hasMessageStartingWith("Sheet Mutual Funds, Row 24, ISIN:");
        assertThatThrownBy(() -> read(noAverage)).hasMessageStartingWith("Sheet Mutual Funds, Row 24, Average Price:");
    }

    @Test
    void read_whenCombinedDiffersFromTheOtherTwo_refusesTheWorkbook() {
        // Given — Combined's fund quantity one unit off
        byte[] file = workbook(book -> book.getSheet("Combined").getRow(24).getCell(5).setCellValue(148.166));

        // When / Then
        assertThatThrownBy(() -> read(file)).hasMessageContaining("Sheet Combined is not the Equity rows then the Mutual Funds rows");
    }

    @Test
    void read_whenTheWorkbookIsNotAZerodhaHoldingsWorkbook_refusesIt() {
        // Given
        byte[] extraSheet = workbook(book -> book.createSheet("Notes"));
        byte[] otherDate = workbook(book -> book.getSheet("Combined").getRow(10).getCell(1)
                .setCellValue("Combined Holdings Statement as on 2026-12-02"));
        byte[] noHeader = workbook(book -> book.getSheet("Equity").getRow(22).getCell(3).setCellValue("Industry"));
        byte[] notAWorkbook = "Symbol,ISIN".getBytes(StandardCharsets.UTF_8);

        // When / Then
        assertThatThrownBy(() -> read(extraSheet)).hasMessageContaining("has the sheets");
        assertThatThrownBy(() -> read(otherDate)).hasMessageContaining("Sheet Combined stands at 2026-12-02");
        assertThatThrownBy(() -> read(noHeader)).hasMessageContaining("Sheet Equity has no header");
        assertThatThrownBy(() -> read(notAWorkbook)).isInstanceOf(BadRequestException.class).hasMessageContaining("not an .xlsx workbook");
    }

    @Test
    void read_whenTheWorkbookIsRefused_saysWhyAndOnWhichSheetRowAndColumn() {
        // Given
        byte[] pledged = workbook(book -> book.getSheet("Equity").getRow(23).getCell(7).setCellValue(1.0));
        byte[] beyond = workbook(book -> book.getSheet("Equity").getRow(23).createCell(20).setCellValue("x"));
        byte[] extraSheet = workbook(book -> book.createSheet("Notes"));
        byte[] otherDate = workbook(book -> book.getSheet("Combined").getRow(10).getCell(1)
                .setCellValue("Combined Holdings Statement as on 2026-12-02"));
        byte[] otherUnits = workbook(book -> book.getSheet("Combined").getRow(24).getCell(5).setCellValue(148.166));
        byte[] noFund = workbook(book -> book.getSheet("Mutual Funds").removeRow(book.getSheet("Mutual Funds").getRow(23)));

        // When / Then — the pledged share is on row 24 of its sheet
        assertThat(RefusalFacts.of(() -> read(pledged))).isEqualTo(new FileRefusal(Reason.ROW_NOT_READ, Optional.of("Equity"),
                Optional.of(24), Optional.of("Quantity Pledged (Margin)")));
        assertThat(RefusalFacts.of(() -> read(beyond))).isEqualTo(new FileRefusal(Reason.ROW_NOT_READ, Optional.of("Equity"),
                Optional.of(24), Optional.empty()));
        assertThat(RefusalFacts.of(() -> read(extraSheet))).isEqualTo(new FileRefusal(Reason.NOT_THIS_BROKERS_FILE, Optional.empty(),
                Optional.empty(), Optional.empty()));
        assertThat(RefusalFacts.of(() -> read(otherDate))).isEqualTo(new FileRefusal(Reason.SHEETS_DISAGREE, Optional.of("Combined"),
                Optional.empty(), Optional.empty()));
        assertThat(RefusalFacts.of(() -> read(otherUnits))).isEqualTo(new FileRefusal(Reason.SHEETS_DISAGREE, Optional.of("Combined"),
                Optional.empty(), Optional.empty()));
        assertThat(RefusalFacts.of(() -> read(noFund))).isEqualTo(new FileRefusal(Reason.NOTHING_IN_FILE, Optional.of("Mutual Funds"),
                Optional.empty(), Optional.empty()));
    }
}
