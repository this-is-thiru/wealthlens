package com.thiru.wealthlens.integration;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.LastlyPerformedCorporateAction;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.ValidatableResponse;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * A Zerodha tradebook imported through V2 (W-440c1, D-1057, D-1058). The workbooks are built here in the layout the owner's samples
 * show — 14 rows above the header, the header and data from column B, dates and times as text, quantity and price as numbers,
 * {@code Auction} a boolean — with made-up ISINs, ids and codes; no sample row is copied. Every refusal refuses the whole file
 * (C3a), so each refusal case checks that nothing was recorded.
 */
class BrokerImportIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "broker-import@example.com";
    private static final String ADMIN = "broker-import-admin@example.com";
    private static final String HOLDER = "Holder One";
    private static final String ACME_ISIN = "INE000A01011";
    private static final String FUND_ISIN = "INF000A01AB1";
    private static final String ACME_SCRIP = "500000";
    private static final LocalDate START = LocalDate.of(2025, 4, 1);
    private static final String[] UPSTOX_HEADER = {"Date", "Company", "Amount", "Exchange", "Segment", "Scrip Code", "Instrument Type",
        "Trade Num", "Trade Time", "Side", "Quantity", "Price"};
    private static final String[] HEADER = {"Symbol", "ISIN", "Trade Date", "Exchange", "Segment", "Series", "Trade Type", "Auction",
        "Quantity", "Price", "Trade ID", "Order ID", "Order Execution Time"};

    @BeforeEach
    void registerTheInstruments() {
        Map<String, Object> scripCode = alias(ACME_SCRIP, "ACME");
        scripCode.put("kind", "SCRIP_CODE");
        scripCode.put("brokerName", "UPSTOX");
        given().header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(ContentType.JSON)
                .body(Map.of("aliases", List.of(alias(ACME_ISIN, "ACME"), alias(FUND_ISIN, "ACME_FUND"), scripCode)))
                .post("/api/v1/admin/portfolio/instrument-aliases").then().statusCode(200);
    }

    @Test
    void importTrades_whenAnUpstoxEquityFileListsNewestFirst_recordsEachInExecutionOrder() {
        // Given — Upstox writes the newest trade first
        setStart(START, "UPSTOX").statusCode(200);
        byte[] file = upstox(upstoxRow(45813, "Sell", 4, 120.25, "10000003", "14:05:00"),
                upstoxRow(45779, "Buy", 10, 100.5, "10000001", "09:30:15"));

        // When
        importFile(file, "UPSTOX").statusCode(200).body(containsString("2 recorded, 0 already recorded"));

        // Then — dates from Excel's day numbers, counted by hand from day 0 = 1899-12-30: 45779 is 2025-05-02, 45813 is 2025-06-05
        assertThat(transactionsOf(USER)).extracting(TransactionEntity::getTransactionDate)
                .containsExactlyInAnyOrder(LocalDate.of(2025, 5, 2), LocalDate.of(2025, 6, 5));
        assertThat(transactionsOf(USER)).allSatisfy(trade -> {
            assertThat(trade.getStockCode()).isEqualTo("ACME");
            assertThat(trade.getBrokerName()).isEqualTo(BrokerName.UPSTOX);
        });
        assertThat(lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(6.0);
        importFile(file, "UPSTOX").statusCode(200).body(containsString("0 recorded, 2 already recorded"));
    }

    @Test
    void importTrades_whenAnUpstoxCellIsNotWhatLayoutCWrites_refusesTheFileNamingRowColumnAndValue() {
        // Given
        setStart(START, "UPSTOX").statusCode(200);
        Map<String, Consumer<Object[]>> mistakes = new HashMap<>();
        mistakes.put("Side", row -> row[9] = "BUY");
        mistakes.put("Exchange", row -> row[3] = "BMF");
        mistakes.put("Segment", row -> row[4] = "MF");
        mistakes.put("Instrument Type", row -> row[6] = "MF");
        mistakes.put("Amount", row -> row[2] = 1005.01);
        mistakes.put("Date", row -> row[0] = "01-05-2025");
        mistakes.put("Trade Time", row -> row[8] = "09:30");
        mistakes.put("Quantity", row -> row[10] = 2.5);
        mistakes.put("Scrip Code", row -> row[5] = "");

        mistakes.forEach((column, mistake) -> {
            Object[] row = upstoxRow(45779, "Buy", 10, 100.5, "10000001", "09:30:15");
            mistake.accept(row);

            // When / Then — the header is row 10, so the first trade is row 11
            importFile(upstox(row), "UPSTOX").statusCode(400).body("detail", containsString("Row 11"))
                    .body("detail", containsString(column));
        });
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenAnUpstoxDateIsNotAWholeDayInADateCell_refusesIt() {
        // Given — a part day, and a day number in a cell not formatted as a date
        setStart(START, "UPSTOX").statusCode(200);
        Object[] partDay = upstoxRow(45779.5, "Buy", 10, 100.5, "10000001", "09:30:15");
        Object[] plainNumber = upstoxRow(45779, "Buy", 10, 100.5, "10000001", "09:30:15");
        plainNumber[0] = 45779;

        // When / Then
        importFile(upstox(partDay), "UPSTOX").statusCode(400).body("detail", containsString("Row 11, Date"));
        importFile(upstox(plainNumber), "UPSTOX").statusCode(400).body("detail", containsString("Row 11, Date"));
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenAnUpstoxScripCodeIsNotRegistered_refusesTheFileNamingIt() {
        // Given
        setStart(START, "UPSTOX").statusCode(200);
        Object[] row = upstoxRow(45779, "Buy", 10, 100.5, "10000001", "09:30:15");
        row[5] = "999999";

        // When / Then
        importFile(upstox(row), "UPSTOX").statusCode(400).body("detail", containsString("999999"));
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenAnUpstoxFileIsAFundLayout_refusesItUntilRuled() {
        // Given — layout A's header (funds, 15 columns), which waits on C6 and C10
        setStart(START, "UPSTOX").statusCode(200);
        String[] fundHeader = {"Date", "Company", "Amount", "Exchange", "Segment", "Scrip Code", "Instrument Type", "Trade Num",
            "Trade Time", "Side", "Quantity", "Price", "Multiply", "Strike Price", "Expiry"};

        // When / Then
        importFile(upstoxWorkbook(fundHeader, List.<Object[]>of()), "UPSTOX").statusCode(400).body("detail", containsString("header"));
    }

    @Test
    void importTrades_whenEveryRowPasses_recordsEachThroughV2() {
        // Given
        setStart(START).statusCode(200);
        byte[] file = tradebook(equity("2025-05-02", "buy", 10, 100.5, "T1", "O1"), equity("2025-05-02", "buy", 5, 101, "T2", "O2"),
                equity("2025-06-10", "sell", 12, 120, "T3", "O3"));

        // When
        importFile(file, "ZERODHA").statusCode(200).body(containsString("3 recorded, 0 already recorded"));

        // Then — FIFO: the 10 sold whole, 2 of the 5, so 3 held
        assertThat(transactionsOf(USER)).hasSize(3);
        assertThat(lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(3.0);
        assertThat(transactionsOf(USER)).allSatisfy(trade -> {
            assertThat(trade.getStockCode()).isEqualTo("ACME");
            assertThat(trade.getBrokerName()).isEqualTo(BrokerName.ZERODHA);
            assertThat(trade.getAccountHolder()).isEqualTo(HOLDER);
        });
    }

    @Test
    void importTrades_whenTheFileListsTheSaleFirst_recordsInExecutionOrder() {
        // Given — newest first; the sale would find no lot if recorded in file order
        setStart(START).statusCode(200);
        byte[] file = tradebook(equity("2025-06-10", "sell", 4, 120, "T2", "O2"), equity("2025-05-02", "buy", 10, 100, "T1", "O1"));

        // When / Then
        importFile(file, "ZERODHA").statusCode(200).body(containsString("2 recorded"));
        assertThat(lotsOf(USER).stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(6.0);
    }

    @Test
    void importTrades_whenTheSameFileIsSentAgain_recordsNothingTwice() {
        // Given
        setStart(START).statusCode(200);
        byte[] file = tradebook(equity("2025-05-02", "buy", 10, 100.5, "T1", "O1"), equity("2025-05-03", "buy", 5, 101, "T2", "O2"));
        importFile(file, "ZERODHA").statusCode(200);

        // When / Then
        importFile(file, "ZERODHA").statusCode(200).body(containsString("0 recorded, 2 already recorded"));
        assertThat(transactionsOf(USER)).hasSize(2);
    }

    @Test
    void importTrades_whenTwoRowsAreEqual_recordsBothAndASecondSendNeither() {
        // Given — two fills of one order at one price and time, as the owner's Fyers file shows; equal in every field V2 keeps
        setStart(START).statusCode(200);
        byte[] file = tradebook(equity("2025-05-02", "buy", 1, 634, "T1", "O1"), equity("2025-05-02", "buy", 1, 634, "T2", "O1"));

        // When / Then
        importFile(file, "ZERODHA").statusCode(200).body(containsString("2 recorded, 0 already recorded"));
        importFile(file, "ZERODHA").statusCode(200).body(containsString("0 recorded, 2 already recorded"));
        assertThat(transactionsOf(USER)).hasSize(2);
    }

    @Test
    void importTrades_whenAFundIsBoughtAndPartSold_keepsTheFractionalUnits() {
        // Given
        setStart(START).statusCode(200);
        byte[] file = tradebook(fund("2025-05-02", "buy", 7.875, 126.97, "M1"), fund("2025-06-02", "sell", 3.68, 135.88, "M2"));

        // When
        importFile(file, "ZERODHA").statusCode(200).body(containsString("2 recorded"));

        // Then — 7.875 - 3.68, by hand
        assertThat(lotsOf(USER)).singleElement().satisfies(lot -> {
            assertThat(lot.getAssetType()).isEqualTo(AssetType.MUTUAL_FUND);
            assertThat(lot.getQuantity()).isEqualTo(4.195, org.assertj.core.data.Offset.offset(1e-9));
        });
    }

    @Test
    void importTrades_whenNoStartIsSet_refusesTheFile() {
        // When / Then
        importFile(tradebook(equity("2025-05-02", "buy", 10, 100, "T1", "O1")), "ZERODHA").statusCode(400)
                .body("detail", containsString("start"));
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenARowIsBeforeTheStart_refusesTheFileNamingTheDate() {
        // Given
        setStart(START).statusCode(200);

        // When / Then
        importFile(tradebook(equity("2025-05-02", "buy", 10, 100, "T1", "O1"), equity("2025-03-31", "buy", 1, 100, "T2", "O2")),
                "ZERODHA").statusCode(400).body("detail", containsString("2025-04-01")).body("detail", containsString("Row 17"));
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void setStart_whenSetAgain_keepsTheSameDateAndRefusesAnother() {
        // When / Then
        setStart(START).statusCode(200);
        setStart(START).statusCode(200);
        setStart(START.plusDays(1)).statusCode(400).body("detail", containsString("2025-04-01"));
    }

    @Test
    void importTrades_whenAnIsinIsNotRegistered_refusesTheFileNamingIt() {
        // Given
        setStart(START).statusCode(200);
        String[] row = equity("2025-05-02", "buy", 10, 100, "T1", "O1");
        row[1] = "INE999Z01019";

        // When / Then
        importFile(tradebook(equity("2025-05-02", "buy", 1, 100, "T0", "O0"), row), "ZERODHA").statusCode(400)
                .body("detail", containsString("INE999Z01019"));
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenACellIsNotWhatTheLayoutWrites_refusesTheFileNamingRowColumnAndValue() {
        // Given
        setStart(START).statusCode(200);
        Map<String, Consumer<String[]>> mistakes = new HashMap<>();
        mistakes.put("Trade Type", row -> row[6] = "BUY");
        mistakes.put("Exchange", row -> row[3] = "BMF");
        mistakes.put("Series", row -> row[5] = "BE");
        mistakes.put("Segment", row -> row[4] = "FO");
        mistakes.put("Trade Date", row -> row[2] = "02-05-2025");
        mistakes.put("Order Execution Time", row -> row[12] = "2025-05-03T10:00:00");
        mistakes.put("Quantity", row -> row[8] = "2.5");
        mistakes.put("Price", row -> row[9] = "0");
        mistakes.put("Trade ID", row -> row[10] = "");
        mistakes.put("Symbol", row -> row[0] = "");

        mistakes.forEach((column, mistake) -> {
            String[] row = equity("2025-05-02", "buy", 10, 100, "T1", "O1");
            mistake.accept(row);

            // When / Then
            importFile(tradebook(row), "ZERODHA").statusCode(400).body("detail", containsString("Row 16"))
                    .body("detail", containsString(column));
        });
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenARowIsAnAuctionTrade_refusesIt() {
        // Given
        setStart(START).statusCode(200);
        String[] row = equity("2025-05-02", "buy", 10, 100, "T1", "O1");
        row[7] = "true";

        // When / Then
        importFile(tradebook(row), "ZERODHA").statusCode(400).body("detail", containsString("Auction"));
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenTheHeaderIsNotZerodhas_refusesTheFile() {
        // Given
        setStart(START).statusCode(200);
        String[] renamed = HEADER.clone();
        renamed[10] = "Trade Number";

        // When / Then
        importFile(workbook(renamed, List.<String[]>of(equity("2025-05-02", "buy", 10, 100, "T1", "O1"))), "ZERODHA").statusCode(400)
                .body("detail", containsString("header"));
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenTheBrokerIsNotYetServed_refusesIt() {
        // When / Then
        importFile(tradebook(equity("2025-05-02", "buy", 10, 100, "T1", "O1")), "FYERS").statusCode(400)
                .body("detail", containsString("FYERS"));
    }

    @Test
    void importTrades_whenARowIsBeforeAnActionAlreadyPerformed_refusesItNamingTheAction() {
        // Given — a split recorded on 2025-07-01, already performed for this user's Zerodha ACME
        setStart(START).statusCode(200);
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode("ACME");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRecordDate(LocalDate.of(2025, 7, 1));
        corporateActionRepository.save(split);
        lastlyPerformedCorporateActionRepo.save(LastlyPerformedCorporateAction.builder().email(USER).stockCode("ACME")
                .assetType(AssetType.EQUITY).actionType(CorporateActionType.STOCK_SPLIT).actionDate(LocalDate.of(2025, 7, 1))
                .brokerName(BrokerName.ZERODHA).build());

        // When / Then — a buy before it would miss the split
        importFile(tradebook(equity("2025-06-02", "buy", 10, 100, "T1", "O1")), "ZERODHA").statusCode(400)
                .body("detail", containsString("STOCK_SPLIT")).body("detail", containsString("2025-07-01"));
        assertThat(transactionsOf(USER)).isEmpty();
    }

    @Test
    void importTrades_whenV2RefusesARowAfterTheChecks_saysWhatWasRecordedAndASecondSendRecordsTheRest() {
        // Given — the sale finds no lot until the buy before it is in the file
        setStart(START).statusCode(200);
        String[] buy = equity("2025-05-02", "buy", 10, 100, "T1", "O1");
        String[] sell = equity("2025-06-02", "sell", 4, 110, "T2", "O2");
        String[] lateBuy = equity("2025-06-01", "buy", 1, 100, "T3", "O3");
        sell[8] = "11";

        // When — the oversale is refused by V2 after the buy was recorded
        importFile(tradebook(buy, sell), "ZERODHA").statusCode(400).body("detail", containsString("Row 17"))
                .body("detail", containsString("1 recorded"));

        // Then — the fixed file records only what was not recorded
        sell[8] = "4";
        importFile(tradebook(buy, lateBuy, sell), "ZERODHA").statusCode(200).body(containsString("2 recorded, 1 already recorded"));
        assertThat(transactionsOf(USER)).hasSize(3);
    }

    /** Sent through {@link HttpClient}: a RestAssured call other than POST throws inside its Groovy dispatch in this suite. */
    private Answer setStart(LocalDate startsOn) {
        return setStart(startsOn, "ZERODHA");
    }

    private Answer setStart(LocalDate startsOn, String broker) {
        String body = "{\"brokerName\":\"" + broker + "\",\"accountHolder\":\"" + HOLDER + "\",\"startsOn\":\"" + startsOn + "\"}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(RestAssured.baseURI + ":" + RestAssured.port
                        + "/api/v1/me/portfolio/broker-import-starts"))
                .header("Authorization", "Bearer " + generateToken(USER)).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return new Answer(client.send(request, HttpResponse.BodyHandlers.ofString()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private record Answer(HttpResponse<String> response) {

        Answer statusCode(int expected) {
            assertThat(response.statusCode()).as(response.body()).isEqualTo(expected);
            return this;
        }

        Answer body(String path, org.hamcrest.Matcher<String> matcher) {
            org.hamcrest.MatcherAssert.assertThat(JsonPath.from(response.body()).getString(path), matcher);
            return this;
        }
    }

    private ValidatableResponse importFile(byte[] file, String broker) {
        return given().header("Authorization", "Bearer " + generateToken(USER)).multiPart("file", "tradebook.xlsx", file)
                .multiPart("brokerName", broker).multiPart("accountHolder", HOLDER).multiPart("accountType", "SELF")
                .post("/api/v1/me/portfolio/transactions/broker-imports").then();
    }

    private static String[] equity(String date, String side, double quantity, double price, String tradeId, String orderId) {
        return new String[] {"ACME", ACME_ISIN, date, "NSE", "EQ", "EQ", side, "false", String.valueOf(quantity),
            String.valueOf(price), tradeId, orderId, date + "T10:15:30"};
    }

    private static String[] fund(String date, String side, double quantity, double nav, String id) {
        return new String[] {"ACME FUND - DIRECT PLAN", FUND_ISIN, date, "BSE", "MF", "", side, "false", String.valueOf(quantity),
            String.valueOf(nav), id, id, date + "T00:00:00"};
    }

    private static byte[] tradebook(String[]... rows) {
        return workbook(HEADER, Arrays.asList(rows));
    }

    /** Zerodha's layout: rows 1 – 14 above the header (a client line among them), header on row 15, cells from column B. */
    private static byte[] workbook(String[] header, List<String[]> rows) {
        try (Workbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet("Equity");
            Row client = sheet.createRow(6);
            client.createCell(1).setCellValue("Client ID");
            client.createCell(2).setCellValue("XX0000");
            Row head = sheet.createRow(14);
            for (int column = 0; column < header.length; column++) {
                head.createCell(column + 1).setCellValue(header[column]);
            }
            for (int index = 0; index < rows.size(); index++) {
                Row row = sheet.createRow(15 + index);
                String[] cells = rows.get(index);
                for (int column = 0; column < cells.length; column++) {
                    write(row, column + 1, column, cells[column]);
                }
            }
            book.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void write(Row row, int cellIndex, int column, String value) {
        switch (column) {
            case 7 -> row.createCell(cellIndex).setCellValue(Boolean.parseBoolean(value));
            case 8, 9 -> row.createCell(cellIndex).setCellValue(Double.parseDouble(value));
            default -> row.createCell(cellIndex).setCellValue(value);
        }
    }

    /** Upstox layout C's cells: day number, company, amount, exchange, segment, scrip code, type, trade number, time, side, quantity, price. */
    private static Object[] upstoxRow(double day, String side, double quantity, double price, String tradeNumber, String time) {
        return new Object[] {day, "Acme Ltd", quantity * price, "NSE", "EQ", ACME_SCRIP, "Equity", tradeNumber, time, side, quantity, price};
    }

    private static byte[] upstox(Object[]... rows) {
        return upstoxWorkbook(UPSTOX_HEADER, Arrays.asList(rows));
    }

    /** Upstox's layout: a title, a client block (rows 1 – 8), the header on row 10 from column A, a date cell styled dd-MM-yyyy. */
    private static byte[] upstoxWorkbook(String[] header, List<Object[]> rows) {
        try (Workbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet("TRADE");
            sheet.createRow(0).createCell(0).setCellValue("TRADE STATEMENT");
            Row client = sheet.createRow(3);
            client.createCell(0).setCellValue("UCC");
            client.createCell(1).setCellValue("XXXXXX");
            Row head = sheet.createRow(9);
            for (int column = 0; column < header.length; column++) {
                head.createCell(column).setCellValue(header[column]);
            }
            org.apache.poi.ss.usermodel.CellStyle dateStyle = book.createCellStyle();
            dateStyle.setDataFormat(book.getCreationHelper().createDataFormat().getFormat("dd-MM-yyyy"));
            for (int index = 0; index < rows.size(); index++) {
                Row row = sheet.createRow(10 + index);
                Object[] cells = rows.get(index);
                for (int column = 0; column < cells.length; column++) {
                    org.apache.poi.ss.usermodel.Cell cell = row.createCell(column);
                    if (cells[column] instanceof Integer unstyled) {
                        cell.setCellValue(unstyled);
                    } else if (cells[column] instanceof Double number) {
                        cell.setCellValue(number);
                        if (column == 0) {
                            cell.setCellStyle(dateStyle);
                        }
                    } else {
                        cell.setCellValue((String) cells[column]);
                    }
                }
            }
            book.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<String, Object> alias(String isin, String stockCode) {
        Map<String, Object> alias = new HashMap<>();
        alias.put("kind", "ISIN");
        alias.put("brokerName", null);
        alias.put("value", isin);
        alias.put("stockCode", stockCode);
        return alias;
    }

    private List<TransactionEntity> transactionsOf(String email) {
        return new ArrayList<>(transactionRepository.findAll().stream().filter(trade -> email.equals(trade.getEmail())).toList());
    }

    private List<AssetEntity> lotsOf(String email) {
        return portfolioRepository.findAll().stream().filter(lot -> email.equals(lot.getEmail()) && lot.getQuantity() > 0).toList();
    }
}
