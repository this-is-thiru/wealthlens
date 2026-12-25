package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import jakarta.persistence.EntityManagerFactory;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;

/** That a page's queries do not grow with the trades behind it: at prod's distance each one costs its reader 54 ms (W-680). */
@TestPropertySource(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class ReadQueryCountIntegrationTest extends AbstractChargeAuditIntegrationTest {

    private static final List<String> READS = List.of("/api/v1/me/portfolio/stocks", "/api/v1/me/portfolio/transactions",
            "/api/v1/me/portfolio/holding-entries", "/api/v1/me/portfolio/analytics/portfolio-summary",
            "/api/v1/me/portfolio/analytics/trade-activity", "/api/v1/me/charges/user-charges", "/api/v1/me/charges/user-charges/totals",
            "/api/v1/me/charges/user-charges/reconciliation",
            "/api/v1/admin/portfolio/users/" + EMAIL + "/holding-rebuild/differences");
    private static final int FEW = 2;
    private static final int ADDED = 15;
    /** The access log's row is written after the answer, so a count can hold the row of the call before. */
    private static final long LATE_LOG_ROWS = 2;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @BeforeEach
    void registerTheTradedIsin() {
        registerIsins("INFY");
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
        assertThat(READS).allSatisfy(read -> assertThat(many.get(read)).as("queries of %s with %d trades, %d with %d", read, FEW + ADDED,
                few.get(read), FEW).isLessThanOrEqualTo(few.get(read) + LATE_LOG_ROWS));
    }

    private void buyOnDays(int from, int to) {
        for (int day = from; day < to; day++) {
            Map<String, Object> buy = trade("INFY", "DELIVERY", "BUY", 10, 1000, LocalDate.of(2025, 6, 2).plusDays(day).toString());
            ResponseEntity<String> answer = tradeV2(buy);
            assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(200);
        }
    }

    private Map<String, Long> statementsPerRead() {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        Map<String, Long> statements = new LinkedHashMap<>();
        for (String read : READS) {
            statistics.clear();
            ResponseEntity<String> answer = call(HttpMethod.GET, read, admin(), null);
            assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(200);
            statements.put(read, statistics.getPrepareStatementCount());
        }
        return statements;
    }
}
