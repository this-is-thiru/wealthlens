package com.thiru.wealthlens.portfolio.importing.service.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.shared.dto.InputRecord;
import com.thiru.wealthlens.shared.dto.enums.ExcelDataType;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.parser.CellDetail;
import com.thiru.wealthlens.shared.util.transaction.ExcelHeaders;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
        List<AssetRequest> trades = new AssetRequestParser("Q1").parse(upload);

        // Then
        assertEquals(1, trades.size());
        assertEquals("INFY", trades.getFirst().getStockCode());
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
            Row header = sheet.createRow(0);
            Row trade = sheet.createRow(1);
            for (int column = 0; column < headers.size(); column++) {
                header.createCell(column).setCellValue(headers.get(column));
                Cell cell = trade.createCell(column);
                switch (values.get(column)) {
                    case String text -> cell.setCellValue(text);
                    case Double number -> cell.setCellValue(number);
                    case LocalDate date -> cell.setCellValue(date);
                    default -> throw new IllegalArgumentException("No cell for " + values.get(column));
                }
            }
            book.write(bytes);
            return new MockMultipartFile("file", "old-template.xlsx",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", bytes.toByteArray());
        }
    }
}
