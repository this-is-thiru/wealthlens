package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.integration.portfolio.OpeningBackfillIntegrationTest.tradebook;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;

import com.thiru.wealthlens.identity.auth.config.AccessTokenConfig;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportStartRequest;
import com.thiru.wealthlens.portfolio.importing.service.BrokerImportStartService;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentConfirmationRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentConfirmationRequest.Identifier;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentConfirmationService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.testsupport.FakeClamd;
import com.thiru.wealthlens.testsupport.UploadForm;
import jakarta.persistence.EntityManagerFactory;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.log4j.Log4j2;
import org.hibernate.SessionFactory;
import org.hibernate.stat.QueryStatistics;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.parallel.Isolated;
import org.mockito.invocation.Invocation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * W-586f C2 (D-1466): uploads a generated 10-year Zerodha file of 200 keys × 40 trades (8,000 rows) ahead of an existing
 * 2026 trade per key so every row is late, asserting via a Spring spy on {@link HoldingRebuild} that each key is rebuilt at
 * most once (≤ 1 per key, 200 total) and logging the elapsed time. Runs only under {@code -Pbenchmark}.
 */
@Log4j2
@Tag("benchmark")
@Isolated
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("integration-test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LongBackfillBenchmarkTest {

    private static final String EMAIL = "long-backfill-bench@example.com";
    private static final String IMPORTS = "/api/v1/me/portfolio/transactions/broker-imports";
    private static final int KEYS = 200;
    private static final int TRADES_PER_KEY = 40;

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES_CONTAINER = new PostgreSQLContainer("postgres:18")
            .withCommand("postgres", "-c", "max_connections=400")
            .withInitScript("postgres-schema.sql");

    static final FakeClamd CLAMD = FakeClamd.start();

    static {
        POSTGRES_CONTAINER.start();
    }

    @DynamicPropertySource
    static void applicationProperties(DynamicPropertyRegistry registry) {
        registry.add("app.tax.documents.scan.host", () -> "localhost");
        registry.add("app.tax.documents.scan.port", CLAMD::port);
        registry.add("spring.jpa.properties.hibernate.generate_statistics", () -> "true");
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private Clock clock;

    @Autowired
    private InstrumentConfirmationService instrumentConfirmationService;

    @Autowired
    private AccountHolders accountHolders;

    @Autowired
    private BrokerImportStartService starts;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @MockitoSpyBean
    private HoldingRebuild holdingRebuild;

    private String holder;

    private RestTestClient client;

    @BeforeAll
    void setUpBenchmark() {
        client = RestTestClient.bindToServer(new JdkClientHttpRequestFactory()).baseUrl("http://localhost:" + port).build();
        List<InstrumentConfirmationRequest> stocks = new ArrayList<>(KEYS);
        for (int k = 0; k < KEYS; k++) {
            String code = stockCode(k);
            stocks.add(new InstrumentConfirmationRequest(code, code, InstrumentKind.COMPANY_SHARE, null, null,
                    List.of(new Identifier(InstrumentAliasKind.ISIN, null, isin(k), null, null)), null, null));
        }
        instrumentConfirmationService.confirm(stocks);
        holder = accountHolders.register(EMAIL, "Bench Holder").getId();
        starts.setStart(UserMail.from(EMAIL), new BrokerImportStartRequest(BrokerName.ZERODHA, holder, LocalDate.of(2015, 1, 1)));
    }

    @Test
    void importTrades_whenTenYearsOfTwoHundredKeysAreBackfilled_rebuildsEachKeyAtMostOnce() {
        // Given: one 2026 buy per key so every row of the 2016–2025 file is late and requires a rebuild
        byte[] seed2026 = tradebook(seedRows2026().toArray(String[][]::new));
        importZerodha(seed2026, "seed-2026.xlsx");

        byte[] backfill = tradebook(backfillRows().toArray(String[][]::new));
        AtomicLong rebuildNanos = new AtomicLong();
        doAnswer(invocation -> {
            long t0 = System.nanoTime();
            try {
                return invocation.callRealMethod();
            } finally {
                rebuildNanos.addAndGet(System.nanoTime() - t0);
            }
        }).when(holdingRebuild).rebuild(any(UserMail.class), any(HoldingKey.class));
        clearInvocations(holdingRebuild);
        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.clear();

        // When: upload 10 years × 200 keys × 40 trades = 8,000 rows through the real import route
        long startNanos = System.nanoTime();
        importZerodha(backfill, "backfill-10y.xlsx");
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;

        // Then: count rebuild calls per key via the Spring spy
        Map<HoldingKey, Integer> rebuildsByKey = new HashMap<>();
        for (Invocation invocation : mockingDetails(holdingRebuild).getInvocations()) {
            if ("rebuild".equals(invocation.getMethod().getName())) {
                HoldingKey key = invocation.getArgument(1);
                rebuildsByKey.merge(key, 1, Integer::sum);
            }
        }
        int totalRebuilds = rebuildsByKey.values().stream().mapToInt(Integer::intValue).sum();
        int maxPerKey = rebuildsByKey.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        log.info("W-586f long backfill benchmark: {} keys × {} trades ({} rows) -> {} total rebuilds (max {} per key) in {} ms",
                KEYS, TRADES_PER_KEY, KEYS * TRADES_PER_KEY, totalRebuilds, maxPerKey, elapsedMs);
        logProfile(KEYS * TRADES_PER_KEY, elapsedMs, rebuildNanos.get() / 1_000_000L, stats);

        assertThat(rebuildsByKey).as("every backfilled key was rebuilt").hasSize(KEYS);
        assertThat(maxPerKey).as("each key rebuilt at most once").isLessThanOrEqualTo(1);
        assertThat(totalRebuilds).as("total rebuild calls equal to key count").isEqualTo(KEYS);
    }

    private static void logProfile(int rows, long elapsedMs, long rebuildMs, Statistics stats) {
        double rowsPerSec = elapsedMs > 0 ? (rows * 1000.0) / elapsedMs : 0.0;
        long restMs = Math.max(0L, elapsedMs - rebuildMs);
        double rebuildPct = elapsedMs > 0 ? (rebuildMs * 100.0) / elapsedMs : 0.0;
        double restPct = elapsedMs > 0 ? (restMs * 100.0) / elapsedMs : 0.0;
        log.info("W-604 summary: {} rows, {} ms, {} rows/s",
                rows, elapsedMs, String.format("%.2f", rowsPerSec));
        log.info("W-604 phases: rebuild={} ms ({}%), rest={} ms ({}%)",
                rebuildMs, String.format("%.1f", rebuildPct), restMs, String.format("%.1f", restPct));
        log.info("W-604 hibernate: preparedStatements={}, entitiesLoaded={}, entitiesInserted={}, entitiesUpdated={}, flushes={}, transactions={}",
                stats.getPrepareStatementCount(), stats.getEntityLoadCount(), stats.getEntityInsertCount(),
                stats.getEntityUpdateCount(), stats.getFlushCount(), stats.getTransactionCount());
        List<String> topQueries = Arrays.stream(stats.getQueries())
                .sorted(Comparator.comparingLong((String q) -> stats.getQueryStatistics(q).getExecutionTotalTime()).reversed())
                .limit(10)
                .toList();
        for (int i = 0; i < topQueries.size(); i++) {
            String query = topQueries.get(i);
            QueryStatistics qs = stats.getQueryStatistics(query);
            log.info("W-604 query #{}: count={}, totalMs={}, sql={}",
                    i + 1, qs.getExecutionCount(), qs.getExecutionTotalTime(), truncate(query, 160));
        }
    }

    private static String truncate(String sql, int maxLen) {
        String singleLine = sql.replaceAll("\\s+", " ").trim();
        return singleLine.length() <= maxLen ? singleLine : singleLine.substring(0, maxLen);
    }

    private void importZerodha(byte[] workbook, String filename) {
        client.post().uri(uri -> uri.path(IMPORTS).queryParam("brokerName", "ZERODHA").queryParam("accountHolderId", holder).build())
                .header("Authorization", "Bearer " + token()).contentType(MediaType.MULTIPART_FORM_DATA)
                .body(UploadForm.of(filename, workbook).parts()).exchange().expectStatus().isEqualTo(200);
    }

    private String token() {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder().subject(EMAIL).issuedAt(now).expiresAt(now.plus(Duration.ofMinutes(15)))
                .claim(AccessTokenConfig.AUTHORITIES_CLAIM, List.of("ROLE_USER")).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private static List<String[]> seedRows2026() {
        List<String[]> rows = new ArrayList<>(KEYS);
        for (int k = 0; k < KEYS; k++) {
            rows.add(row(stockCode(k), isin(k), LocalDate.of(2026, 1, 10), "buy", 10.0, 500.0, "s" + k));
        }
        return rows;
    }

    /** 200 keys × 40 trades (20 buys of 10, 20 sells of 5) spanning 2016-01-15 to 2025-08-08 (90 days apart). */
    private static List<String[]> backfillRows() {
        List<String[]> rows = new ArrayList<>(KEYS * TRADES_PER_KEY);
        LocalDate start = LocalDate.of(2016, 1, 15);
        for (int k = 0; k < KEYS; k++) {
            for (int t = 0; t < TRADES_PER_KEY; t++) {
                boolean buy = t % 2 == 0;
                rows.add(row(stockCode(k), isin(k), start.plusDays(t * 90L), buy ? "buy" : "sell", buy ? 10.0 : 5.0,
                        100.0 + t * 5.0, "b" + k + "_" + t));
            }
        }
        return rows;
    }

    /** One Zerodha tradebook row, in the column order {@code OpeningBackfillIntegrationTest.tradebook} writes. */
    private static String[] row(String code, String isin, LocalDate date, String side, double quantity, double price, String id) {
        return new String[] {code, isin, date.toString(), "NSE", "EQ", "EQ", side, "false", String.valueOf(quantity),
            String.valueOf(price), id, id, date + "T10:15:30"};
    }

    private static String stockCode(int index) {
        return "STK%03d".formatted(index);
    }

    private static String isin(int index) {
        return "INE%09d".formatted(index + 1);
    }
}
