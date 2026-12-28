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
import java.util.Optional;
import java.util.function.Consumer;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/**
 * An Upstox holdings statement in the layout the owner's 2026-12-02 sample shows (W-355c, D-1181): sheet {@code HOLDING}, the broker's
 * name in A1, {@code Report Date Till} on row 9, the header on row 12 from column A, holdings below it and the transition notice last
 * — with made-up names, ISINs and figures; no sample row is copied.
 */
class UpstoxHoldingsTest {

    private static final Object[] FUND = {"INF000A01AB1", "ACME NS250IF D-GROW", 886.35, 886.35, 0.0, 0.0, 0.0, 0.0};
    private static final Object[] LOCKED = {"INF000B01AB2", "BETA ETSNL250I D-GR", 518.03, 0.0, 0.0, 518.03, 0.0, 0.0};
    private static final Object[] SHARE = {"INE000A01011", "ACME LTD -EQ", 2.0, 2.0, 0.0, 0.0, 0.0, 0.0};

    private static byte[] statement(Consumer<Sheet> change, Object[]... rows) {
        try (Workbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet("HOLDING");
            sheet.createRow(0).createCell(0).setCellValue("UPSTOX SECURITIES PRIVATE LIMITED");
            Row date = sheet.createRow(8);
            date.createCell(0).setCellValue("Report Date Till");
            date.createCell(1).setCellValue("02-12-2026");
            Row header = sheet.createRow(11);
            for (int column = 0; column < UpstoxHoldings.HEADER.size(); column++) {
                header.createCell(column).setCellValue(UpstoxHoldings.HEADER.get(column));
            }
            for (int index = 0; index < rows.length; index++) {
                Row row = sheet.createRow(12 + index);
                row.createCell(0).setCellValue((String) rows[index][0]);
                row.createCell(1).setCellValue((String) rows[index][1]);
                for (int column = 2; column < 8; column++) {
                    row.createCell(column).setCellValue((Double) rows[index][column]);
                }
                row.createCell(8).setCellValue(LocalDate.of(2026, 12, 1));
                row.createCell(9).setCellValue(18.9);
                row.createCell(10).setCellValue(16749.31);
            }
            sheet.createRow(12 + rows.length + 6).createCell(0).setCellValue(UpstoxTradebook.TRANSITION_NOTICE);
            change.accept(sheet);
            book.write(out);
            return out.toByteArray();
        } catch (IOException unwritable) {
            throw new UncheckedIOException(unwritable);
        }
    }

    private static HoldingStatement read(byte[] file) {
        return UpstoxHoldings.read(new ByteArrayInputStream(file));
    }

    @Test
    void read_whenTheSampleLayout_readsEachHoldingWithNoAverageAndSaysFundUnitsAreCut() {
        // When
        HoldingStatement statement = read(statement(sheet -> { }, FUND, LOCKED, SHARE));

        // Then — the header is row 12, so the holdings are rows 13 – 15; the notice row is passed over
        assertThat(statement.statementDate()).isEqualTo(LocalDate.of(2026, 12, 2));
        assertThat(statement.quantityDecimals()).isEqualTo(2);
        assertThat(statement.cutsFundUnits()).isTrue();
        assertThat(statement.holdings()).extracting(BrokerHolding::row, BrokerHolding::isin)
                .containsExactly(tuple(13, "INF000A01AB1"), tuple(14, "INF000B01AB2"), tuple(15, "INE000A01011"));
        assertMoney(518.03, statement.holdings().get(1).quantity());
        assertThat(statement.holdings()).allSatisfy(holding -> assertThat(holding.averagePrice()).isEmpty());
    }

    @Test
    void read_whenACellIsNotWhatTheSampleWrites_refusesNamingRowColumnAndValue() {
        // Given — each on the first holding, row 13
        byte[] partsDiffer = statement(sheet -> sheet.getRow(12).getCell(3).setCellValue(886.34), FUND);
        byte[] pledged = statement(sheet -> sheet.getRow(12).getCell(6).setCellValue(1.0), FUND);
        byte[] badIsin = statement(sheet -> sheet.getRow(12).getCell(0).setCellValue("INF000"), FUND);
        byte[] noQuantity = statement(sheet -> sheet.getRow(12).getCell(2).setCellValue(0.0), FUND);

        // When / Then
        assertThatThrownBy(() -> read(partsDiffer)).isInstanceOf(BadRequestException.class).hasMessageStartingWith("Row 13, Current Qty:");
        assertThatThrownBy(() -> read(pledged)).hasMessageStartingWith("Row 13, Pledge Qty:");
        assertThatThrownBy(() -> read(badIsin)).hasMessageStartingWith("Row 13, ISIN:");
        assertThatThrownBy(() -> read(noQuantity)).hasMessageStartingWith("Row 13, Current Qty:");
    }

    @Test
    void read_whenTheWorkbookIsNotAnUpstoxHoldingsStatement_refusesIt() {
        // Given
        byte[] otherBroker = statement(sheet -> sheet.getRow(0).getCell(0).setCellValue("ANOTHER BROKER"), FUND);
        byte[] noDate = statement(sheet -> sheet.getRow(8).getCell(0).setCellValue("Report Date"), FUND);
        byte[] badDate = statement(sheet -> sheet.getRow(8).getCell(1).setCellValue("2026-12-02"), FUND);
        byte[] noHeader = statement(sheet -> sheet.getRow(11).getCell(1).setCellValue("Company"), FUND);
        byte[] noHolding = statement(sheet -> { });
        byte[] sameIsinTwice = statement(sheet -> { }, FUND, FUND);

        // When / Then
        assertThatThrownBy(() -> read(otherBroker)).hasMessageContaining("A1 does not read");
        assertThatThrownBy(() -> read(noDate)).hasMessageContaining("no Report Date Till row");
        assertThatThrownBy(() -> read(badDate)).hasMessageStartingWith("Row 9, Report Date Till:");
        assertThatThrownBy(() -> read(noHeader)).hasMessageContaining("No Upstox holdings header");
        assertThatThrownBy(() -> read(noHolding)).hasMessageContaining("holds no holding");
        assertThatThrownBy(() -> read(sameIsinTwice)).hasMessageContaining("Rows 13 and 14 both hold ISIN INF000A01AB1");
        assertThatThrownBy(() -> read("ISIN,Scrip Name".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("not an .xlsx workbook");
    }

    @Test
    void read_whenTheStatementIsRefused_saysWhyAndOnWhichRowAndColumn() {
        // Given
        byte[] otherBroker = statement(sheet -> sheet.getRow(0).getCell(0).setCellValue("ANOTHER BROKER"), FUND);
        byte[] pledged = statement(sheet -> sheet.getRow(12).getCell(6).setCellValue(1.0), FUND);

        // When / Then
        assertThat(RefusalFacts.of(() -> read(otherBroker))).isEqualTo(new FileRefusal(Reason.NOT_THIS_BROKERS_FILE, Optional.empty(),
                Optional.empty(), Optional.empty()));
        assertThat(RefusalFacts.of(() -> read(pledged))).isEqualTo(new FileRefusal(Reason.ROW_NOT_READ, Optional.empty(),
                Optional.of(13), Optional.of("Pledge Qty")));
        assertThat(RefusalFacts.of(() -> read(statement(sheet -> { })))).isEqualTo(new FileRefusal(Reason.NOTHING_IN_FILE, Optional.empty(),
                Optional.empty(), Optional.empty()));
        assertThat(RefusalFacts.of(() -> read(statement(sheet -> { }, FUND, FUND)))).isEqualTo(new FileRefusal(Reason.HOLDING_LISTED_TWICE,
                Optional.empty(), Optional.of(14), Optional.empty()));
    }
}
