package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.integration.BrokerImportIntegrationTest.fyers;
import static com.thiru.wealthlens.integration.OpeningBackfillIntegrationTest.equity;
import static com.thiru.wealthlens.integration.OpeningBackfillIntegrationTest.tradebook;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;

import com.thiru.wealthlens.portfolio.dto.BrokerImportStartRequest;
import com.thiru.wealthlens.portfolio.dto.CustodyTransferRequest;
import com.thiru.wealthlens.portfolio.dto.InstrumentAliasRequest;
import com.thiru.wealthlens.portfolio.dto.SecurityMovementRequest;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.service.BrokerImportStartService;
import com.thiru.wealthlens.portfolio.service.CustodyTransferService;
import com.thiru.wealthlens.portfolio.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.service.SecurityMovementService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class BrokerImportStartIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "import-start@example.com";
    private static final UserMail USER = UserMail.from(EMAIL);
    private static final String IMPORTS = "/api/v1/me/portfolio/transactions/broker-imports";
    private static final LocalDate START = LocalDate.of(2025, 4, 1);
    private static final LocalDate EARLIER = LocalDate.of(2025, 3, 31);
    private static final LocalDate CREDIT_DATE = LocalDate.of(2025, 3, 28);

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private SecurityMovementService movements;

    @Autowired
    private CustodyTransferService transfers;

    @Autowired
    private BrokerImportStartService starts;

    @Autowired
    private InstrumentAliasService aliases;

    private String holder;

    @BeforeEach
    void setUpStart() {
        registerIsins("INFY", "TCS");
        holder = holderId(EMAIL, "Holder");
        setStart(BrokerName.ZERODHA);
    }

    @Test
    void importTrades_whenAnotherStockHasAnEarlierHandTrade_refusesNamingTheTrade() {
        // Given
        buyTcs(BrokerName.ZERODHA, "2024-06-01");
        String trade = jdbc().queryForObject("SELECT id FROM portfolio.transactions WHERE email = ?", String.class, EMAIL);

        // When
        importEarlier().statusCode(400).body("detail", containsString(trade)).body("detail", containsString("2024-06-01"));

        // Then
        assertThat(jdbc().queryForList("SELECT id FROM portfolio.transactions WHERE email = ?", String.class, EMAIL))
                .containsExactly(trade);
        assertThat(startOf(BrokerName.ZERODHA)).isEqualTo(START);
    }

    @Test
    void importTrades_whenAllEarlierFamiliesAreRefused_keepsTheStart() {
        // Given
        setStart(BrokerName.FYERS);
        aliases.register(List.of(new InstrumentAliasRequest(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.FYERS,
                "INFY", "INFY", null, null)));
        byte[] file = fyers(new String[] {"INFY", "INFY", "31 Mar 2025, 12:00:00 PM", "SELL", "Intraday", "5.00",
            "120.00", "600.00", "Equity", "=\"O1\"", "=\"T1\""});

        // When
        upload(file, "tradebook.csv", BrokerName.FYERS).multiPart("exchangeName", "NSE")
                .post(IMPORTS).then().statusCode(400).body("detail", containsString("no same-day intraday buy"));

        // Then
        assertThat(startOf(BrokerName.FYERS)).isEqualTo(START);
        assertThat(jdbc().queryForList("SELECT id FROM portfolio.transactions WHERE email = ?", String.class, EMAIL)).isEmpty();
        assertThat(jdbc().queryForList("SELECT id FROM portfolio.covered_periods WHERE email = ?", String.class, EMAIL)).isEmpty();
    }

    @Test
    void importTrades_whenOnlyAnEarlierIpoCreditIsRecorded_movesTheStartWithTheCredit() {
        // Given
        aliases.register(List.of(new InstrumentAliasRequest(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.ZERODHA,
                "INFY", "INFY", null, null)));
        String[] row = equity(EARLIER.toString(), "buy", 12, 250, "IPO", "IPO");
        row[1] = "";

        // When
        upload(tradebook(row), "tradebook.xlsx", BrokerName.ZERODHA).multiPart("ipoCreditDate", "INFY:" + EARLIER)
                .post(IMPORTS).then().statusCode(200).body(containsString("1 IPO credit recorded"))
                .body(containsString("Import start moved from " + START + " to " + EARLIER));

        // Then
        assertThat(startOf(BrokerName.ZERODHA)).isEqualTo(EARLIER);
        assertThat(jdbc().queryForList("SELECT id FROM portfolio.security_movements WHERE email = ?", String.class, EMAIL)).hasSize(1);
    }

    @Test
    void importTrades_whenOnlyTheStatedPeriodIsEarlier_movesTheStartWithThePeriod() {
        // Given
        byte[] file = tradebook();

        // When
        upload(file, "tradebook.xlsx", BrokerName.ZERODHA)
                .multiPart("coversFrom", EARLIER.toString()).multiPart("coversTo", START.toString())
                .post(IMPORTS).then().statusCode(200).body(containsString("Import start moved from " + START + " to " + EARLIER));

        // Then
        assertThat(startOf(BrokerName.ZERODHA)).isEqualTo(EARLIER);
        assertThat(jdbc().queryForList("SELECT id FROM portfolio.covered_periods WHERE email = ?", String.class, EMAIL)).hasSize(1);
    }

    @Test
    void importTrades_whenAnEarlierIpoCreditCommitsWhileTheMoveWaits_refusesNamingTheCredit() throws Exception {
        // Given / When / Then
        assertStartMoveWaitsFor(() -> recordCredit(holder));
    }

    @Test
    void importTrades_whenAMergeBringsAnEarlierCreditWhileTheMoveWaits_refusesNamingTheCredit() throws Exception {
        // Given
        String source = holderId(EMAIL, "Merge Source");
        String credit = recordCredit(source);

        // When / Then
        assertStartMoveWaitsFor(() -> {
            accountHolders.merge(EMAIL, source, holder);
            return credit;
        });
    }

    @Test
    void importTrades_whenAnIncomingCustodyTransferCommitsWhileTheMoveWaits_refusesNamingTheTransfer() throws Exception {
        // Given
        buyTcs(BrokerName.FYERS, "2025-03-20");
        CustodyTransferRequest transfer = new CustodyTransferRequest(holder, BrokerName.FYERS, BrokerName.ZERODHA, AssetType.EQUITY,
                "TCS", "TCS", isinFor("TCS"), 5.0, CREDIT_DATE, 0.0, null, List.of());

        // When / Then
        assertStartMoveWaitsFor(() -> transfers.record(USER, transfer).id());
    }

    private void assertStartMoveWaitsFor(Supplier<String> writer) throws Exception {
        JdbcTemplate jdbc = jdbc();
        try (var executor = Executors.newSingleThreadExecutor()) {
            AtomicReference<Future<ValidatableResponse>> upload = new AtomicReference<>();
            String entry = new TransactionTemplate(transactionManager).execute(status -> {
                String id = writer.get();
                entityManager.flush();
                Integer writerPid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                upload.set(executor.submit(this::importEarlier));
                await().atMost(Duration.ofSeconds(15)).until(() -> Boolean.TRUE.equals(waitingOnImportLock(jdbc, writerPid)));
                return id;
            });
            upload.get().get(15, TimeUnit.SECONDS).statusCode(400).body("detail", containsString(entry));
        }
        assertThat(startOf(BrokerName.ZERODHA)).isEqualTo(START);
        assertThat(jdbc.queryForList("SELECT id FROM portfolio.transactions WHERE email = ? AND stock_code = 'INFY'",
                String.class, EMAIL)).isEmpty();
    }

    private static Boolean waitingOnImportLock(JdbcTemplate jdbc, Integer writerPid) {
        return jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM pg_locks
                    WHERE NOT granted AND mode = 'ShareRowExclusiveLock' AND ? = ANY(pg_blocking_pids(pid))
                        AND relation IN ('portfolio.transactions'::regclass, 'portfolio.security_movements'::regclass,
                            'portfolio.custody_transfers'::regclass))
                """, Boolean.class, writerPid);
    }

    private String recordCredit(String accountHolderId) {
        SecurityMovementRequest credit = new SecurityMovementRequest(accountHolderId, BrokerName.ZERODHA, AssetType.EQUITY,
                "TCS", "TCS", isinFor("TCS"), MovementDirection.CREDIT, MovementReasonCode.IPO_CREDIT, 10.0,
                CREDIT_DATE, 100.0, null, 0.0, null, null, null, null, null, null, null, null, null, null);
        return movements.record(USER, credit).id();
    }

    private void buyTcs(BrokerName broker, String date) {
        given().header("Authorization", "Bearer " + generateToken(EMAIL)).contentType(ContentType.JSON)
                .body(Map.of("stockCode", "TCS", "brokerName", broker, "accountHolderId", holder, "assetType", "EQUITY",
                        "exchangeName", "NSE", "transactionType", "BUY", "transactionDate", date, "quantity", 10, "price", 100.0))
                .post("/api/v1/me/portfolio/transaction/v2").then().statusCode(200);
    }

    private void setStart(BrokerName broker) {
        starts.setStart(USER, new BrokerImportStartRequest(broker, holder, START));
    }

    private LocalDate startOf(BrokerName broker) {
        return starts.startOf(USER, broker, holder).orElseThrow();
    }

    private ValidatableResponse importEarlier() {
        byte[] file = tradebook(equity(EARLIER.toString(), "buy", 1, 100, "T1", "O1"));
        return upload(file, "tradebook.xlsx", BrokerName.ZERODHA).post(IMPORTS).then();
    }

    private RequestSpecification upload(byte[] file, String filename, BrokerName broker) {
        return given().header("Authorization", "Bearer " + generateToken(EMAIL)).multiPart("file", filename, file)
                .multiPart("brokerName", broker.name()).multiPart("accountHolderId", holder);
    }

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(postgresDataSource);
    }
}
