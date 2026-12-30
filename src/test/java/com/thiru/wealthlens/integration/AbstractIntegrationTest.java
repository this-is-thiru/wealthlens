package com.thiru.wealthlens.integration;

import com.thiru.wealthlens.identity.auth.config.AccessTokenConfig;
import com.thiru.wealthlens.identity.auth.entity.UserDetail;
import com.thiru.wealthlens.identity.auth.repository.UserDetailsRepository;
import com.thiru.wealthlens.portfolio.charges.engine.ChargeInstrumentResolver;
import com.thiru.wealthlens.portfolio.charges.engine.ChargeScheduleResolver;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeAccountRepository;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeCatalogueRepository;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeInstrumentRepository;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeScheduleRepository;
import com.thiru.wealthlens.portfolio.charges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.event.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentAliasRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.profitloss.repository.ProfitAndLossRepository;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.testsupport.FakeClamd;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Tag("integration")
@Isolated
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("integration-test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public abstract class AbstractIntegrationTest {

    /**
     * Reference data shared read-only by every test. Everything else is per-test state and is cleared after each test. Anything not listed here is wiped, so a new table needs no
     * change to this class — which is the point.
     */
    private static final Set<String> SEEDED_REFERENCE_TABLES = Set.of(
            // Written by ChargeSeederService, which since ADR-27 runs only when asked. Dropping it
            // between tests would leave whichever test seeds it carrying the cost for the rest, and
            // any rate card published afterwards would be rejected for naming codes the catalogue
            // no longer holds. It is reference data; it survives.
            //
            // charge_schedules is deliberately NOT here. Tests assert over the cards they create,
            // and shipped cards in the same table would make those assertions depend on which
            // class happened to run first. A test needing a rate card writes one.
            "charge_catalogue");

    @ServiceConnection
    protected static final PostgreSQLContainer POSTGRES_CONTAINER;
    static {
        /*
         * max_connections raised from Postgres's default 100 (W-337e): Spring's test context cache holds up to 32
         * contexts at once (spring.test.context.cache.maxSize), one HikariCP pool each at Boot's default size 10 — up
         * to 320 possible connections across the whole run's distinct property combinations, all against this one
         * shared container. The default ceiling made a long local or CI run fail with "sorry, too many clients
         * already" partway through, unrelated to any one test's correctness.
         */
        POSTGRES_CONTAINER = new PostgreSQLContainer("postgres:18").withCommand("postgres", "-c", "max_connections=400")
                .withInitScript("postgres-schema.sql");
        POSTGRES_CONTAINER.start();
    }

    /** The malware scanner every upload passes through (W-131e); shared and left running, as the database containers are. */
    protected static final FakeClamd CLAMD = FakeClamd.start();

    @AfterAll
    static void tearDownContainer() {
        // Containers are shared across all test classes in the same JVM.
        // Do NOT stop here — it would kill the databases for subsequent test classes,
        // causing them to hang indefinitely. The JVM exit cleans them up.
    }

    @DynamicPropertySource
    static void applicationProperties(DynamicPropertyRegistry registry) {
        registry.add("app.tax.documents.scan.host", () -> "localhost");
        registry.add("app.tax.documents.scan.port", CLAMD::port);
    }

    @LocalServerPort
    private int port;

    @Autowired
    protected DataSource postgresDataSource;

    @Autowired
    protected UserDetailsRepository userDetailsRepository;

    @Autowired
    protected CorporateActionRepository corporateActionRepository;

    @Autowired
    protected AppliedCorporateActionRepository appliedCorporateActionRepository;

    @Autowired
    protected ChargeCatalogueRepository chargeCatalogueRepository;

    @Autowired
    protected ChargeScheduleRepository chargeScheduleRepository;

    @Autowired
    protected ChargeInstrumentRepository chargeInstrumentRepository;

    @Autowired
    private ChargeScheduleResolver chargeScheduleResolver;

    @Autowired
    private ChargeInstrumentResolver chargeInstrumentResolver;

    @Autowired
    protected ChargeAccountRepository chargeAccountRepository;

    @Autowired
    protected UserChargeRepository userChargeRepository;

    @Autowired
    protected PortfolioRepository portfolioRepository;

    @Autowired
    protected TransactionRepository transactionRepository;

    @Autowired
    protected PendingTradeRepository pendingTradeRepository;

    @Autowired
    protected TradeOutcomeRepository tradeOutcomeRepository;

    @Autowired
    protected AccountHolders accountHolders;

    @Autowired
    protected ProfitAndLossRepository profitAndLossRepository;

    @Autowired
    private InstrumentAliasService instrumentAliasService;

    /** The application's own encoder and clock (W-358b), so a test token is signed and timed as a real one is. */
    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private Clock clock;

    /** Where this class's application answers, and the client that calls it. Static, as helpers are: every class here runs alone. */
    protected static String serverUrl;
    protected static RestTestClient client;

    @BeforeAll
    void connectClient() {
        serverUrl = "http://localhost:" + port;
        client = RestTestClient.bindToServer(new JdkClientHttpRequestFactory()).baseUrl(serverUrl).build();
    }

    /** The application's answer to {@code request}, whatever its status. */
    protected static <T> ResponseEntity<T> exchange(URI uri, HttpMethod method, HttpEntity<?> request, Class<T> type) {
        return entity(request(uri, method, request).exchange().returnResult(type));
    }

    /** As {@link #exchange}, where any answer but a 2xx fails the test: for a step the test takes for granted. */
    protected static <T> ResponseEntity<T> exchangeSuccessfully(URI uri, HttpMethod method, HttpEntity<?> request, Class<T> type) {
        return entity(request(uri, method, request).exchangeSuccessfully().returnResult(type));
    }

    private static RestTestClient.RequestHeadersSpec<?> request(URI uri, HttpMethod method, HttpEntity<?> request) {
        RestTestClient.RequestBodySpec sent = client.method(method).uri(uri).headers(headers -> headers.addAll(request.getHeaders()));
        return request.getBody() == null ? sent : sent.body(request.getBody());
    }

    private static <T> ResponseEntity<T> entity(EntityExchangeResult<T> answer) {
        return ResponseEntity.status(answer.getStatus()).headers(answer.getResponseHeaders()).body(answer.getResponseBody());
    }

    /**
     * Clears every PostgreSQL table except the seeded reference data and Flyway history. {@code TRUNCATE}, never
     * {@code DROP}: a dropped table would lose its indexes and constraints for every later class in the shared container
     * (W-300's lesson, from when collections were dropped).
     */
    @AfterEach
    void cleanDatabase() {
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        // Every module's schema (W-694, D-1659); wealthlens holds only Flyway's history
        List<Map<String, Object>> tables = jdbc.queryForList("SELECT table_schema, table_name FROM information_schema.tables"
                + " WHERE table_schema IN ('identity', 'portfolio', 'tax')"
                + " AND table_type = 'BASE TABLE'");
        List<String> toTruncate = tables.stream()
                .filter(table -> !SEEDED_REFERENCE_TABLES.contains((String) table.get("table_name")))
                .map(table -> "\"" + table.get("table_schema") + "\".\"" + table.get("table_name") + "\"")
                .toList();
        if (!toTruncate.isEmpty()) {
            jdbc.execute("TRUNCATE TABLE " + String.join(", ", toTruncate) + " CASCADE");
        }
        // The resolvers hold what they read, and no service wrote this change
        chargeScheduleResolver.evictAll();
        chargeInstrumentResolver.evictAll();
    }

    /** A table's name with its module's schema (W-399, D-1190), for a helper handed a bare table name. */
    protected String qualified(String table) {
        return new JdbcTemplate(postgresDataSource).queryForObject("SELECT table_schema FROM information_schema.tables"
                + " WHERE table_name = ? AND table_schema NOT IN ('pg_catalog', 'information_schema')", String.class, table) + "." + table;
    }

    /** The login of {@code email} from PostgreSQL (W-337c1); {@code null} when there is none. */
    protected UserDetail storedLogin(String email) {
        return userDetailsRepository.findByEmail(email).orElse(null);
    }

    /** A login for each of {@code emails}: an admin's route that names a person refuses an email nobody has (W-873). */
    protected void haveAccounts(String... emails) {
        for (String email : emails) {
            UserDetail user = new UserDetail();
            user.setEmail(email);
            user.setPassword("no test signs in with this");
            user.setRoles("USER");
            saveLogin(user);
        }
    }

    /** Saves a {@link UserDetail} into PostgreSQL (W-337c1). */
    protected UserDetail saveLogin(UserDetail user) {
        return userDetailsRepository.save(user);
    }

    /** Deterministic valid-shape ISIN for a test stock code, shared by {@link #registerIsins} and direct-save fixtures (W-524). */
    protected static String isinFor(String stockCode) {
        String key = stockCode == null ? "DEFAULT" : stockCode;
        return "IN" + String.format("%09d", Math.floorMod(key.hashCode(), 1_000_000_000)) + "0";
    }

    /** Puts a fixture's instrument on file as its type, as every stored record's is (W-650g); one on file as another type becomes this. */
    protected void putOnFile(String stockCode, AssetType assetType) {
        if (stockCode != null && assetType != null && assetType != AssetType.LAND_OR_BUILDING) {
            new JdbcTemplate(postgresDataSource).update("INSERT INTO portfolio.instruments (stock_code, asset_type, kind) VALUES (?, ?, ?)"
                    + " ON CONFLICT (stock_code) DO UPDATE SET asset_type = EXCLUDED.asset_type, kind = EXCLUDED.kind"
                    + " WHERE instruments.asset_type <> EXCLUDED.asset_type", stockCode, assetType.name(), kindOf(assetType));
        }
    }

    /** A fixture's equity is a company's share unless it says otherwise (W-782); a deposit or a policy has no kind. */
    private static String kindOf(AssetType assetType) {
        return Arrays.stream(InstrumentKind.values()).filter(kind -> kind.assetType() == assetType).map(InstrumentKind::name).findFirst()
                .orElse(null);
    }

    protected AssetEntity onFile(AssetEntity asset) {
        putOnFile(asset.getStockCode(), asset.getAssetType());
        return asset;
    }

    protected TransactionEntity onFile(TransactionEntity transaction) {
        putOnFile(transaction.getStockCode(), transaction.getAssetType());
        return transaction;
    }

    protected TradeOutcomeEntity onFile(TradeOutcomeEntity outcome) {
        putOnFile(outcome.getStockCode(), outcome.getAssetType());
        return outcome;
    }

    /** One holder's lots at one broker, sold ones too, which no reader of the app asks for together. */
    protected List<AssetEntity> lotsAt(String email, BrokerName brokerName, String accountHolderId) {
        return portfolioRepository.findByEmailAndAccountHolderId(email, accountHolderId).stream()
                .filter(lot -> lot.getBrokerName() == brokerName).toList();
    }

    /** Saves a fixture {@link AssetEntity}, filling a deterministic ISIN on security rows when absent (W-524). */
    protected AssetEntity saveAsset(AssetEntity asset) {
        if (asset.getIsin() == null && asset.getAssetType() != null && asset.getAssetType().hasIsin()) {
            asset.setIsin(isinFor(asset.getStockCode()));
        }
        return portfolioRepository.save(onFile(asset));
    }

    /** Saves a fixture {@link TransactionEntity}, filling a deterministic ISIN on security rows when absent (W-524). */
    protected TransactionEntity saveTransaction(TransactionEntity transaction) {
        if (transaction.getIsin() == null && transaction.getAssetType() != null && transaction.getAssetType().hasIsin()) {
            transaction.setIsin(isinFor(transaction.getStockCode()));
        }
        return transactionRepository.save(onFile(transaction));
    }

    /** Records a fixture corporate action as applied in {@code portfolio.applied_corporate_actions} (W-540c1). */
    protected AppliedCorporateActionEntity saveAppliedAction(String email, CorporateActionEntity action, BrokerName brokerName) {
        return appliedCorporateActionRepository.save(AppliedCorporateActionEntity.builder()
                .corporateActionId(action.getId())
                .email(email)
                .stockCode(action.getStockCode())
                .brokerName(brokerName)
                .appliedAt(LocalDateTime.now(ZoneOffset.UTC))
                .build());
    }

    protected String waitingSale(String email, String holderId, BrokerName broker, String isin, double quantity) {
        LocalDate date = LocalDate.of(2025, 5, 2);
        AssetRequest request = new AssetRequest();
        request.setEmail(email);
        request.setStockCode("ACME");
        request.setStockName("Acme Ltd");
        request.setIsin(isin);
        request.setExchangeName("NSE");
        request.setBrokerName(broker);
        request.setAccountHolderId(holderId);
        request.setAssetType(AssetType.EQUITY);
        request.setTransactionType(TransactionType.SELL);
        request.setQuantity(quantity);
        request.setPrice(150.0);
        request.setTransactionDate(date);
        request.setIdempotencyKey("broker-trade:" + holderId + "-" + broker);

        PendingTradeEntity sale = new PendingTradeEntity();
        sale.setEmail(email);
        sale.setStatus(PendingTradeStatus.PENDING);
        sale.setReasonCode(PendingReasonCode.EXCEEDS_HOLDING);
        sale.setReason("Sale exceeds holding");
        sale.setSource(HeldTradeSource.BROKER_IMPORT);
        sale.setTradeFlow(TradeFlow.V2);
        sale.setIdempotencyKey(request.getIdempotencyKey());
        sale.setStockCode(request.getStockCode());
        sale.setStockName(request.getStockName());
        sale.setAssetType(request.getAssetType());
        sale.setBrokerName(broker);
        sale.setAccountHolderId(holderId);
        sale.setTransactionType(TransactionType.SELL);
        sale.setQuantity(quantity);
        sale.setPrice(request.getPrice());
        sale.setTransactionDate(date);
        sale.setExecutedAt(date.atTime(4, 45));
        sale.setAssetRequest(request);
        return pendingTradeRepository.save(sale).getId();
    }

    /** Saves a fixture awaiting-corporate-action pending trade from a legacy {@link TransactionEntity} template (W-540b1). */
    protected PendingTradeEntity savePendingTemporary(TransactionEntity temp) {
        PendingTradeEntity pending = new PendingTradeEntity();
        pending.setId(temp.getId());
        pending.setEmail(temp.getEmail());
        pending.setStatus(PendingTradeStatus.PENDING);
        pending.setReasonCode(PendingReasonCode.AWAITING_CORPORATE_ACTION);
        pending.setReason("Waiting for a corporate action to be performed before recording");
        pending.setSource(HeldTradeSource.BY_HAND);
        pending.setTradeFlow(temp.getTradeFlow() != null ? temp.getTradeFlow() : TradeFlow.V2);
        pending.setIdempotencyKey(temp.getIdempotencyKey());
        pending.setStockCode(temp.getStockCode());
        pending.setStockName(temp.getStockName());
        pending.setAssetType(temp.getAssetType());
        pending.setBrokerName(temp.getBrokerName() != null ? temp.getBrokerName() : BrokerName.ZERODHA);
        pending.setAccountHolderId(temp.getAccountHolderId() != null ? temp.getAccountHolderId() : ownHolderId(temp.getEmail()));
        pending.setTransactionType(temp.getTransactionType() != null ? temp.getTransactionType() : TransactionType.BUY);
        pending.setQuantity(temp.getQuantity() != null ? temp.getQuantity() : 0.0);
        pending.setPrice(temp.getPrice());
        pending.setTransactionDate(temp.getTransactionDate() != null ? temp.getTransactionDate()
                : temp.getAssetRequest() != null && temp.getAssetRequest().getTransactionDate() != null
                        ? temp.getAssetRequest().getTransactionDate() : LocalDate.of(2024, 1, 1));
        pending.setExecutedAt(temp.getOrderExecutionTime());
        pending.setAssetRequest(temp.getAssetRequest());
        PendingTradeEntity saved = pendingTradeRepository.save(pending);
        temp.setId(saved.getId());
        return saved;
    }

    /** Saves a fixture {@link TradeOutcomeEntity}, filling a deterministic ISIN on security rows when absent (W-524). */
    protected TradeOutcomeEntity saveTradeOutcome(TradeOutcomeEntity outcome) {
        if (outcome.getIsin() == null && outcome.getAssetType() != null && outcome.getAssetType().hasIsin()) {
            outcome.setIsin(isinFor(outcome.getStockCode()));
        }
        return tradeOutcomeRepository.save(onFile(outcome));
    }

    /**
     * Registers an ISIN open at both ends for each code, so a test's trades of it carry one (W-522, D-1298 C1a): a made-up ISIN per
     * code in the registry's shape, the same code always the same ISIN.
     */
    protected void registerIsins(String... stockCodes) {
        registerIsins(AssetType.EQUITY, stockCodes);
    }

    protected void registerIsins(AssetType assetType, String... stockCodes) {
        Arrays.stream(stockCodes).forEach(code -> putOnFile(code, assetType));
        instrumentAliasService.register(Arrays.stream(stockCodes).map(code -> new InstrumentAliasRequest(InstrumentAliasKind.ISIN, null,
                isinFor(code), code, null, null)).toList());
    }

    /**
     * Puts on file what names each instrument, each entry written with the keys of {@link InstrumentAliasRequest}; one not on file yet is a
     * company's share.
     */
    protected void putOnFile(List<? extends Map<String, ?>> aliases) {
        aliases.forEach(alias -> new JdbcTemplate(postgresDataSource).update("INSERT INTO portfolio.instruments (stock_code, asset_type, kind)"
                + " VALUES (?, 'EQUITY', 'COMPANY_SHARE') ON CONFLICT DO NOTHING", alias.get("stockCode")));
        instrumentAliasService.register(aliases.stream().map(alias -> new InstrumentAliasRequest(
                InstrumentAliasKind.valueOf((String) alias.get("kind")),
                alias.get("brokerName") == null ? null : BrokerName.valueOf((String) alias.get("brokerName")), (String) alias.get("value"),
                (String) alias.get("stockCode"), day(alias.get("validFrom")), day(alias.get("validTo")))).toList());
    }

    private static LocalDate day(Object written) {
        return written == null ? null : LocalDate.parse((String) written);
    }

    /** The login's own account holder's id, made on first use (W-502a). */
    protected String ownHolderId(String email) {
        return accountHolders.own(email).getId();
    }

    /** What the profile naming the login's own holder is taxed on: every trade of that holder (W-485, W-502a, W-505b). */
    protected TradeHolder ownTrades(String email) {
        return new TradeHolder(ownHolderId(email));
    }

    /** The id of the login's holder called {@code name} (case aside), registered first where the login has none (W-502a). */
    protected String holderId(String email, String name) {
        return accountHolders.list(email).stream().filter(holder -> holder.getName().equalsIgnoreCase(name.strip())).findFirst()
                .orElseGet(() -> accountHolders.register(email, name)).getId();
    }

    protected String generateToken(String email) {
        return generateToken(email, "USER");
    }

    protected String generateToken(String email, String role) {
        Instant now = clock.instant();
        return token(email, role, now, now.plus(Duration.ofMinutes(15)));
    }

    protected String generateExpiredToken(String email, String role) {
        Instant issued = clock.instant().minus(Duration.ofHours(1));
        return token(email, role, issued, issued.plus(Duration.ofMinutes(15)));
    }

    private String token(String email, String role, Instant issuedAt, Instant expiresAt) {
        JwtClaimsSet claims = JwtClaimsSet.builder().subject(email).issuedAt(issuedAt).expiresAt(expiresAt)
                .claim(AccessTokenConfig.AUTHORITIES_CLAIM, List.of("ROLE_" + role)).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }
}
