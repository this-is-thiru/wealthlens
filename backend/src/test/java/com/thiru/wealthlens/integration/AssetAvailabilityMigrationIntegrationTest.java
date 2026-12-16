package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

/** V62 backfills a movement lot's available date from its movement (W-574). */
class AssetAvailabilityMigrationIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "migration-v62@example.com";

    @Test
    void v62Backfill_whenRunTwice_fillsOnlyMovementLotsWithTheirMovementDate() throws IOException {
        // Given — one lot per movement reason, plus a plain buy lot, all with available_from null
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        String holderId = ownHolderId(USER);
        for (String[] row : List.of(new String[] {"ipo", "m-ipo", "IPO_CREDIT", "2025-01-05"},
                new String[] {"esop", "m-esop", "ESOP_CREDIT", "2025-02-02"},
                new String[] {"gift", "m-gift", "GIFT", "2025-03-03"})) {
            jdbc.update("INSERT INTO portfolio.security_movements (id, email, account_holder_id, direction, reason_code,"
                            + " quantity, movement_date, charges, voided) VALUES (?, ?, ?, 'CREDIT', ?, 10, CAST(? AS date), 0, false)",
                    row[1], USER, holderId, row[2], row[3]);
            jdbc.update("INSERT INTO portfolio.assets (id, email, account_holder_id, stock_code, quantity, price,"
                            + " transaction_date, buy_transaction_ids_json) VALUES (?, ?, ?, 'ACME', 10, 100, DATE '2024-01-01', ?)",
                    row[0], USER, holderId, "[\"" + row[1] + "\"]");
        }
        jdbc.update("INSERT INTO portfolio.assets (id, email, account_holder_id, stock_code, quantity, price,"
                + " transaction_date, buy_transaction_ids_json) VALUES ('buy', ?, ?, 'ACME', 10, 100, DATE '2024-01-01',"
                + " '[\"buy-txn\"]')", USER, holderId);
        String update = dataStatementOfV62();

        // When — run V62's data step twice
        jdbc.execute(update);
        jdbc.execute(update);

        // Then — each movement lot carries its movement date; the plain buy lot stays null
        assertThat(availableFromOf(jdbc, "ipo")).isEqualTo("2025-01-05");
        assertThat(availableFromOf(jdbc, "esop")).isEqualTo("2025-02-02");
        assertThat(availableFromOf(jdbc, "gift")).isEqualTo("2025-03-03");
        Long nulls = jdbc.queryForObject("SELECT count(*) FROM portfolio.assets WHERE email = ? AND available_from IS NULL",
                Long.class, USER);
        assertThat(nulls).isEqualTo(1L);
        Map<String, Object> buy = jdbc.queryForMap("SELECT available_from FROM portfolio.assets WHERE id = 'buy'");
        assertThat(buy.get("available_from")).isNull();
    }

    private static String availableFromOf(JdbcTemplate jdbc, String id) {
        return jdbc.queryForObject("SELECT available_from::text FROM portfolio.assets WHERE id = ?", String.class, id);
    }

    private static String dataStatementOfV62() throws IOException {
        String full = new ClassPathResource("db/migration/portfolio/V62__asset_available_from.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        int start = full.indexOf("UPDATE portfolio.assets");
        assertThat(start).isGreaterThan(0);
        return full.substring(start);
    }
}
