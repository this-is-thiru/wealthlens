package com.thiru.wealthlens.integration;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import jakarta.persistence.EntityManagerFactory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.extern.log4j.Log4j2;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

@Log4j2
@TestPropertySource(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class BrokerImportRoundTripIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "import-budget@example.com";
    private static final String ADMIN = "import-budget-admin@example.com";
    private static final String HOLDER = "Holder One";
    private static final String[] HEADER = {"Symbol", "ISIN", "Trade Date", "Exchange", "Segment", "Series", "Trade Type", "Auction",
        "Quantity", "Price", "Trade ID", "Order ID", "Order Execution Time"};

    private static final int MEASURED_ROWS = 150;
    private static final long STATEMENTS_PER_ROW = 15;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private String holder;
    private String token;

    @BeforeEach
    void prepareImport() throws IOException, InterruptedException {
        List<Map<String, String>> aliases = new ArrayList<>();
        for (int stock = 0; stock < 5; stock++) {
            aliases.add(Map.of("kind", "ISIN", "value", isin(stock), "stockCode", "PRB" + stock));
        }
        given().header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(ContentType.JSON)
                .body(Map.of("aliases", aliases)).post("/api/v1/admin/portfolio/instrument-aliases").then().statusCode(200);

        holder = holderId(USER, HOLDER);
        token = generateToken(USER);
        String body = "{\"brokerName\":\"ZERODHA\",\"accountHolderId\":\"" + holder + "\",\"startsOn\":\"2025-04-01\"}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(RestAssured.baseURI + ":" + RestAssured.port
                        + "/api/v1/me/portfolio/broker-import-starts"))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as(response::body).isEqualTo(200);
        }
    }

    @Test
    void importTrades_whenAFileOfManyRowsFollowsEarlierHistory_staysWithinTheStatementBudget() {
        // Given
        importEarlierHistory();
        assertWithinBudget(190, MEASURED_ROWS);
    }

    @Test
    void importTrades_whenAFileHasOneThousandRows_staysWithinTheStatementBudget() {
        // Given
        importEarlierHistory();

        // When / Then
        assertWithinBudget(190, 1_000);
    }

    private void assertWithinBudget(int firstRow, int rowCount) {
        RequestSpecification request = upload(workbook(rows(firstRow, rowCount)));
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();

        long start = System.nanoTime();
        String answer = send(request);
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        assertThat(answer).contains(rowCount + " recorded, 0 already recorded");
        long statements = statistics.getPrepareStatementCount();
        long transactions = statistics.getTransactionCount();
        log.info("Broker import budget for {} rows: {} prepared statements, {} transactions, {} ms",
                rowCount, statements, transactions, elapsed.toMillis());
        assertThat(statements).as("prepared statements").isLessThanOrEqualTo(STATEMENTS_PER_ROW * rowCount);
        assertThat(transactions).as("transactions").isLessThanOrEqualTo(3L * rowCount);
    }

    @Test
    void importTrades_whenTheSameFileIsSentAgain_recordsNothingTwice() {
        // Given
        importEarlierHistory();
        byte[] file = workbook(rows(190, MEASURED_ROWS));
        assertThat(send(upload(file))).contains("150 recorded, 0 already recorded");

        // When
        String answer = send(upload(file));

        // Then
        assertThat(answer).contains("0 recorded, 150 already recorded");
    }

    private void importEarlierHistory() {
        assertThat(send(upload(workbook(rows(0, 40))))).contains("40 recorded, 0 already recorded");
        assertThat(send(upload(workbook(rows(40, 150))))).contains("150 recorded, 0 already recorded");
    }

    private RequestSpecification upload(byte[] file) {
        return given().header("Authorization", "Bearer " + token).multiPart("file", "tradebook.xlsx", file)
                .multiPart("brokerName", "ZERODHA").multiPart("accountHolderId", holder);
    }

    private static String send(RequestSpecification request) {
        return request.post("/api/v1/me/portfolio/transactions/broker-imports").then().statusCode(200).extract().asString();
    }

    private static String isin(int stock) {
        return "INE00" + stock + "P01011";
    }

    /** Buys and sells over five stocks, one trading day apart, each sale half its stock's last buy. */
    static List<String[]> rows(int from, int count) {
        List<String[]> rows = new ArrayList<>();
        LocalDate day = LocalDate.of(2025, 4, 2);
        for (int i = from; i < from + count; i++) {
            int stock = i % 5;
            boolean sell = (i / 5) % 2 == 1;
            String date = day.plusDays(i / 5).toString();
            rows.add(new String[] {"PRB" + stock, isin(stock), date, "NSE", "EQ", "EQ", sell ? "sell" : "buy", "false",
                sell ? "5" : "10", String.valueOf(100 + i % 7), "T" + i, "O" + i, date + "T10:15:30"});
        }
        return rows;
    }

    static byte[] workbook(List<String[]> rows) {
        try (Workbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet("Equity");
            Row client = sheet.createRow(6);
            client.createCell(1).setCellValue("Client ID");
            client.createCell(2).setCellValue("XX0000");
            Row head = sheet.createRow(14);
            for (int c = 0; c < HEADER.length; c++) {
                head.createCell(c + 1).setCellValue(HEADER[c]);
            }
            for (int r = 0; r < rows.size(); r++) {
                Row row = sheet.createRow(15 + r);
                String[] cells = rows.get(r);
                for (int c = 0; c < cells.length; c++) {
                    if (c == 7) {
                        row.createCell(c + 1).setCellValue(false);
                    } else if (c == 8 || c == 9) {
                        row.createCell(c + 1).setCellValue(Double.parseDouble(cells[c]));
                    } else {
                        row.createCell(c + 1).setCellValue(cells[c]);
                    }
                }
            }
            book.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
