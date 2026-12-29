package com.thiru.wealthlens.integration.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.thiru.wealthlens.identity.auth.dto.LoginRequest;
import com.thiru.wealthlens.identity.auth.dto.RegistrationRequest;
import com.thiru.wealthlens.identity.auth.entity.RefreshToken;
import com.thiru.wealthlens.identity.auth.entity.UserDetail;
import com.thiru.wealthlens.identity.auth.repository.RefreshTokenRepository;
import com.thiru.wealthlens.identity.privacy.AccountErasureReceipt;
import com.thiru.wealthlens.identity.privacy.AccountErasureRequest;
import com.thiru.wealthlens.identity.privacy.AccountErasureRequestRepository;
import com.thiru.wealthlens.identity.privacy.AccountErasureService;
import com.thiru.wealthlens.identity.privacy.BreachNotice;
import com.thiru.wealthlens.identity.privacy.BreachNoticeRepository;
import com.thiru.wealthlens.identity.privacy.PersonalDataHolder;
import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.tax.planning.jobs.AccountErasure;
import com.thiru.wealthlens.tax.planning.jobs.TaxJobRunner;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfile;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.testsupport.SettableClock;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.Primary;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Erasure of a whole account over HTTP and PostgreSQL (W-237d, C1a – C7a), on a clock the test sets. Times counted by hand: asked
 * at 2027-06-10T08:00Z with {@code erasure-hold: P1Y} (application-integration-test.yaml) → erased from 2028-06-10T08:00Z, one
 * calendar year later, not a second before.
 *
 * <p>The guard: every {@code @Document} in the app with a field naming a person ({@code email}, or {@code principal} for the
 * access log) is given a row for Anu and one for Bala; after the erasure none of Anu's is left and all of Bala's are. A new
 * per-user collection that no {@link PersonalDataHolder} erases fails here without anyone listing it.
 */
class AccountErasureIntegrationTest extends AbstractIntegrationTest {

    private static final String ANU = "anu@example.com";
    private static final String BALA = "bala@example.com";
    private static final String OWNER = "owner@example.com";
    private static final String PASSWORD = "anu-password-1";
    private static final String ASKED = "2027-06-10T08:00:00Z";
    private static final String HOLD_ENDS = "2028-06-10T08:00:00Z";

    /** Fields that name the person a row belongs to. */
    private static final List<String> PERSON_FIELDS = List.of("email", "principal");

    /** The record that the erasure was done (C2a): it outlives the account by design. */
    private static final String KEPT = "privacy_erasure_requests";

    /** The tables whose rows carry a NOT NULL account holder id beside the person (W-502a, V35 – V36). */
    private static final Set<String> HOLDER_TABLES = Set.of("assets", "transactions", "trade_outcomes", "profit_and_loss", "charge_accounts",
            "user_charges");

    @TestConfiguration
    static class SetDayAndAFailingHolder {

        @Bean
        @Primary
        SettableClock settableClock() {
            return new SettableClock();
        }

        @Bean
        FailingHolder failingHolder() {
            return new FailingHolder();
        }
    }

    /** Fails the next erasure once, just before the login would go, as a store that is down would. */
    static class FailingHolder implements PersonalDataHolder {

        private final AtomicBoolean failNext = new AtomicBoolean();

        /** Stands in for a store the notice already describes. */
        @Override
        public String noticePart() {
            return "portfolio";
        }

        @Override
        public void erase(String email) {
            if (failNext.getAndSet(false)) {
                throw new IllegalStateException("store unavailable");
            }
        }

        @Override
        public int getOrder() {
            return LOWEST_PRECEDENCE - 1;
        }
    }

    @Autowired
    private SettableClock clock;

    @Autowired
    private TaxJobRunner runner;

    @Autowired
    private AccountErasure accountErasure;

    @Autowired
    private FailingHolder failingHolder;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AccountErasureService accountErasureService;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private AccountErasureRequestRepository accountErasureRequestRepository;

    @Autowired
    private BreachNoticeRepository breachNoticeRepository;

    @Autowired
    private TaxpayerProfileRepository taxpayerProfileRepository;

    @BeforeEach
    void twoAccountsOnTheDayAnuAsks() {
        clock.set(ASKED);
        for (String email : List.of(ANU, BALA)) {
            UserDetail user = new UserDetail();
            user.setEmail(email);
            user.setPassword(passwordEncoder.encode(PASSWORD));
            user.setRoles("USER");
            saveLogin(user);
        }
    }

    private ResponseSpec requestErasure() {
        return client.post().uri("/api/v1/me/privacy/erasure").header("Authorization", "Bearer " + generateToken(ANU)).exchange();
    }

    private ResponseSpec login() {
        LoginRequest request = new LoginRequest();
        request.setEmail(ANU);
        request.setPassword(PASSWORD);
        return client.post().uri("/api/v1/public/auth/login").contentType(MediaType.APPLICATION_JSON).body(request).exchange();
    }

    private HttpResponse<String> receiptAsOwner() throws IOException, InterruptedException {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create(serverUrl + "/api/v1/admin/privacy/erasure/users/" + ANU))
                .header("Authorization", "Bearer " + generateToken(OWNER, "SUPER_USER")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    /** Each per-person PostgreSQL table ({@code @Entity}), and the column in it that names the person (W-337c1). */
    private Map<String, String> personTables() {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Entity.class));
        Map<String, String> found = new TreeMap<>();
        for (BeanDefinition candidate : scanner.findCandidateComponents("com.thiru.wealthlens")) {
            Class<?> type = classOf(candidate);
            Table table = type.getAnnotation(Table.class);
            if (table == null) {
                continue;
            }
            for (String personField : PERSON_FIELDS) {
                try {
                    Field field = type.getDeclaredField(personField);
                    Column column = field.getAnnotation(Column.class);
                    found.put(table.name(), column != null && !column.name().isEmpty() ? column.name() : personField);
                    break;
                } catch (NoSuchFieldException ignored) {
                    // try next candidate field
                }
            }
        }
        found.remove(KEPT);
        return found;
    }

    private static Class<?> classOf(BeanDefinition candidate) {
        try {
            return Class.forName(candidate.getBeanClassName());
        } catch (ClassNotFoundException missing) {
            throw new IllegalStateException(missing);
        }
    }

    /** Tables whose NOT NULL columns need a fixed seed row; each statement takes (id, email). */
    private static final Map<String, String> ROW_SEEDS = Map.of(
            "broker_import_starts", "INSERT INTO portfolio.broker_import_starts (id, email, broker_name, account_holder_id,"
                    + " starts_on) VALUES (?, ?, 'ZERODHA', 'Holder', DATE '2025-04-01')",
            "covered_periods", "INSERT INTO portfolio.covered_periods (id, email, account_holder_id, broker_name,"
                    + " covers_from, covers_to, period_source, file_name)"
                    + " VALUES (?, ?, 'Holder', 'ZERODHA', DATE '2025-04-01', DATE '2025-04-30', 'STATED', 'tradebook.xlsx')",
            "pending_trades", "INSERT INTO portfolio.pending_trades (id, email, status, reason_code, reason,"
                    + " source, trade_flow, stock_code, broker_name, account_holder_id, transaction_type, quantity, price,"
                    + " transaction_date, asset_request_json) VALUES (?, ?, 'PENDING', 'RESEMBLES_RECORDED', 'r', 'BY_HAND', 'V2',"
                    + " 'ACME', 'ZERODHA', 'Holder', 'BUY', 1, 1, DATE '2025-05-02', '{}')",
            "account_holders", "INSERT INTO portfolio.account_holders (id, email, name, own) VALUES (?, ?, 'Holder', false)",
            "holding_corrections", "INSERT INTO portfolio.holding_corrections (id, email,"
                    + " account_holder_id, stock_code, broker_name, from_date, quantity_before, quantity_after,"
                    + " realised_gain_before_json, realised_gain_after_json) VALUES (?, ?, 'Holder', 'ACME', 'ZERODHA',"
                    + " DATE '2025-05-02', 1, 2, '{}', '{}')",
            "trade_amendments", "INSERT INTO portfolio.trade_amendments (id, email, transaction_id, kind,"
                    + " before_json, after_json, reason) VALUES (?, ?, 'T-1', 'VOID', '{}', '{}', 'erasure test')",
            "security_movements", "INSERT INTO portfolio.security_movements (id, email, account_holder_id, direction,"
                    + " reason_code, quantity, movement_date) VALUES (?, ?, 'Holder', 'CREDIT', 'IPO_CREDIT', 1, DATE '2025-05-02')",
            "custody_transfers", "INSERT INTO portfolio.custody_transfers (id, email, account_holder_id, from_broker, to_broker,"
                    + " asset_type, stock_code, quantity, transfer_date) VALUES (?, ?, 'Holder', 'ZERODHA', 'UPSTOX', 'EQUITY',"
                    + " 'ACME', 1, DATE '2025-05-02')",
            "privacy_processing_log", "INSERT INTO identity.privacy_processing_log (id, principal, status) VALUES (?, ?, 200)");

    private void aRowInEveryCollectionFor(String email) {
        personTables().forEach((table, column) -> {
            if (tableCount(table, column, email) == 0) {
                if (table.equals("refresh_tokens")) {
                    refreshTokenRepository.save(new RefreshToken(UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                            UUID.randomUUID().toString(), email, List.of("FACTOR_PASSWORD"), Instant.now(),
                            Instant.now().plusSeconds(3600), null, null));
                } else if (table.equals("tax_draft_computations")) {
                    // the receipt index refuses a second null, as m1.6.1's unique index did (D-969)
                    new JdbcTemplate(postgresDataSource).update(
                            "INSERT INTO tax.tax_draft_computations (id, email, receipt) VALUES (?, ?, ?)",
                            UUID.randomUUID().toString(), email, UUID.randomUUID().toString());
                } else if (table.equals("applied_corporate_actions")) {
                    String caId = UUID.randomUUID().toString();
                    JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
                    jdbc.update("INSERT INTO portfolio.corporate_action (id, stock_code, type, asset_type, record_date, ex_date, priority)"
                            + " VALUES (?, 'ACME', 'STOCK_SPLIT', 'EQUITY', DATE '2025-05-01', DATE '2025-05-01', 1)", caId);
                    jdbc.update("INSERT INTO portfolio.applied_corporate_actions (id, corporate_action_id, email, stock_code, broker_name,"
                            + " applied_at) VALUES (?, ?, ?, 'ACME', 'ZERODHA', NOW())", UUID.randomUUID().toString(), caId, email);
                } else if (ROW_SEEDS.containsKey(table)) {
                    putOnFile("ACME", AssetType.EQUITY);
                    new JdbcTemplate(postgresDataSource).update(ROW_SEEDS.get(table), UUID.randomUUID().toString(), email);
                } else if (HOLDER_TABLES.contains(table)) {
                    // A row names its account holder by id (W-502a); the id need not be a registered holder's here
                    new JdbcTemplate(postgresDataSource).update("INSERT INTO " + qualified(table) + " (id, " + column
                            + ", account_holder_id) VALUES (?, ?, 'Holder')", UUID.randomUUID().toString(), email);
                } else {
                    new JdbcTemplate(postgresDataSource).update(
                            "INSERT INTO " + qualified(table) + " (id, " + column + ") VALUES (?, ?)",
                            UUID.randomUUID().toString(), email);
                }
            }
        });
    }

    private long tableCount(String table, String column, String email) {
        Long rows = new JdbcTemplate(postgresDataSource).queryForObject(
                "SELECT COUNT(*) FROM " + qualified(table) + " WHERE " + column + " = ?", Long.class, email);
        return rows != null ? rows : 0L;
    }

    private Map<String, Long> rowsOf(String email) {
        Map<String, Long> rows = new TreeMap<>();
        personTables().forEach((table, column) -> rows.put(table, tableCount(table, column, email)));
        return rows;
    }

    private void aBreachNoticeToBoth() {
        BreachNotice notice = new BreachNotice();
        notice.setId("notice-1");
        notice.setAffected(new ArrayList<>(List.of(ANU, BALA)));
        breachNoticeRepository.save(notice);
    }

    private AccountErasureRequest theRequest() {
        return accountErasureRequestRepository.findFirstByEmailOrderByRequestedAtDesc(ANU).orElse(null);
    }

    @Test
    void request_whenAsked_answers202WithTheHoldsEndAndTheContact() {
        // When / Then — 08:00 plus one calendar year
        requestErasure().expectStatus().isEqualTo(202).expectBody().jsonPath("$.email").isEqualTo(ANU)
                .jsonPath("$.requestedAt").isEqualTo("2027-06-10T08:00:00Z").jsonPath("$.erasedFrom").isEqualTo("2028-06-10T08:00:00Z")
                .jsonPath("$.contact").isEqualTo("privacy@example.com");
    }

    @Test
    void waiting_whenTwoAccountsAreHeldAndOneIsErased_listsTheOneStillWaiting() throws IOException, InterruptedException {
        // Given — Anu asks, Bala a day later
        requestErasure().expectStatus().isEqualTo(202);
        clock.set("2027-06-11T08:00:00Z");
        accountErasureService.request(BALA);

        // When
        JsonNode held = waitingAsOwner();
        clock.set(HOLD_ENDS);
        runner.run(accountErasure);
        JsonNode afterwards = waitingAsOwner();

        // Then — the longest waiting first; once Anu's year is over only Bala waits
        assertThat(held.findValuesAsString("email")).containsExactly(ANU, BALA);
        assertThat(held.findValuesAsString("erasedFrom")).containsExactly(HOLD_ENDS, "2028-06-11T08:00:00Z");
        assertThat(afterwards.findValuesAsString("email")).containsExactly(BALA);
    }

    private JsonNode waitingAsOwner() throws IOException, InterruptedException {
        HttpResponse<String> answer = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create(serverUrl + "/api/v1/admin/privacy/erasure"))
                .header("Authorization", "Bearer " + generateToken(OWNER, "SUPER_USER")).GET().build(), HttpResponse.BodyHandlers.ofString());
        return JsonMapper.builder().build().readTree(answer.body()).get("content");
    }

    /** W-873: the login is kept until the hold ends, so an admin still reads the person's holdings till then. */
    @Test
    void waiting_whenAnAdminReadsThePersonsHoldings_answersUntilTheAccountIsErased() {
        // Given
        requestErasure().expectStatus().isEqualTo(202);

        // When / Then
        client.get().uri("/api/v1/admin/portfolio/users/" + ANU + "/stocks").header("Authorization", "Bearer " + generateToken(OWNER, "SUPER_USER"))
                .exchange().expectStatus().isEqualTo(200);
    }

    @Test
    void request_whenAskedTwice_keepsTheFirstRequest() {
        // Given
        requestErasure().expectStatus().isEqualTo(202);
        clock.set("2027-06-11T08:00:00Z");

        // When — asked again a day later; Anu's token no longer works, and since W-358c1 no route asks for another user
        // (D-855 C3a), so the second request reaches the service directly
        AccountErasureReceipt again = accountErasureService.request(ANU);

        // Then — the first request's time stands
        assertThat(again.requestedAt()).isEqualTo(LocalDateTime.parse("2027-06-10T08:00:00"));

        assertThat(accountErasureRequestRepository.findAll().stream().filter(r -> ANU.equals(r.getEmail())).count()).isEqualTo(1);
    }

    @Test
    void receipt_whenNoErasureWasAsked_isRefusedWithItsReason() throws IOException, InterruptedException {
        // When
        HttpResponse<String> answer = receiptAsOwner();

        // Then
        assertThat(answer.statusCode()).isEqualTo(400);
        assertThat(JsonMapper.builder().build().readTree(answer.body()).at("/refusal/reason").asString()).isEqualTo("NO_ERASURE_REQUESTED");
    }

    @Test
    void request_whenHeld_refusesTheTokenTheLoginAndARegistrationAtOnce() {
        // Given
        login().expectStatus().isEqualTo(200);
        requestErasure().expectStatus().isEqualTo(202);
        RegistrationRequest again = new RegistrationRequest();
        again.setEmail(ANU);
        again.setPassword(PASSWORD);

        // When / Then — the token was issued before the request and has not expired
        client.post().uri("/api/v1/me/privacy/grievances").header("Authorization", "Bearer " + generateToken(ANU))
                .contentType(MediaType.APPLICATION_JSON).body("{\"text\": \"Where is my data?\"}").exchange()
                .expectStatus().isEqualTo(401);
        login().expectStatus().isEqualTo(401);
        client.post().uri("/api/v1/public/auth/register").contentType(MediaType.APPLICATION_JSON).body(again).exchange()
                .expectStatus().isEqualTo(400);
    }

    @Test
    void request_whenTheAccountHasATaxProfile_holdsItFromTheMomentOfTheRequest() {
        // Given
        TaxpayerProfile profile = new TaxpayerProfile();
        profile.setId(UUID.randomUUID().toString());
        profile.setNewlyCreated(true);
        profile.setEmail(ANU);
        taxpayerProfileRepository.save(profile);

        // When
        requestErasure().expectStatus().isEqualTo(202);

        // Then
        assertThat(taxpayerProfileRepository.findById(profile.getId()).orElseThrow().getErasureRequestedAt())
                .isEqualTo(LocalDateTime.parse("2027-06-10T08:00:00"));
    }

    @Test
    void erase_whenTheHoldHasNotPassed_erasesNothing() {
        // Given
        aRowInEveryCollectionFor(ANU);
        requestErasure().expectStatus().isEqualTo(202);
        Map<String, Long> beforeTheRun = rowsOf(ANU);
        clock.set("2028-06-10T07:59:59Z");

        // When
        runner.run(accountErasure);

        // Then — the request itself adds a processing-log row (W-237e), so the count is compared, not assumed to be one
        assertThat(rowsOf(ANU)).isEqualTo(beforeTheRun);
        assertThat(beforeTheRun).allSatisfy((collection, rows) -> assertThat(rows).as(collection).isPositive());
        assertThat(theRequest().getErasedAt()).isNull();
    }

    @Test
    void erase_whenTheHoldHasPassed_leavesNothingOfThePersonInAnyCollectionAndAllOfTheOthers()
            throws IOException, InterruptedException {
        // Given
        aRowInEveryCollectionFor(ANU);
        aRowInEveryCollectionFor(BALA);
        aBreachNoticeToBoth();
        requestErasure().expectStatus().isEqualTo(202);
        clock.set(HOLD_ENDS);

        // When
        runner.run(accountErasure);

        // Then
        assertThat(rowsOf(ANU)).allSatisfy((collection, rows) -> assertThat(rows).as(collection).isZero());
        assertThat(rowsOf(BALA)).allSatisfy((collection, rows) -> assertThat(rows).as(collection).isEqualTo(1));
        assertThat(breachNoticeRepository.findById("notice-1").orElseThrow().getAffected()).containsExactly(BALA);
        assertThat(theRequest().getErasedAt()).isEqualTo(LocalDateTime.parse("2028-06-10T08:00:00"));
        HttpResponse<String> receipt = receiptAsOwner();
        assertThat(receipt.statusCode()).isEqualTo(200);
        JsonNode body = JsonMapper.builder().build().readTree(receipt.body());
        assertThat(body.path("erasedFrom").asString()).isEqualTo("2028-06-10T08:00:00Z");
        assertThat(body.path("contact").asString()).isEqualTo("privacy@example.com");
    }

    /** Every table with the audit columns is read from the database, so a new one is covered without being listed here (W-689). */
    @Test
    void erase_whenThePersonWroteRowsThatStay_leavesTheirEmailOnNoneOfThem() {
        // Given — Bala's rows, a company event and an instrument, all written by Anu
        aRowInEveryCollectionFor(BALA);
        requestErasure().expectStatus().isEqualTo(202);
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        List<String> authored = jdbc.queryForList("SELECT format('%I.%I', table_schema, table_name) FROM information_schema.columns"
                + " WHERE column_name = 'created_by' ORDER BY 1", String.class);
        assertThat(authored).contains("portfolio.corporate_action", "portfolio.instruments", "identity.privacy_erasure_requests");
        authored.forEach(table -> jdbc.update("UPDATE " + table + " SET created_by = ?, updated_by = ?", ANU, ANU));
        clock.set(HOLD_ENDS);

        // When
        runner.run(accountErasure);

        // Then — the rows stay, without their author
        assertThat(theRequest().getErasedAt()).isNotNull();
        assertThat(authored).allSatisfy(table -> assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE created_by = ? OR updated_by = ?", Long.class, ANU, ANU)).as(table).isZero());
        assertThat(jdbc.queryForList("SELECT DISTINCT created_by FROM portfolio.corporate_action", String.class))
                .containsExactly("unknown");
        assertThat(rowsOf(BALA)).allSatisfy((collection, rows) -> assertThat(rows).as(collection).isEqualTo(1));
    }

    @Test
    void erase_whenRunAgain_changesNothing() {
        // Given
        aRowInEveryCollectionFor(ANU);
        aRowInEveryCollectionFor(BALA);
        requestErasure().expectStatus().isEqualTo(202);
        clock.set(HOLD_ENDS);
        runner.run(accountErasure);
        LocalDateTime erasedAt = theRequest().getErasedAt();
        clock.set("2028-06-11T08:00:00Z");

        // When
        runner.run(accountErasure);

        // Then
        assertThat(rowsOf(ANU)).allSatisfy((collection, rows) -> assertThat(rows).as(collection).isZero());
        assertThat(rowsOf(BALA)).allSatisfy((collection, rows) -> assertThat(rows).as(collection).isEqualTo(1));
        assertThat(theRequest().getErasedAt()).isEqualTo(erasedAt);
    }

    @Test
    void erase_whenAStepFails_leavesTheRequestOpenAndTheNextRunCompletesIt() {
        // Given
        aRowInEveryCollectionFor(ANU);
        requestErasure().expectStatus().isEqualTo(202);
        clock.set(HOLD_ENDS);
        failingHolder.failNext.set(true);

        // When
        assertThatIllegalStateException().isThrownBy(() -> runner.run(accountErasure)).withMessage("store unavailable");

        // Then — the login goes last, so it is still there, and the account is still held
        assertThat(theRequest().getErasedAt()).isNull();
        assertThat(storedLogin(ANU)).isNotNull();
        login().expectStatus().isEqualTo(401);

        // When — the next run
        clock.set("2028-06-11T08:00:00Z");
        runner.run(accountErasure);

        // Then
        assertThat(rowsOf(ANU)).allSatisfy((collection, rows) -> assertThat(rows).as(collection).isZero());
        assertThat(theRequest().getErasedAt()).isEqualTo(LocalDateTime.parse("2028-06-11T08:00:00"));
    }
}
