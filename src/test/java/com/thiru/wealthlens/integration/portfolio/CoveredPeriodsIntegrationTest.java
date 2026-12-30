package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.testsupport.UploadForm;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.RestTestClient.BodyContentSpec;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

class CoveredPeriodsIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "coverage@example.com";
    private static final String ADMIN = "coverage-admin@example.com";
    private static final String HOLDER = "Holder One";
    private static final String ACME_ISIN = "INE000A01011";
    private static final String BETA_ISIN = "INE000A01029";
    private static final String[] HEADER = {"Symbol", "ISIN", "Trade Date", "Exchange", "Segment", "Series", "Trade Type", "Auction",
        "Quantity", "Price", "Trade ID", "Order ID", "Order Execution Time"};

    @BeforeEach
    void registerTheInstrument() {
        putOnFile(List.of(Map.of("kind", "ISIN", "value", ACME_ISIN, "stockCode", "ACME"),
                        Map.of("kind", "ISIN", "value", BETA_ISIN, "stockCode", "BETA")));
    }

    @Test
    void coveredPeriods_whenStatedFilesTouchAndThenLeaveAGap_returnsIslandsAndGap() {
        // Given
        setStart();
        importCoveredFile(coverageTrade("2024-10-01", "T2"), "2024-10-01", "2025-03-31").expectStatus().isEqualTo(200);
        importCoveredFile(coverageTrade("2024-04-01", "T1"), "2024-04-01", "2024-09-30").expectStatus().isEqualTo(200);

        // When and then
        DocumentContext touching = readCoverage();
        assertThat(touching.<List<Object>>read("$.islands")).containsExactly(coverageRange("2024-04-01", "2025-03-31"));
        assertThat(touching.<List<Object>>read("$.gaps")).isEmpty();

        importCoveredFile(tradebook(), "2025-06-01", "2025-09-30").expectStatus().isEqualTo(200);
        DocumentContext separated = readCoverage();
        assertThat(separated.<List<Object>>read("$.islands")).containsExactly(
                coverageRange("2024-04-01", "2025-03-31"), coverageRange("2025-06-01", "2025-09-30"));
        assertThat(separated.<List<Object>>read("$.gaps")).containsExactly(coverageRange("2025-04-01", "2025-05-31"));
        assertThat(coverageSources()).containsExactly("STATED", "STATED", "STATED");
    }

    @Test
    void importTradebook_whenRowsAreRecordedAndHeld_answersInCounts() {
        // Given — a sale with no shares before it waits; the other stock's buy is recorded
        setStart();
        registerIsins("INFY");
        byte[] file = tradebook(equity("2025-05-02", "sell", 4, 150, "T1", "O1"), stockRow("INFY", "2025-05-03", "buy", 5, 110, "T3"));

        // When / Then
        importCounted(file).jsonPath("$.recorded").isEqualTo(1).jsonPath("$.alreadyRecorded").isEqualTo(0)
                .jsonPath("$.held").isEqualTo(1).jsonPath("$.ipoCredits.recorded").isEqualTo(0)
                .jsonPath("$.refusals.length()").isEqualTo(0)
                .jsonPath("$.summary").value(String.class, summary -> assertThat(summary).contains("1 recorded, 0 already recorded"));
        importCounted(file).jsonPath("$.recorded").isEqualTo(0).jsonPath("$.alreadyRecorded").isEqualTo(2).jsonPath("$.held").isEqualTo(0);
    }

    private BodyContentSpec importCounted(byte[] file) {
        return client.post().uri("/api/v1/me/portfolio/tradebook-imports")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.MULTIPART_FORM_DATA)
                .body(UploadForm.of("tradebook.xlsx", file).with("brokerName", "ZERODHA").with("accountHolderId", holderId(USER, HOLDER)).parts())
                .exchange().expectStatus().isEqualTo(200).expectBody();
    }

    @Test
    void checkTradebook_whenSomeTradesAreHere_marksThemAndRecordsNothing() {
        // Given — T1 is recorded; the second file repeats it beside a new trade and one of a stock not on file
        setStart();
        String[] known = equity("2025-05-02", "buy", 4, 150, "T1", "O1");
        importCoveredFile(tradebook(known), "2025-05-01", "2025-05-31").expectStatus().isEqualTo(200);
        String[] unknown = stockRow("GAMMA", "2025-05-03", "buy", 5, 110, "T3");
        unknown[1] = "INE000A01037";
        byte[] file = tradebook(known, equity("2025-05-06", "sell", 9, 151.5, "T2", "O2"), unknown);

        // When / Then — a sale of more than is held is new: whether it can be recorded is the import's to say
        checked(file, HOLDER).jsonPath("$.newTrades").isEqualTo(2).jsonPath("$.alreadyRecorded").isEqualTo(1)
                .jsonPath("$.ipoAllotments").isEqualTo(0)
                .jsonPath("$.accountHolderId").isEqualTo(holderId(USER, HOLDER))
                .jsonPath("$.trades[0].alreadyRecorded").isEqualTo(true).jsonPath("$.trades[0].stockCode").isEqualTo("ACME")
                .jsonPath("$.trades[1].alreadyRecorded").isEqualTo(false).jsonPath("$.trades[1].transactionType").isEqualTo("SELL")
                .jsonPath("$.trades[1].tradeDate").isEqualTo("2025-05-06").jsonPath("$.trades[1].quantity").isEqualTo(9.0)
                .jsonPath("$.trades[1].price").isEqualTo(151.5)
                .jsonPath("$.trades[2].stockCode").isEmpty();
        assertThat(rowsOf("transactions")).isEqualTo(1);
        assertThat(rowsOf("pending_trades")).isZero();

        // When — imported, two of them wait, and a second check finds nothing new
        importCoveredFile(file, "2025-05-01", "2025-05-31").expectStatus().isEqualTo(200);
        assertThat(rowsOf("pending_trades")).isEqualTo(2);
        checked(file, HOLDER).jsonPath("$.newTrades").isEqualTo(0).jsonPath("$.alreadyRecorded").isEqualTo(3);
    }

    /** The holder has no import start yet, which the import itself asks for. */
    @Test
    void checkTradebook_whenTheHolderNeverImported_findsEveryTradeNew() {
        checked(tradebook(equity("2025-05-02", "buy", 4, 150, "T1", "O1")), "Holder Two")
                .jsonPath("$.newTrades").isEqualTo(1).jsonPath("$.alreadyRecorded").isEqualTo(0);
    }

    private BodyContentSpec checked(byte[] file, String holderName) {
        return client.post().uri("/api/v1/me/portfolio/tradebook-checks")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.MULTIPART_FORM_DATA)
                .body(UploadForm.of("tradebook.xlsx", file).with("brokerName", "ZERODHA").with("accountHolderId", holderId(USER, holderName)).parts())
                .exchange().expectStatus().isEqualTo(200).expectBody();
    }

    private int rowsOf(String table) {
        return new JdbcTemplate(postgresDataSource).queryForObject("SELECT count(*) FROM portfolio." + table + " WHERE email = ?", Integer.class, USER);
    }

    @Test
    void coverageByAccount_whenTwoHoldersHaveFiles_answersBothAtOnceEachWithItsOwnHeldSales() {
        // Given — a sale of the first holder's waits behind a gap; the second holder's one file has none
        buyBeforeGap();
        importCoveredFile(tradebook(equity("2025-06-10", "sell", 40, 150, "S1", "S1")), "2025-06-01", "2025-09-30")
                .expectStatus().isEqualTo(200);
        setStartFor("Holder Two", "2024-04-01");
        importCoveredFileFor("Holder Two", tradebook(), "2024-04-01", "2024-06-30").expectStatus().isEqualTo(200);
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.instruments SET name = 'Acme Ltd' WHERE stock_code = 'ACME'");

        // When
        DocumentContext all = JsonPath.parse(send(HttpRequest.newBuilder(URI.create(serverUrl
                        + "/api/v1/me/portfolio/covered-periods/by-account"))
                .header("Authorization", "Bearer " + generateToken(USER)).GET().build(), 200));

        // Then — the first holder's is what the one-account route answers
        assertThat(all.<Integer>read("$.length()")).isEqualTo(2);
        String first = "$[?(@.accountHolderId=='" + holderId(USER, HOLDER) + "')].coverage";
        String second = "$[?(@.accountHolderId=='" + holderId(USER, "Holder Two") + "')].coverage";
        assertThat(all.<List<Object>>read(first)).containsExactly(readCoverage().<Object>read("$"));
        assertThat(all.<List<Object>>read("$[?(@.accountHolderId=='" + holderId(USER, "Holder Two") + "')].accountHolderName")).containsExactly("Holder Two");
        assertThat(all.<List<Object>>read(first + ".blockingGaps[*].heldSales[*].stockName")).containsExactly("Acme Ltd");
        assertThat(all.<List<Object>>read(first + ".blockingGaps[*].heldSales[*].stockCode")).containsExactly("ACME");
        assertThat(all.<List<Object>>read(second + ".islands[*]")).containsExactly(coverageRange("2024-04-01", "2024-06-30"));
        assertThat(all.<List<Object>>read(second + ".blockingGaps[*]")).isEmpty();
    }

    @Test
    void coveredPeriods_whenDatesAreOmitted_usesTheEarliestAndLatestRows() {
        // Given
        setStart();
        byte[] file = tradebook(equity("2024-05-29", "buy", 1, 100, "T2", "T2"),
                equity("2024-05-03", "buy", 1, 100, "T1", "T1"));

        // When
        importFile(file, "ZERODHA").expectStatus().isEqualTo(200);

        // Then
        assertThat(readCoverage().<List<Object>>read("$.islands")).containsExactly(coverageRange("2024-05-03", "2024-05-29"));
        assertThat(coverageSources()).containsExactly("ROWS");
    }

    @Test
    void importTrades_whenARowFallsOutsideTheStatedPeriod_refusesTheWholeFile() {
        // Given
        setStart();
        byte[] file = tradebook(equity("2024-05-03", "buy", 1, 100, "T1", "T1"),
                equity("2024-06-01", "buy", 1, 100, "T2", "T2"));

        // When and then
        importCoveredFile(file, "2024-05-01", "2024-05-31").expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("Row 17, Trade Date: 2024-06-01"));
        assertThat(new JdbcTemplate(postgresDataSource).queryForObject(
                "SELECT count(*) FROM portfolio.transactions WHERE email = ?", Integer.class, USER)).isZero();
        assertThat(readCoverage().<List<Object>>read("$.islands")).isEmpty();
    }

    @Test
    void deletePortfolio_whenAnImportRecordedCoverage_removesItsPeriods() {
        // Given
        setStart();
        importCoveredFile(coverageTrade("2024-05-03", "T1"), "2024-05-01", "2024-05-31").expectStatus().isEqualTo(200);

        // When
        HttpRequest request = HttpRequest.newBuilder(URI.create(serverUrl
                        + "/api/v1/me/portfolio"))
                .header("Authorization", "Bearer " + generateToken(USER)).DELETE().build();
        send(request, 200);

        // Then
        assertThat(coverageSources()).isEmpty();
    }

    @Test
    void importTrades_whenTheFileOpensAGap_holdsTheSaleUntilCoverageCommits() {
        // Given
        buyBeforeGap();

        // When
        importCoveredFile(tradebook(equity("2025-06-10", "sell", 40, 150, "S1", "S1")),
                "2025-06-01", "2025-09-30")
                .expectStatus().isEqualTo(200).expectBody(String.class).value(answer -> assertThat(answer).contains("1 held"));

        // Then
        String pending = send(HttpRequest.newBuilder(URI.create(serverUrl
                        + "/api/v1/me/portfolio/pending-trades"))
                .header("Authorization", "Bearer " + generateToken(USER)).GET().build(), 200);
        assertThat(pending).contains("EXCEEDS_HOLDING")
                .contains("0 held on 2025-06-10, 40 sold; lots before the uncovered gap 2024-10-01 – 2025-05-31 are not counted");
        DocumentContext sale = JsonPath.parse(pending);
        assertThat(sale.read("$.content[0].heldQuantity", Double.class)).isEqualTo(0.0);
        assertThat(sale.read("$.content[0].missingFrom", String.class)).isEqualTo("2024-10-01");
        assertThat(sale.read("$.content[0].missingTo", String.class)).isEqualTo("2025-05-31");
        assertHolding(100);

        importCoveredFile(tradebook(), "2024-10-01", "2025-05-31").expectStatus().isEqualTo(200);
        assertHolding(60);
    }

    @Test
    void importTrades_whenTheFileClosesAGapAndCarriesASale_recordsAgainstItsPeriod() {
        // Given
        buyBeforeGap();
        importCoveredFile(tradebook(), "2025-06-01", "2025-09-30").expectStatus().isEqualTo(200);

        // When
        importCoveredFile(tradebook(equity("2025-05-20", "sell", 10, 150, "S1", "S1")),
                "2024-10-01", "2025-05-31")
                .expectStatus().isEqualTo(200).expectBody(String.class).value(answer -> assertThat(answer).contains("1 recorded"));

        // Then
        assertHolding(90);
    }

    @Test
    void importTrades_whenTheFileOpensAGapAndHasNewLots_sellsFromTheNewLot() {
        // Given
        buyBeforeGap();

        // When
        importCoveredFile(tradebook(equity("2025-06-05", "buy", 40, 120, "B2", "B2"),
                        equity("2025-06-10", "sell", 40, 150, "S1", "S1")),
                "2025-06-01", "2025-09-30")
                .expectStatus().isEqualTo(200).expectBody(String.class).value(answer -> assertThat(answer).contains("2 recorded"));

        // Then
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        assertThat(jdbc.queryForObject("SELECT quantity FROM portfolio.assets WHERE email = ? AND transaction_date = DATE '2024-05-10'",
                Double.class, USER)).isEqualTo(100.0);
        assertThat(jdbc.queryForObject("SELECT buy_date FROM portfolio.trade_outcomes WHERE email = ?", LocalDate.class, USER))
                .isEqualTo(LocalDate.parse("2025-06-05"));
    }

    @Test
    void addTransactionV2_whenALotPrecedesTheGap_refusesNamingTheGap() {
        // Given
        buyBeforeGap();
        importCoveredFile(tradebook(), "2025-06-01", "2025-09-30").expectStatus().isEqualTo(200);

        // When and then
        client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("stockCode", "ACME", "brokerName", "ZERODHA", "accountHolderId", holderId(USER, HOLDER), "assetType", "EQUITY", "exchangeName", "NSE", "transactionType", "SELL", "transactionDate", "2025-06-10", "quantity", 40, "price", 150, "segment", "DELIVERY"))
                .exchange().expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("0 held on 2025-06-10, 40 sold; lots before the uncovered gap 2024-10-01 – 2025-05-31 are not counted"));
        assertHolding(100);
    }

    @Test
    void importTrades_whenAnotherFamilyIsRefused_keepsTheCommittedFamilyAndItsPeriod() {
        // Given
        buyBeforeGap();

        // When
        importCoveredFile(tradebook(equity("2025-06-05", "buy", 40, 120, "B2", "B2"), refusedBeta()),
                "2025-06-01", "2099-06-30")
                .expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("1 recorded").contains("A trade cannot be dated in the future"));

        // Then
        assertThat(coverageSources()).containsExactly("STATED", "STATED");
        assertHolding(140);
    }

    @Test
    void importTrades_whenEveryFamilyIsRefused_rollsBackThePeriod() {
        // Given
        buyBeforeGap();
        List<?> before = readCoverage().read("$.islands");

        // When
        importCoveredFile(tradebook(refusedBeta()), "2025-06-01", "2099-06-30").expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("A trade cannot be dated in the future"));

        // Then
        assertThat(readCoverage().<List<Object>>read("$.islands")).isEqualTo(before);
        assertThat(coverageSources()).containsExactly("STATED");
    }

    private static String[] refusedBeta() {
        String[] row = equity("2099-06-01", "buy", 1, 100, "BETA1", "BETA1");
        row[0] = "BETA";
        row[1] = BETA_ISIN;
        return row;
    }

    private void buyBeforeGap() {
        setStart();
        importCoveredFile(tradebook(equity("2024-05-10", "buy", 100, 100, "B1", "B1")),
                "2024-04-01", "2024-09-30")
                .expectStatus().isEqualTo(200);
    }

    private void assertHolding(int quantity) {
        assertThat(new JdbcTemplate(postgresDataSource).queryForObject(
                "SELECT sum(quantity) FROM portfolio.assets WHERE email = ? AND stock_code = 'ACME'",
                Double.class, USER)).isEqualTo((double) quantity);
    }

    private void setStart() {
        String body = "{\"brokerName\":\"ZERODHA\",\"accountHolderId\":\"" + holderId(USER, HOLDER)
                + "\",\"startsOn\":\"" + LocalDate.of(2024, 4, 1) + "\"}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(serverUrl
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

    @Test
    void coveredPeriods_whenBlockingGapHoldsSales_listsThemInDateOrderAndExcludesOtherHolderAndRowsGap() {
        // Given: Zerodha stated 2017-04-01..2018-03-31 (empty), 2019-04-01..2020-03-31 (buy 10 INFY, 5 TCS),
        // and 2021-04-01..2022-03-31 (sell 10 INFY on 2021-06-10, 5 TCS on 2021-07-12) -> two blocking gaps:
        // 2018-04-01..2019-03-31 (no sales) and 2020-04-01..2021-03-31 (INFY then TCS). Plus a ROWS-only period in 2022-06.
        registerIsins("INFY", "TCS");
        setStartFor(HOLDER, "2017-01-01");
        importCoveredFile(tradebook(), "2017-04-01", "2018-03-31").expectStatus().isEqualTo(200);
        importCoveredFile(tradebook(
                stockRow("INFY", "2019-05-02", "buy", 10, 1000, "B1"),
                stockRow("TCS", "2019-06-03", "buy", 5, 2000, "B2")),
                "2019-04-01", "2020-03-31")
                .expectStatus().isEqualTo(200);
        importCoveredFile(tradebook(
                stockRow("INFY", "2021-06-10", "sell", 10, 1200, "S1"),
                stockRow("TCS", "2021-07-12", "sell", 5, 2200, "S2")),
                "2021-04-01", "2022-03-31")
                .expectStatus().isEqualTo(200);
        importFile(tradebook(stockRow("INFY", "2022-06-15", "buy", 1, 1300, "R1")), "ZERODHA").expectStatus().isEqualTo(200);

        // Another holder with their own held sale across the same gap
        String otherHolder = "Holder Two";
        setStartFor(otherHolder, "2019-01-01");
        importCoveredFileFor(otherHolder, tradebook(stockRow("INFY", "2019-05-02", "buy", 4, 1000, "OB1")),
                "2019-04-01", "2020-03-31")
                .expectStatus().isEqualTo(200);
        importCoveredFileFor(otherHolder, tradebook(stockRow("INFY", "2021-06-10", "sell", 4, 1200, "OS1")),
                "2021-04-01", "2022-03-31")
                .expectStatus().isEqualTo(200);

        // When
        DocumentContext response = readCoverage();

        // Then: 3 gaps (including the ROWS-only gap 2022-04-01..2022-06-14), but only 2 blockingGaps
        assertThat(response.<List<Object>>read("$.gaps")).containsExactly(
                coverageRange("2018-04-01", "2019-03-31"),
                coverageRange("2020-04-01", "2021-03-31"),
                coverageRange("2022-04-01", "2022-06-14"));
        assertThat(response.<List<Object>>read("$.blockingGaps[*].coversFrom")).containsExactly("2018-04-01", "2020-04-01");
        assertThat(response.<List<Object>>read("$.blockingGaps[*].coversTo")).containsExactly("2019-03-31", "2021-03-31");
        assertThat(response.<List<Object>>read("$.blockingGaps[0].heldSales")).isEmpty();
        assertThat(response.<List<Object>>read("$.blockingGaps[1].heldSales[*].stockCode")).containsExactly("INFY", "TCS");
        assertThat(response.<List<Object>>read("$.blockingGaps[1].heldSales[*].saleDate")).containsExactly("2021-06-10", "2021-07-12");
        assertThat(response.<List<Object>>read("$.blockingGaps[1].heldSales[*].quantity")).containsExactly(10.0, 5.0);

        // When: closing the 2020-04-01..2021-03-31 gap releases both sales
        importCoveredFile(tradebook(), "2020-04-01", "2021-03-31").expectStatus().isEqualTo(200);

        // Then: that blocking gap is gone (only the earlier empty gap remains)
        DocumentContext afterClose = readCoverage();
        assertThat(afterClose.<List<Object>>read("$.blockingGaps[*].coversFrom")).containsExactly("2018-04-01");
        assertThat(afterClose.<List<Object>>read("$.blockingGaps[0].heldSales")).isEmpty();
    }

    private void setStartFor(String holderName, String startsOn) {
        String body = "{\"brokerName\":\"ZERODHA\",\"accountHolderId\":\"" + holderId(USER, holderName)
                + "\",\"startsOn\":\"" + startsOn + "\"}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(serverUrl
                        + "/api/v1/me/portfolio/broker-import-starts"))
                .header("Authorization", "Bearer " + generateToken(USER)).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build();
        send(request, 200);
    }

    private ResponseSpec importCoveredFileFor(String holderName, byte[] file, String from, String to) {
        return client.post().uri("/api/v1/me/portfolio/transactions/broker-imports")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.MULTIPART_FORM_DATA)
                .body(UploadForm.of("tradebook.xlsx", file).with("brokerName", "ZERODHA").with("accountHolderId", holderId(USER, holderName)).with("coversFrom", from).with("coversTo", to).parts())
                .exchange();
    }

    private static String[] stockRow(String stock, String date, String side, double quantity, double price, String tradeId) {
        return new String[] {stock, isinFor(stock), date, "NSE", "EQ", "EQ", side, "false", String.valueOf(quantity),
            String.valueOf(price), tradeId, tradeId, date + "T10:15:30"};
    }

    private ResponseSpec importCoveredFile(byte[] file, String from, String to) {
        return client.post().uri("/api/v1/me/portfolio/transactions/broker-imports")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.MULTIPART_FORM_DATA)
                .body(UploadForm.of("tradebook.xlsx", file).with("brokerName", "ZERODHA").with("accountHolderId", holderId(USER, HOLDER)).with("coversFrom", from).with("coversTo", to).parts())
                .exchange();
    }

    private DocumentContext readCoverage() {
        HttpRequest request = HttpRequest.newBuilder(URI.create(serverUrl
                        + "/api/v1/me/portfolio/covered-periods?brokerName=ZERODHA&accountHolderId=" + holderId(USER, HOLDER)))
                .header("Authorization", "Bearer " + generateToken(USER)).GET().build();
        return JsonPath.parse(send(request, 200));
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

    private ResponseSpec importFile(byte[] file, String broker) {
        return client.post().uri("/api/v1/me/portfolio/transactions/broker-imports")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.MULTIPART_FORM_DATA)
                .body(UploadForm.of("tradebook.xlsx", file).with("brokerName", broker).with("accountHolderId", holderId(USER, HOLDER)).parts())
                .exchange();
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
