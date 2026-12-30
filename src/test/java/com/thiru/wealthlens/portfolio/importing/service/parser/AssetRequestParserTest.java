package com.thiru.wealthlens.portfolio.importing.service.parser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.thiru.wealthlens.portfolio.importing.dto.SheetRefusal;
import com.thiru.wealthlens.portfolio.importing.dto.SheetRefusal.Reason;
import com.thiru.wealthlens.portfolio.importing.service.parser.model.AssetRequestParserImpl;
import com.thiru.wealthlens.portfolio.importing.service.parser.model.SheetRow;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.TradeRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeRefusalReason;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.shared.dto.InputRecord;
import com.thiru.wealthlens.shared.dto.enums.ExcelDataType;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.parser.CellDetail;
import com.thiru.wealthlens.shared.util.transaction.ExcelHeaders;
import com.thiru.wealthlens.testsupport.LogCapture;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

@Tag("unit")
class AssetRequestParserTest {

    private final AssetRequestParser parser = new AssetRequestParser("Q1");

    private static InputRecord row(int recordNumber, String assetType, CellDetail maturityDate) {
        Map<String, CellDetail> record = new HashMap<>();
        record.put(ExcelHeaders.STOCK_CODE, CellDetail.of(ExcelDataType.STRING, "SGBFEB32IV"));
        record.put(ExcelHeaders.STOCK_NAME, CellDetail.of(ExcelDataType.STRING, "SGB 2023-24 Series IV"));
        record.put(ExcelHeaders.EXCHANGE_NAME, CellDetail.of(ExcelDataType.STRING, "NSE"));
        record.put(ExcelHeaders.BROKER_NAME, CellDetail.of(ExcelDataType.STRING, "ZERODHA"));
        record.put(ExcelHeaders.ASSET_TYPE, CellDetail.of(ExcelDataType.STRING, assetType));
        record.put(ExcelHeaders.MATURITY_DATE, maturityDate);
        record.put(ExcelHeaders.PRICE, CellDetail.of(ExcelDataType.DOUBLE, 6263.0));
        record.put(ExcelHeaders.QUANTITY, CellDetail.of(ExcelDataType.DOUBLE, 2.0));
        record.put(ExcelHeaders.TRANSACTION_TYPE, CellDetail.of(ExcelDataType.STRING, "BUY"));
        record.put(ExcelHeaders.TRANSACTION_DATE, CellDetail.of(ExcelDataType.LOCAL_DATE, LocalDate.of(2025, 6, 10)));
        record.put(ExcelHeaders.BROKER_CHARGES, CellDetail.of(ExcelDataType.DOUBLE, 0.0));
        record.put(ExcelHeaders.MISC_CHARGES, CellDetail.of(ExcelDataType.DOUBLE, 0.0));

        InputRecord inputRecord = new InputRecord();
        inputRecord.setRecord(record);
        inputRecord.setRecordNumber(recordNumber);
        return inputRecord;
    }

    private static CellDetail date(LocalDate value) {
        return CellDetail.of(ExcelDataType.LOCAL_DATE, value);
    }

    @Test
    void toRequest_whenGoldBondHasNoMaturityDate_refusesNamingTheRow() {
        // Given
        InputRecord inputRecord = row(3, "GOLD_BOND", CellDetail.def());

        // When
        BadRequestException refusal = assertThrows(BadRequestException.class, () -> parser.toRequest(inputRecord));

        // Then
        assertEquals("Row 3: a GOLD_BOND row needs its MATURITY DATE; it is not assumed", refusal.getMessage());
    }

    @Test
    void toRequest_whenTheRowIsALandOrBuilding_refusesNamingTheRow() {
        // Given — a plot on row 4 of an upload
        InputRecord inputRecord = row(4, "LAND_OR_BUILDING", CellDetail.def());

        // When
        BadRequestException refusal = assertThrows(BadRequestException.class, () -> parser.toRequest(inputRecord));

        // Then
        assertEquals("Row 4: " + AssetType.NOT_A_BROKER_TRADE, refusal.getMessage());
    }

    @Test
    void toRequest_whenGoldBondHasMaturityDate_keepsIt() {
        // Given
        InputRecord inputRecord = row(1, "GOLD_BOND", date(LocalDate.of(2032, 2, 20)));

        // When
        AssetRequest request = parser.toRequest(inputRecord);

        // Then
        assertEquals(LocalDate.of(2032, 2, 20), request.getMaturityDate());
    }

    @Test
    void toRequest_whenBondHasMaturityDate_keepsIt() {
        // Given
        InputRecord inputRecord = row(1, "BOND", date(LocalDate.of(2030, 3, 31)));

        // When
        AssetRequest request = parser.toRequest(inputRecord);

        // Then
        assertEquals(LocalDate.of(2030, 3, 31), request.getMaturityDate());
    }

    @Test
    void toRequest_whenEquityHasNoMaturityDate_leavesItAbsent() {
        // Given
        InputRecord inputRecord = row(1, "EQUITY", CellDetail.def());

        // When
        AssetRequest request = parser.toRequest(inputRecord);

        // Then
        assertNull(request.getMaturityDate());
    }
    @Test
    void toRequest_whenTheRowNamesAnIsin_keepsItAndWithoutOneLeavesItToTheRegistry() {
        // Given -- W-522 C3a: the ISIN column is optional, as the JSON route's field is
        InputRecord named = row(2, "EQUITY", CellDetail.def());
        named.getRecord().put(ExcelHeaders.ISIN, CellDetail.of(ExcelDataType.STRING, "INE000TEST01"));
        InputRecord blank = row(3, "EQUITY", CellDetail.def());

        // When / Then
        assertEquals("INE000TEST01", parser.toRequest(named).getIsin());
        assertNull(parser.toRequest(blank).getIsin());
    }

    @Test
    void toRequest_whenTheRowNamesAnAccountHolder_keepsIt() {
        // Given -- a row with an ACCOUNT HOLDER cell (W-285, D-559)
        InputRecord record = row(2, "EQUITY", CellDetail.def());
        record.getRecord().put(ExcelHeaders.ACCOUNT_HOLDER, CellDetail.of(ExcelDataType.STRING, "Lakshmi"));

        // When
        AssetRequest request = parser.toRequest(record);

        // Then
        assertEquals("Lakshmi", request.getAccountHolder());
    }

    @Test
    void toRequest_whenTheRowHasNoAccountHolder_leavesItAbsentAsJsonDoes() {
        // Given -- a workbook made before the column existed
        InputRecord record = row(2, "EQUITY", CellDetail.def());

        // When
        AssetRequest request = parser.toRequest(record);

        // Then -- no holder, as a JSON trade without one
        assertNull(request.getAccountHolder());
    }

    @Test
    void toRequest_whenTheRowNamesItsSegment_keepsIt() {
        // Given -- an intraday row (W-301, D-606)
        InputRecord record = row(2, "EQUITY", CellDetail.def());
        record.getRecord().put(ExcelHeaders.SEGMENT, CellDetail.of(ExcelDataType.STRING, "INTRADAY"));

        // When
        AssetRequest request = parser.toRequest(record);

        // Then
        assertEquals(TradeSegment.INTRADAY, request.getSegment());
    }

    @Test
    void toRequest_whenTheRowHasNoSegment_takesTheDefaultJsonDoes() {
        // Given -- a workbook made before the column existed
        InputRecord record = row(2, "EQUITY", CellDetail.def());

        // When
        AssetRequest request = parser.toRequest(record);

        // Then -- delivery, as a JSON trade without it
        assertEquals(TradeSegment.DELIVERY, request.getSegment());
    }

    @Test
    void toRequest_whenTheSegmentIsNotOne_refusesNamingTheRowAndTheWords() {
        // Given
        InputRecord record = row(3, "EQUITY", CellDetail.def());
        record.getRecord().put(ExcelHeaders.SEGMENT, CellDetail.of(ExcelDataType.STRING, "intra"));

        // When
        BadRequestException refusal = assertThrows(BadRequestException.class, () -> parser.toRequest(record));

        // Then
        assertEquals("Row 3, SEGMENT: \"intra\" is not one of [DELIVERY, INTRADAY, FUTURES, OPTIONS, NA]",
                refusal.getMessage());
    }

    @Test
    void toRequest_whenTheBrokerIsNotOne_refusesNamingTheRowAndTheWords() {
        // Given -- the broker in the wrong case (W-302, D-608)
        InputRecord record = row(3, "EQUITY", CellDetail.def());
        record.getRecord().put(ExcelHeaders.BROKER_NAME, CellDetail.of(ExcelDataType.STRING, "Zerodha"));

        // When
        BadRequestException refusal = assertThrows(BadRequestException.class, () -> parser.toRequest(record));

        // Then
        assertEquals("Row 3, BROKER NAME: \"Zerodha\" is not one of [UPSTOX, FYERS, ZERODHA]", refusal.getMessage());
    }

    @Test
    void toRequest_whenTheAssetTypeIsNotOne_refusesNamingTheRowAndTheWords() {
        // Given
        InputRecord record = row(3, "STOCK", CellDetail.def());

        // When
        BadRequestException refusal = assertThrows(BadRequestException.class, () -> parser.toRequest(record));

        // Then -- every constant is listed; a LAND_OR_BUILDING row is refused on its own (D-609 C2a)
        assertEquals("Row 3, ASSET TYPE: \"STOCK\" is not one of "
                + "[EQUITY, MUTUAL_FUND, BOND, GOLD_BOND, FD, INSURANCE, LAND_OR_BUILDING]", refusal.getMessage());
    }

    @Test
    void toRequest_whenTheTransactionTypeIsNotOne_refusesNamingTheRowAndTheWords() {
        // Given
        InputRecord record = row(3, "EQUITY", CellDetail.def());
        record.getRecord().put(ExcelHeaders.TRANSACTION_TYPE, CellDetail.of(ExcelDataType.STRING, "buy"));

        // When
        BadRequestException refusal = assertThrows(BadRequestException.class, () -> parser.toRequest(record));

        // Then
        assertEquals("Row 3, TRANSACTION TYPE: \"buy\" is not one of [BUY, SELL]", refusal.getMessage());
    }

    @Test
    void toRequest_whenTheBrokerIsBlank_refusesRatherThanStoringNone() {
        // Given -- a required column has no JSON default to fall back on (D-609 C1a)
        InputRecord record = row(3, "EQUITY", CellDetail.def());
        record.getRecord().put(ExcelHeaders.BROKER_NAME, CellDetail.def());

        // When
        BadRequestException refusal = assertThrows(BadRequestException.class, () -> parser.toRequest(record));

        // Then
        assertEquals("Row 3, BROKER NAME: blank; one of [UPSTOX, FYERS, ZERODHA] is needed", refusal.getMessage());
    }

    @Test
    void toRequest_whenTheWorkbookHasNoTransactionTypeColumn_refusesRatherThanStoringNone() {
        // Given
        InputRecord record = row(3, "EQUITY", CellDetail.def());
        record.getRecord().remove(ExcelHeaders.TRANSACTION_TYPE);

        // When
        BadRequestException refusal = assertThrows(BadRequestException.class, () -> parser.toRequest(record));

        // Then
        assertEquals("Row 3, TRANSACTION TYPE: blank; one of [BUY, SELL] is needed", refusal.getMessage());
    }

    @Test
    void parse_whenATemplateFromBeforeW372CarriesAnEmailColumn_readsTheTradeAndIgnoresIt() throws IOException {
        // Given — the template served before W-372 began with an EMAIL column the upload never read
        MockMultipartFile upload = workbook(List.of("EMAIL", "STOCK CODE", "STOCK NAME", "EXCHANGE NAME", "BROKER NAME",
                "ASSET TYPE", "PRICE", "QUANTITY", "TRANSACTION TYPE", "TRANSACTION DATE", "BROKER CHARGES", "MISC CHARGES"),
                List.of("someone@example.com", "INFY", "Infosys", "NSE", "ZERODHA", "EQUITY", 1500.0, 2.0, "BUY",
                        LocalDate.of(2026, 6, 10), 0.0, 0.0));

        // When
        List<SheetRow<AssetRequest>> trades = new AssetRequestParser("Q1").parse(upload);

        // Then
        assertEquals(1, trades.size());
        assertEquals("INFY", trades.getFirst().request().getStockCode());
    }

    @Test
    void parse_whenATemplateFromBeforeW505bCarriesAnAccountTypeColumn_refusesNamingIt() throws IOException {
        // Given — the template served before W-505b had an ACCOUNT TYPE column; a row's holder is now its ACCOUNT HOLDER alone
        MockMultipartFile upload = workbook(List.of("STOCK CODE", "STOCK NAME", "EXCHANGE NAME", "BROKER NAME", "ACCOUNT TYPE",
                "ASSET TYPE", "PRICE", "QUANTITY", "TRANSACTION TYPE", "TRANSACTION DATE", "BROKER CHARGES", "MISC CHARGES"),
                List.of("INFY", "Infosys", "NSE", "ZERODHA", "OUTSOURCED", "EQUITY", 1500.0, 2.0, "BUY", LocalDate.of(2026, 6, 10), 0.0,
                        0.0));

        // When
        BadRequestException refusal = assertThrows(BadRequestException.class, () -> new AssetRequestParser("Q1").parse(upload));

        // Then
        assertEquals("The ACCOUNT TYPE column is no longer read: a row's ACCOUNT HOLDER names whose trade it is; remove the column",
                refusal.getMessage());
    }

    private static MockMultipartFile workbook(List<String> headers, List<Object> values) throws IOException {
        try (XSSFWorkbook book = new XSSFWorkbook(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet();
            fill(sheet.createRow(0), headers);
            fill(sheet.createRow(1), values);
            book.write(bytes);
            return new MockMultipartFile("file", "old-template.xlsx",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", bytes.toByteArray());
        }
    }

    /** The header is the spreadsheet's row 1; row 3 is left empty, so the second trade is its row 4. */
    @Test
    void parse_whenARowIsLeftEmpty_numbersEachTradeAsTheSpreadsheetDoes() throws IOException {
        // Given
        MockMultipartFile upload = sheet(HEADERS, INFY, List.of(), changed(PRICE, 1600.0));

        // When
        List<SheetRow<AssetRequest>> trades = parser.parse(upload);

        // Then
        assertThat(trades).extracting(SheetRow::row).containsExactly(2, 4);
    }

    @Test
    void parse_whenTheSheetDoesNotFit_givesTheReasonTheRowAndTheColumn() throws IOException {
        // Given — the header without PRICE, and a second trade in the spreadsheet's row 3 with a fault
        List<String> withoutPrice = HEADERS.stream().filter(header -> !header.equals("PRICE")).toList();
        List<Object> older = new ArrayList<>(INFY);
        older.remove(PRICE);

        // When / Then
        assertThat(refusal(sheet(withoutPrice, older))).isEqualTo(new SheetRefusal(Reason.COLUMN_MISSING, Optional.empty(), Optional.of("PRICE"),
                List.of(), Optional.empty()));
        assertThat(refusal(sheet(HEADERS, INFY, changed(PRICE, "ten")))).isEqualTo(atCell(Reason.CELL_NOT_READ, "PRICE", List.of()));
        assertThat(refusal(sheet(HEADERS, INFY, changed(BROKER, "Zerodha")))).isEqualTo(atCell(Reason.WORD_NOT_KNOWN, "BROKER NAME", BROKERS));
        assertThat(refusal(sheet(HEADERS, INFY, changed(BROKER, " ")))).isEqualTo(atCell(Reason.CELL_MISSING, "BROKER NAME", BROKERS));
        assertThat(refusal(sheet(HEADERS, INFY, changed(CHARGES, " ")))).isEqualTo(atCell(Reason.CELL_MISSING, "BROKER CHARGES", List.of()));
        assertThat(refusal(sheet(HEADERS, INFY, changed(TYPE, "GOLD_BOND")))).isEqualTo(atCell(Reason.CELL_MISSING, "MATURITY DATE", List.of()));
        assertThat(refusal(sheet(HEADERS, INFY, changed(TYPE, "LAND_OR_BUILDING")))).isEqualTo(new SheetRefusal(Reason.TRADE_REFUSED, Optional.of(3),
                Optional.empty(), List.of(), Optional.of(new TradeRefusal(TradeRefusalReason.NOT_A_BROKER_TRADE, Optional.of("assetType"), List.of(),
                Optional.empty(), Optional.empty()))));
        assertThat(refusal(sheet(HEADERS.subList(0, HEADERS.size() - 1), INFY.subList(0, INFY.size() - 1))))
                .as("MISC CHARGES has no header").isEqualTo(new SheetRefusal(Reason.COLUMN_MISSING, Optional.empty(), Optional.of("MISC CHARGES"),
                        List.of(), Optional.empty()));
    }

    @Test
    void parse_whenAValueHasNoHeader_namesTheColumnByItsLetter() throws IOException {
        // Given — 11 headers, A to K, and a twelfth value in row 2
        List<Object> stray = new ArrayList<>(INFY);
        stray.add("stray");

        // When / Then
        assertThat(refusal(sheet(HEADERS, stray))).isEqualTo(new SheetRefusal(Reason.VALUE_WITHOUT_HEADER, Optional.of(2), Optional.of("L"),
                List.of(), Optional.empty()));
    }

    @Test
    void parse_whenTheFileOrTheQuarterDoesNotFit_saysWhich() throws IOException {
        // Given — a workbook of one sheet, Q1's
        MockMultipartFile good = sheet(HEADERS, INFY);
        String xlsx = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

        // When / Then
        assertThat(refusal(new MockMultipartFile("file", "a.csv", "text/csv", new byte[] {1}))).isEqualTo(whole(Reason.NOT_A_WORKBOOK));
        assertThat(refusal(new MockMultipartFile("file", "a.xlsx", xlsx, "a,b".getBytes(StandardCharsets.US_ASCII)))).isEqualTo(whole(Reason.NOT_A_WORKBOOK));
        assertThat(refusal(new MockMultipartFile("file", "a.xlsx", xlsx, new byte[0]))).isEqualTo(whole(Reason.FILE_EMPTY));
        assertThat(refusal(blankSheet("Sheet1"))).isEqualTo(whole(Reason.QUARTER_SHEET_MISSING));
        assertThat(parser.parse(blankSheet("Q1"))).isEmpty();
        assertThat(RefusalFacts.of(() -> new AssetRequestParser("Q2").parse(good))).isEqualTo(whole(Reason.QUARTER_SHEET_MISSING));
        assertThat(RefusalFacts.of(() -> new AssetRequestParser("Q5").parse(good))).isEqualTo(whole(Reason.QUARTER_NOT_KNOWN));
    }

    /** What a person's trades are is never in the log: not of a sheet that is read, nor of one with a cell that does not fit (W-860). */
    @Test
    void parse_whenRowsAreRead_logsHowManyAndNothingOfThem() throws IOException {
        // Given
        MockMultipartFile good = sheet(HEADERS, INFY, INFY);
        List<String> withTime = new ArrayList<>(HEADERS);
        withTime.add("ORDER EXECUTION TIME");
        List<Object> badTime = new ArrayList<>(INFY);
        badTime.add("ten past nine");

        // When
        try (LogCapture logs = LogCapture.on(AssetRequestParserImpl.class)) {
            parser.parse(good);
            refusal(sheet(withTime, badTime));

            // Then
            assertThat(logs.messages()).contains("INFO Read 2 rows of a template's Q1 sheet")
                    .noneMatch(line -> line.contains("INFY") || line.contains("Infosys") || line.contains("1500") || line.contains("ten past nine"));
        }
    }

    private static final List<String> HEADERS = List.of("STOCK CODE", "STOCK NAME", "EXCHANGE NAME", "BROKER NAME", "ASSET TYPE", "PRICE",
            "QUANTITY", "TRANSACTION TYPE", "TRANSACTION DATE", "BROKER CHARGES", "MISC CHARGES");
    private static final List<Object> INFY = List.of("INFY", "Infosys", "NSE", "ZERODHA", "EQUITY", 1500.0, 2.0, "BUY", LocalDate.of(2026, 6, 10),
            0.0, 0.0);
    private static final int BROKER = 3;
    private static final int TYPE = 4;
    private static final int PRICE = 5;
    private static final int CHARGES = 9;
    private static final List<String> BROKERS = List.of("UPSTOX", "FYERS", "ZERODHA");

    private static List<Object> changed(int column, Object value) {
        List<Object> row = new ArrayList<>(INFY);
        row.set(column, value);
        return row;
    }

    private Object refusal(MockMultipartFile upload) {
        return RefusalFacts.of(() -> parser.parse(upload));
    }

    private static SheetRefusal whole(Reason reason) {
        return new SheetRefusal(reason, Optional.empty(), Optional.empty(), List.of(), Optional.empty());
    }

    private static SheetRefusal atCell(Reason reason, String column, List<String> accepted) {
        return new SheetRefusal(reason, Optional.of(3), Optional.of(column), accepted, Optional.empty());
    }

    /** The one-trade sheet with a column put in after BROKER NAME, its heading changed to {@code heading} before it is saved. */
    private static MockMultipartFile withAColumnAfterTheBroker(Object heading, Object value) throws IOException {
        List<String> headers = new ArrayList<>(HEADERS);
        headers.add(TYPE, "SPARE");
        List<Object> trade = new ArrayList<>(INFY);
        trade.add(TYPE, value);
        try (XSSFWorkbook book = new XSSFWorkbook(sheet(headers, trade).getInputStream());
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            Row header = book.getSheetAt(0).getRow(0);
            header.removeCell(header.getCell(TYPE));
            if (heading instanceof Double number) {
                header.createCell(TYPE).setCellValue(number);
            }
            if ("".equals(value)) {
                Row row = book.getSheetAt(0).getRow(1);
                row.removeCell(row.getCell(TYPE));
            }
            book.write(bytes);
            return new MockMultipartFile("file", "template.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    bytes.toByteArray());
        }
    }

    @Test
    void parse_whenAHeadingBetweenTwoIsEmpty_readsEachValueUnderItsOwnHeading() throws IOException {
        // When — W-868: the empty heading was skipped, so EQUITY was read as the price
        AssetRequest trade = parser.parse(withAColumnAfterTheBroker("", "")).getFirst().request();

        // Then
        assertThat(trade.getAssetType()).isEqualTo(AssetType.EQUITY);
        assertThat(trade.getQuantity()).isEqualTo(2.0);
    }

    @Test
    void parse_whenAValueStandsUnderAnEmptyHeading_refusesNamingItsColumnByLetter() throws IOException {
        // Given — BROKER NAME is the fourth column, D
        MockMultipartFile upload = withAColumnAfterTheBroker("", "note");

        // When / Then
        assertThat(refusal(upload)).isEqualTo(new SheetRefusal(Reason.VALUE_WITHOUT_HEADER, Optional.of(2), Optional.of("E"), List.of(),
                Optional.empty()));
    }

    @Test
    void parse_whenAHeadingIsANumber_leavesItsColumnUnreadAsAnyWordItDoesNotKnow() throws IOException {
        // When
        AssetRequest trade = parser.parse(withAColumnAfterTheBroker(2026.0, "note")).getFirst().request();

        // Then
        assertThat(trade.getAssetType()).isEqualTo(AssetType.EQUITY);
        assertThat(trade.getQuantity()).isEqualTo(2.0);
    }

    /** A sheet with the header in its row 1 and each trade in the next; a trade with no values leaves its row unwritten. */
    @SafeVarargs
    private static MockMultipartFile sheet(List<String> headers, List<Object>... trades) throws IOException {
        try (XSSFWorkbook book = new XSSFWorkbook(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet();
            fill(sheet.createRow(0), headers);
            for (int place = 0; place < trades.length; place++) {
                if (!trades[place].isEmpty()) {
                    fill(sheet.createRow(place + 1), trades[place]);
                }
            }
            book.write(bytes);
            return new MockMultipartFile("file", "template.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    bytes.toByteArray());
        }
    }

    /** A workbook of one sheet with nothing in it, not even a header (W-953). */
    private static MockMultipartFile blankSheet(String name) throws IOException {
        try (XSSFWorkbook book = new XSSFWorkbook(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            book.createSheet(name);
            book.write(bytes);
            return new MockMultipartFile("file", "blank.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", bytes.toByteArray());
        }
    }

    private static void fill(Row row, List<?> values) {
        for (int column = 0; column < values.size(); column++) {
            Cell cell = row.createCell(column);
            switch (values.get(column)) {
                case String text -> cell.setCellValue(text);
                case Double number -> cell.setCellValue(number);
                case LocalDate date -> cell.setCellValue(date);
                default -> throw new IllegalArgumentException("No cell for " + values.get(column));
            }
        }
    }
}
