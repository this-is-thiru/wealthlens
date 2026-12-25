package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionLegRepository;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Verifies W-540c2: announcement/window facts, typed legs persistence and API read-back, legacy-to-leg derivation,
 * malformed leg/window refusal, and V50 backfill idempotency.
 */
class CorporateActionFactsAndLegsIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "ca-admin@example.com";
    private static final String USER = "ca-reader@example.com";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private CorporateActionLegRepository corporateActionLegRepository;

    @Test
    void addCorporateAction_whenFactsAndExplicitLegsAreGiven_persistsAndAnswersThemOnGet() throws Exception {
        // Given — a buyback with announcement date and tender window (BAJAJ pattern)
        String adminToken = generateToken(ADMIN, "SUPER_USER");
        String body = """
                {
                  "stockCode": "BAJAJ-AUTO",
                  "stockName": "Bajaj Auto Ltd",
                  "type": "BUYBACK",
                  "assetType": "EQUITY",
                  "recordDate": "2024-02-29",
                  "exDate": "2024-02-29",
                  "announcementDate": "2024-01-08",
                  "windowOpens": "2024-03-06",
                  "windowCloses": "2024-03-13",
                  "windowSettles": "2024-03-20",
                  "actionPrice": "10000",
                  "priority": 1,
                  "legs": [
                    { "kind": "CASH_PER_UNIT", "cashPerUnit": 10000 }
                  ]
                }
                """;

        // When
        HttpResponse<String> post = send("POST", "/api/v1/admin/corporate-actions", adminToken, body);
        assertThat(post.statusCode()).as(post.body()).isEqualTo(200);
        String id = corporateActionRepository.findAll().getFirst().getId();
        HttpResponse<String> get = send("GET", "/api/v1/me/corporate-actions/" + id, generateToken(USER), null);

        // Then
        assertThat(get.statusCode()).isEqualTo(200);
        JsonNode root = JSON.readTree(get.body());
        assertThat(root.get("announcementDate").asString()).isEqualTo("2024-01-08");
        assertThat(root.get("windowOpens").asString()).isEqualTo("2024-03-06");
        assertThat(root.get("windowCloses").asString()).isEqualTo("2024-03-13");
        assertThat(root.get("windowSettles").asString()).isEqualTo("2024-03-20");
        assertThat(root.get("legs").size()).isEqualTo(1);
        assertThat(root.get("legs").get(0).get("kind").asString()).isEqualTo("CASH_PER_UNIT");
        assertThat(root.get("legs").get(0).get("cashPerUnit").asDouble()).isEqualTo(10000.0);
    }

    @Test
    void addCorporateAction_whenLegacySplitOmitsLegs_derivesAndStoresCanonicalLeg() throws Exception {
        // Given
        String adminToken = generateToken(ADMIN, "SUPER_USER");
        String body = """
                {
                  "stockCode": "SPLITX",
                  "stockName": "Split X Ltd",
                  "type": "STOCK_SPLIT",
                  "assetType": "EQUITY",
                  "recordDate": "2025-05-10",
                  "exDate": "2025-05-10",
                  "ratio": "2:1",
                  "priority": 1
                }
                """;

        // When
        HttpResponse<String> post = send("POST", "/api/v1/admin/corporate-actions", adminToken, body);

        // Then
        assertThat(post.statusCode()).as(post.body()).isEqualTo(200);
        String id = corporateActionRepository.findAll().getFirst().getId();
        List<CorporateActionLegEntity> legs = corporateActionLegRepository.findByCorporateActionIdOrderByLegIndexAsc(id);
        assertThat(legs).singleElement().satisfies(leg -> {
            assertThat(leg.getKind()).isEqualTo(CorporateActionLegKind.TO_INSTRUMENT);
            assertThat(leg.getTargetStockCode()).isEqualTo("SPLITX");
            assertThat(leg.getRatio()).isEqualTo("2:1");
            assertThat(leg.getCostSharePercent()).isEqualByComparingTo("100");
        });
    }

    @Test
    void addCorporateAction_whenWindowIsInverted_answers400AndWritesNothing() throws Exception {
        // Given
        String adminToken = generateToken(ADMIN, "SUPER_USER");
        String body = """
                {
                  "stockCode": "BADWIN",
                  "stockName": "Bad Window Ltd",
                  "type": "BUYBACK",
                  "assetType": "EQUITY",
                  "recordDate": "2024-02-29",
                  "exDate": "2024-02-29",
                  "windowOpens": "2024-03-20",
                  "windowCloses": "2024-03-13",
                  "priority": 1
                }
                """;

        // When
        HttpResponse<String> post = send("POST", "/api/v1/admin/corporate-actions", adminToken, body);

        // Then
        assertThat(post.statusCode()).isEqualTo(400);
        assertThat(corporateActionRepository.findAll()).isEmpty();
        assertThat(corporateActionLegRepository.findAll()).isEmpty();
    }

    @Test
    void addCorporateAction_whenBuybackOmitsItsWindow_answers400AndWritesNothing() throws Exception {
        // Given
        String adminToken = generateToken(ADMIN, "SUPER_USER");
        String body = """
                {
                  "stockCode": "BAJAJ-AUTO",
                  "stockName": "Bajaj Auto Ltd",
                  "type": "BUYBACK",
                  "assetType": "EQUITY",
                  "recordDate": "2024-02-29",
                  "actionPrice": "10000"
                }
                """;

        // When
        HttpResponse<String> post = send("POST", "/api/v1/admin/corporate-actions", adminToken, body);

        // Then
        assertThat(post.statusCode()).isEqualTo(400);
        assertThat(JSON.readTree(post.body()).path("detail").asString()).contains("windowOpens");
        assertThat(corporateActionRepository.findAll()).isEmpty();
    }

    @Test
    void v50Backfill_whenRunTwice_migratesExistingActionsIdempotently() throws IOException {
        // Given — raw SQL corporate actions inserted without legs (simulating pre-V50 rows)
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        jdbc.update("INSERT INTO portfolio.corporate_action (id, stock_code, stock_name, type, asset_type, record_date, ex_date, ratio, priority)"
                + " VALUES ('ca-split', 'OLDCO', 'Old Co', 'STOCK_SPLIT', 'EQUITY', DATE '2024-06-01', DATE '2024-06-01', '5:1', 1)");
        jdbc.update("INSERT INTO portfolio.corporate_action (id, stock_code, stock_name, type, asset_type, record_date, ex_date,"
                + " demerger_ratio, demerger_price_ratio, main_stock_code, main_stock_name, priority)"
                + " VALUES ('ca-demerge', 'PARCO', 'Parent Co', 'DEMERGER', 'EQUITY', DATE '2025-01-06', DATE '2025-01-06',"
                + " '1:10', '86.49:13.51', 'PARCO', 'Parent Co', 1)");
        jdbc.update("INSERT INTO portfolio.corporate_action_demerger_stocks (corporate_action_id, stock_code, stock_name, isin)"
                + " VALUES ('ca-demerge', 'CHILDCO', 'Child Co', 'INE000D01011')");
        String backfillSql = backfillSqlOfV50();

        // When — run V50's backfill twice
        jdbc.execute(backfillSql);
        jdbc.execute(backfillSql);

        // Then — 1 leg for split + 2 legs for demerger = 3 rows, zero duplicates
        assertThat(corporateActionLegRepository.findByCorporateActionIdOrderByLegIndexAsc("ca-split")).hasSize(1);
        List<CorporateActionLegEntity> demergerLegs = corporateActionLegRepository.findByCorporateActionIdOrderByLegIndexAsc("ca-demerge");
        assertThat(demergerLegs).hasSize(2);
        assertThat(demergerLegs.get(0).getTargetStockCode()).isEqualTo("PARCO");
        assertThat(demergerLegs.get(0).getCostSharePercent()).isEqualByComparingTo("86.49");
        assertThat(demergerLegs.get(1).getTargetStockCode()).isEqualTo("CHILDCO");
        assertThat(demergerLegs.get(1).getCostSharePercent()).isEqualByComparingTo("13.51");
    }

    private static HttpResponse<String> send(String method, String path, String token, String body)
            throws IOException, InterruptedException {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(serverUrl + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json");
        req.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return HttpClient.newHttpClient().send(req.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String backfillSqlOfV50() throws IOException {
        String full = new ClassPathResource("db/migration/corporate/V50__corporate_action_facts_and_legs.sql")
                .getContentAsString(StandardCharsets.UTF_8).replace("corporate.", "portfolio."); // the schema V81 moved it to
        int start = full.indexOf("-- BACKFILL_START");
        assertThat(start).isPositive();
        return full.substring(start);
    }
}
