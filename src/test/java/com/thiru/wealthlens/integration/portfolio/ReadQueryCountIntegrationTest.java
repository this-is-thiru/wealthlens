package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import jakarta.persistence.EntityManagerFactory;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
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
