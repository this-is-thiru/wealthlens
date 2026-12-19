package com.thiru.wealthlens.integration;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;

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
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class CoveredPeriodsIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "coverage@example.com";
    private static final String ADMIN = "coverage-admin@example.com";
    private static final String HOLDER = "Holder One";
    private static final String ACME_ISIN = "INE000A01011";
    private static final String[] HEADER = {"Symbol", "ISIN", "Trade Date", "Exchange", "Segment", "Series", "Trade Type", "Auction",
        "Quantity", "Price", "Trade ID", "Order ID", "Order Execution Time"};

    @BeforeEach
    void registerTheInstrument() {
        given().header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(ContentType.JSON)
                .body(Map.of("aliases", List.of(Map.of("kind", "ISIN", "value", ACME_ISIN, "stockCode", "ACME"))))
                .post("/api/v1/admin/portfolio/instrument-aliases").then().statusCode(200);
    }

    @Test
    void coveredPeriods_whenStatedFilesTouchAndThenLeaveAGap_returnsIslandsAndGap() {
        // Given
        setStart();
        importCoveredFile(coverageTrade("2024-10-01", "T2"), "2024-10-01", "2025-03-31").statusCode(200);
        importCoveredFile(coverageTrade("2024-04-01", "T1"), "2024-04-01", "2024-09-30").statusCode(200);

        // When and then
        JsonPath touching = readCoverage();
        assertThat(touching.getList("islands")).containsExactly(coverageRange("2024-04-01", "2025-03-31"));
        assertThat(touching.getList("gaps")).isEmpty();

        importCoveredFile(tradebook(), "2025-06-01", "2025-09-30").statusCode(200);
        JsonPath separated = readCoverage();
        assertThat(separated.getList("islands")).containsExactly(
                coverageRange("2024-04-01", "2025-03-31"), coverageRange("2025-06-01", "2025-09-30"));
        assertThat(separated.getList("gaps")).containsExactly(coverageRange("2025-04-01", "2025-05-31"));
        assertThat(coverageSources()).containsExactly("STATED", "STATED", "STATED");
    }

    @Test
    void coveredPeriods_whenDatesAreOmitted_usesTheEarliestAndLatestRows() {
        // Given
        setStart();
        byte[] file = tradebook(equity("2024-05-29", "buy", 1, 100, "T2", "T2"),
                equity("2024-05-03", "buy", 1, 100, "T1", "T1"));

        // When
        importFile(file, "ZERODHA").statusCode(200);

        // Then
        assertThat(readCoverage().getList("islands")).containsExactly(coverageRange("2024-05-03", "2024-05-29"));
        assertThat(coverageSources()).containsExactly("ROWS");
    }

    @Test
    void importTrades_whenARowFallsOutsideTheStatedPeriod_refusesTheWholeFile() {
        // Given
        setStart();
        byte[] file = tradebook(equity("2024-05-03", "buy", 1, 100, "T1", "T1"),
                equity("2024-06-01", "buy", 1, 100, "T2", "T2"));

        // When and then
        importCoveredFile(file, "2024-05-01", "2024-05-31").statusCode(400)
                .body("detail", containsString("Row 17, Trade Date: 2024-06-01"));
        assertThat(new JdbcTemplate(postgresDataSource).queryForObject(
                "SELECT count(*) FROM portfolio.transactions WHERE email = ?", Integer.class, USER)).isZero();
        assertThat(readCoverage().getList("islands")).isEmpty();
    }

    @Test
    void deletePortfolio_whenAnImportRecordedCoverage_removesItsPeriods() {
        // Given
        setStart();
        importCoveredFile(coverageTrade("2024-05-03", "T1"), "2024-05-01", "2024-05-31").statusCode(200);

        // When
        HttpRequest request = HttpRequest.newBuilder(URI.create(RestAssured.baseURI + ":" + RestAssured.port
                        + "/api/v1/me/portfolio"))
                .header("Authorization", "Bearer " + generateToken(USER)).DELETE().build();
        send(request, 200);

        // Then
        assertThat(coverageSources()).isEmpty();
    }

    private void setStart() {
        String body = "{\"brokerName\":\"ZERODHA\",\"accountHolderId\":\"" + holderId(USER, HOLDER)
                + "\",\"startsOn\":\"" + LocalDate.of(2024, 4, 1) + "\"}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(RestAssured.baseURI + ":" + RestAssured.port
                        + "/api/v1/me/portfolio/broker-import-starts"))
                .header("Authorization", "Bearer " + generateToken(USER)).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build();
        send(request, 200);
    }

    private static String send(HttpRequest request, int expectedStatus) {
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as(response.body()).isEqualTo(expectedStatus);
            return response.body();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private ValidatableResponse importCoveredFile(byte[] file, String from, String to) {
        return given().header("Authorization", "Bearer " + generateToken(USER)).multiPart("file", "tradebook.xlsx", file)
                .multiPart("brokerName", "ZERODHA").multiPart("accountHolderId", holderId(USER, HOLDER))
                .multiPart("coversFrom", from).multiPart("coversTo", to)
                .post("/api/v1/me/portfolio/transactions/broker-imports").then();
    }

    private JsonPath readCoverage() {
        HttpRequest request = HttpRequest.newBuilder(URI.create(RestAssured.baseURI + ":" + RestAssured.port
                        + "/api/v1/me/portfolio/covered-periods?brokerName=ZERODHA&accountHolderId=" + holderId(USER, HOLDER)))
                .header("Authorization", "Bearer " + generateToken(USER)).GET().build();
        return JsonPath.from(send(request, 200));
    }

    private List<String> coverageSources() {
        return new JdbcTemplate(postgresDataSource).queryForList(
                "SELECT period_source FROM portfolio.covered_periods WHERE email = ? ORDER BY covers_from", String.class, USER);
    }

    private static Map<String, String> coverageRange(String from, String to) {
        return Map.of("coversFrom", from, "coversTo", to);
    }

    private static byte[] coverageTrade(String date, String id) {
        return tradebook(equity(date, "buy", 1, 100, id, id));
    }

    private ValidatableResponse importFile(byte[] file, String broker) {
        return given().header("Authorization", "Bearer " + generateToken(USER)).multiPart("file", "tradebook.xlsx", file)
                .multiPart("brokerName", broker).multiPart("accountHolderId", holderId(USER, HOLDER))
                .post("/api/v1/me/portfolio/transactions/broker-imports").then();
    }

    private static String[] equity(String date, String side, double quantity, double price, String tradeId, String orderId) {
        return new String[] {"ACME", ACME_ISIN, date, "NSE", "EQ", "EQ", side, "false", String.valueOf(quantity),
            String.valueOf(price), tradeId, orderId, date + "T10:15:30"};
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
}
