package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import com.thiru.wealthlens.testsupport.UploadForm;
import jakarta.persistence.EntityManagerFactory;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;

/** That a page's queries do not grow with the trades or stocks behind it: at prod's distance each one costs its reader 54 ms (W-680). */
@TestPropertySource(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class ReadQueryCountIntegrationTest extends AbstractChargeAuditIntegrationTest {

    private static final List<String> READS = List.of("/api/v1/me/portfolio/stocks", "/api/v1/me/portfolio/transactions",
            "/api/v1/me/portfolio/holding-entries", "/api/v1/me/portfolio/analytics/portfolio-summary",
            "/api/v1/me/portfolio/analytics/trade-activity", "/api/v1/me/charges/user-charges", "/api/v1/me/charges/user-charges/totals",
            "/api/v1/me/charges/user-charges/reconciliation",
            "/api/v1/admin/portfolio/users/" + EMAIL + "/holding-rebuild/differences");
    private static final int FEW = 2;
    private static final int ADDED = 15;
    private static final List<String> STOCKS = IntStream.range(0, FEW + 8).mapToObj(number -> "STOCK" + number).toList();
    private static final long DRIFT_QUERIES = 12;
    /** The access log's row is written after the answer, so a count can hold the row of the call before. */
    private static final long LATE_LOG_ROWS = 2;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private String heldAssets;

    @BeforeEach
    void registerTheStocksAndAProfile() {
        registerIsins("INFY");
        registerIsins(STOCKS.toArray(String[]::new));
        Map<String, Object> profile = Map.of("name", "Self", "pan", "ABCDE1234F", "kind", "INDIVIDUAL", "dateOfBirth", "1985-06-01",
                "residentialStatus", "RESIDENT", "accountHolderId", ownHolderId(EMAIL));
        ResponseEntity<String> created = call(HttpMethod.POST, "/api/v1/me/tax/profiles", generateToken(EMAIL), profile);
        assertThat(created.getStatusCode().value()).as(created.getBody()).isEqualTo(200);
        heldAssets = "/api/v1/me/tax/profiles/" + json(created).get("id").asString() + "/held-assets?asOf=2025-12-01";
    }

    @Test
    void reads_whenAUserHasManyMoreTrades_askTheDatabaseNoMoreOften() {
        // Given
        buyOnDays(0, FEW);
        Map<String, Long> few = statementsPerRead();
        buyOnDays(FEW, FEW + ADDED);

        // When
        Map<String, Long> many = statementsPerRead();

        // Then
        assertNoMoreQueries(few, many);
    }

    /** Each stock is a family of its own to the rebuild check, and a lot of its own to the held lots' terms (W-685, W-687). */
    @Test
    void reads_whenAUserHoldsManyMoreStocks_askTheDatabaseNoMoreOften() {
        // Given
        STOCKS.subList(0, FEW).forEach(stock -> buy(stock, 0));
        Map<String, Long> few = statementsPerRead();
        STOCKS.subList(FEW, STOCKS.size()).forEach(stock -> buy(stock, 0));

        // When
        Map<String, Long> many = statementsPerRead();

        // Then
        assertNoMoreQueries(few, many);
    }

    /** Every shipped card and profile is on file here, so a query for each would be many times this (W-688). */
    @Test
    void driftReports_whenEveryShippedFileIsOnFile_readThemAtOnce() {
        // When
        Map<String, Long> statements = statementsOf(List.of("/api/v1/admin/charges/charge-schedules/drift",
                "/api/v1/admin/charges/instrument-profiles/drift"));

        // Then
        assertThat(statements).allSatisfy((read, queries) -> assertThat(queries).as(read).isLessThan(DRIFT_QUERIES));
    }

    /** Six trades of two stocks on six days: the rate cards, the stocks' events and each group's year are read once, not once a trade. */
    @Test
    void brokerImport_whenEveryTradeHasADayOfItsOwn_readsCardsEventsAndTheYearOnce() {
        // Given
        List<String> stocks = List.of("STOCK0", "STOCK1");
        Map<String, Object> start = Map.of("brokerName", "ZERODHA", "accountHolderId", ownHolderId(EMAIL), "startsOn", "2025-04-01");
        assertThat(call(HttpMethod.PUT, "/api/v1/me/portfolio/broker-import-starts", generateToken(EMAIL), start).getStatusCode().value())
                .isEqualTo(200);
        String[][] rows = IntStream.range(0, 6).mapToObj(row -> importedBuy(stocks.get(row % 2), LocalDate.of(2025, 6, 2).plusDays(row),
                "T" + row)).toArray(String[][]::new);
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();

        // When
        client.post().uri("/api/v1/me/portfolio/transactions/broker-imports").header("Authorization", "Bearer " + generateToken(EMAIL))
                .contentType(MediaType.MULTIPART_FORM_DATA).body(UploadForm.of("tradebook.xlsx", BrokerImportIntegrationTest.tradebook(rows))
                        .with("brokerName", "ZERODHA").with("accountHolderId", ownHolderId(EMAIL)).parts())
                .exchange().expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("6 recorded"));

        // Then — the broker's cards and the statutory ones; the file's events at once, and each stock's demergers by the gap check after
        // the file; a year for each stock's group
        assertThat(queriesNaming(statistics, "ChargeScheduleEntity")).isLessThanOrEqualTo(2);
        assertThat(queriesNaming(statistics, "CorporateActionEntity")).isEqualTo(1 + stocks.size());
        assertThat(queriesNaming(statistics, "ProfitAndLossEntity")).isEqualTo(2);
    }

    private static String[] importedBuy(String stock, LocalDate day, String tradeId) {
        return new String[] {stock, isinFor(stock), day.toString(), "NSE", "EQ", "EQ", "buy", "false", "10", "100", tradeId, "O" + tradeId,
            day + "T10:15:30"};
    }

    private static long queriesNaming(Statistics statistics, String entity) {
        return Arrays.stream(statistics.getQueries()).filter(query -> Pattern.compile("\\b" + entity + "\\b").matcher(query).find())
                .mapToLong(query -> statistics.getQueryStatistics(query).getExecutionCount()).sum();
    }

    private static void assertNoMoreQueries(Map<String, Long> few, Map<String, Long> many) {
        assertThat(few).allSatisfy((read, queries) -> assertThat(many.get(read)).as("queries of %s, %d before", read, queries)
                .isLessThanOrEqualTo(queries + LATE_LOG_ROWS));
    }

    private void buyOnDays(int from, int to) {
        for (int day = from; day < to; day++) {
            buy("INFY", day);
        }
    }

    private void buy(String stock, int day) {
        ResponseEntity<String> answer = tradeV2(trade(stock, "DELIVERY", "BUY", 10, 1000, LocalDate.of(2025, 6, 2).plusDays(day).toString()));
        assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(200);
    }

    private Map<String, Long> statementsPerRead() {
        return statementsOf(Stream.concat(READS.stream(), Stream.of(heldAssets)).toList());
    }

    private Map<String, Long> statementsOf(List<String> reads) {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        Map<String, Long> statements = new LinkedHashMap<>();
        for (String read : reads) {
            statistics.clear();
            ResponseEntity<String> answer = call(HttpMethod.GET, read, admin(), null);
            assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(200);
            statements.put(read, statistics.getPrepareStatementCount());
        }
        return statements;
    }
}
