package com.thiru.wealthlens.integration;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;

import com.thiru.wealthlens.auth.config.AccessTokenConfig;
import com.thiru.wealthlens.portfolio.dto.BrokerImportStartRequest;
import com.thiru.wealthlens.portfolio.dto.InstrumentAliasRequest;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.service.AccountHolders;
import com.thiru.wealthlens.portfolio.service.BrokerImportStartService;
import com.thiru.wealthlens.portfolio.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.testsupport.FakeClamd;
import io.restassured.RestAssured;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.log4j.Log4j2;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.parallel.Isolated;
import org.mockito.invocation.Invocation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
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

    static final PostgreSQLContainer POSTGRES_CONTAINER = new PostgreSQLContainer("postgres:18")
            .withCommand("postgres", "-c", "max_connections=400")
            .withInitScript("postgres-schema.sql");

    static final FakeClamd CLAMD = FakeClamd.start();

    static {
        POSTGRES_CONTAINER.start();
    }

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES_CONTAINER::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES_CONTAINER::getUsername);
        registry.add("spring.datasource.password", POSTGRES_CONTAINER::getPassword);
        registry.add("app.tax.documents.scan.host", () -> "localhost");
        registry.add("app.tax.documents.scan.port", CLAMD::port);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private Clock clock;

    @Autowired
    private InstrumentAliasService instrumentAliasService;

    @Autowired
    private AccountHolders accountHolders;

    @Autowired
    private BrokerImportStartService starts;

    @MockitoSpyBean
    private HoldingRebuild holdingRebuild;

    private String holder;

    @BeforeAll
    void setUpBenchmark() {
        RestAssured.port = port;
        List<InstrumentAliasRequest> aliases = new ArrayList<>(KEYS);
        for (int k = 0; k < KEYS; k++) {
            String code = stockCode(k);
            aliases.add(new InstrumentAliasRequest(InstrumentAliasKind.ISIN, null, isin(k), code, null, null));
        }
        instrumentAliasService.register(aliases);
        holder = accountHolders.register(EMAIL, "Bench Holder").getId();
        starts.setStart(UserMail.from(EMAIL), new BrokerImportStartRequest(BrokerName.ZERODHA, holder, LocalDate.of(2015, 1, 1)));
    }

    @Test
    void importTrades_whenTenYearsOfTwoHundredKeysAreBackfilled_rebuildsEachKeyAtMostOnce() throws IOException {
        // Given: one 2026 buy per key so every row of the 2016–2025 file is late and requires a rebuild
        byte[] seed2026 = buildCsv(seedRows2026());
        importZerodha(seed2026, "seed-2026.csv");

        byte[] backfill = buildCsv(backfillRows());
        clearInvocations(holdingRebuild);

        // When: upload 10 years × 200 keys × 40 trades = 8,000 rows through the real import route
        long startNanos = System.nanoTime();
        importZerodha(backfill, "backfill-10y.csv");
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

        assertThat(rebuildsByKey).as("every backfilled key was rebuilt").hasSize(KEYS);
        assertThat(maxPerKey).as("each key rebuilt at most once").isLessThanOrEqualTo(1);
        assertThat(totalRebuilds).as("total rebuild calls equal to key count").isEqualTo(KEYS);
    }

    private void importZerodha(byte[] csv, String filename) {
        given().header("Authorization", "Bearer " + token())
                .multiPart("file", filename, csv, "text/csv")
                .queryParam("brokerName", "ZERODHA")
                .queryParam("accountHolderId", holder)
                .post(IMPORTS)
                .then().statusCode(200);
    }

    private String token() {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder().subject(EMAIL).issuedAt(now).expiresAt(now.plus(Duration.ofMinutes(15)))
                .claim(AccessTokenConfig.AUTHORITIES_CLAIM, List.of("ROLE_USER")).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private static List<String> seedRows2026() {
        List<String> rows = new ArrayList<>(KEYS);
        for (int k = 0; k < KEYS; k++) {
            String code = stockCode(k);
            rows.add(code + "," + isin(k) + ",2026-01-10,NSE,EQ,EQ,buy,false,10,500.0,s" + k + ",s" + k + ",2026-01-10T10:00:00");
        }
        return rows;
    }

    /** 200 keys × 40 trades (20 buys of 10, 20 sells of 5) spanning 2016-01-15 to 2025-10-15 (~90 days apart). */
    private static List<String> backfillRows() {
        List<String> rows = new ArrayList<>(KEYS * TRADES_PER_KEY);
        LocalDate start = LocalDate.of(2016, 1, 15);
        for (int k = 0; k < KEYS; k++) {
            String code = stockCode(k);
            String isin = isin(k);
            for (int t = 0; t < TRADES_PER_KEY; t++) {
                boolean buy = t % 2 == 0;
                LocalDate date = start.plusDays(t * 90L);
                String side = buy ? "buy" : "sell";
                double qty = buy ? 10.0 : 5.0;
                double price = 100.0 + t * 5.0;
                String id = "b" + k + "_" + t;
                rows.add(code + "," + isin + "," + date + ",NSE,EQ,EQ," + side + ",false," + qty + "," + price
                        + "," + id + "," + id + "," + date + "T10:15:30");
            }
        }
        return rows;
    }

    private static byte[] buildCsv(List<String> rows) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PrintWriter writer = new PrintWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8))) {
            writer.println("Symbol,ISIN,Trade Date,Exchange,Segment,Series,Trade Type,Auction,Quantity,Price,Trade ID,Order ID,Order Execution Time");
            for (String row : rows) {
                writer.println(row);
            }
        }
        return out.toByteArray();
    }

    private static String stockCode(int index) {
        return "STK%03d".formatted(index);
    }

    private static String isin(int index) {
        return "INE%09d".formatted(index + 1);
    }
}
