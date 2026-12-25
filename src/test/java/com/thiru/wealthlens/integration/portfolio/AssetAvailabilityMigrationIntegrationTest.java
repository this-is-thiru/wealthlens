package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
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
    private static final String V64_USER = "migration-v64@example.com";

    @Test
    void v64Fill_whenRunTwice_fillsOnlyDemergedAndConvertedLotsFromTheirCreditDate() throws IOException {
        // Given — one lot per action type and edge case, all with available_from null unless stated
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        String holderId = ownHolderId(V64_USER);
        seedTransaction(jdbc, holderId, "plain-buy", "BUY", null, "2025-01-10");
        seedTransaction(jdbc, holderId, "demerger-credit", "BUY", "DEMERGER", "2025-02-03");
        seedTransaction(jdbc, holderId, "merger-credit", "BUY", "MERGER", "2025-03-03");
        seedTransaction(jdbc, holderId, "sell-conv", "SELL", "MERGER", "2025-04-03");
        seedTransaction(jdbc, holderId, "bonus-credit", "BUY", "BONUS", "2025-05-03");
        seedLot(jdbc, holderId, "dem-lot", "[\"demerger-credit\"]", null);
        seedLot(jdbc, holderId, "merger-lot", "[\"merger-credit\"]", null);
        seedLot(jdbc, holderId, "already", "[\"demerger-credit\"]", "2024-05-05");
        seedLot(jdbc, holderId, "second-only", "[\"plain-buy\",\"merger-credit\"]", null);
        seedLot(jdbc, holderId, "sell-only", "[\"sell-conv\"]", null);
        seedLot(jdbc, holderId, "bonus-only", "[\"bonus-credit\"]", null);
        seedLot(jdbc, holderId, "plain", "[\"plain-buy\"]", null);
        seedLot(jdbc, holderId, "no-buy-ids", null, null);
        String update = dataStatementOfV64();

        // When — run V64's fill twice
        jdbc.execute(update);
        jdbc.execute(update);

        // Then — only unset demerged/converted lots got their credit transaction's date
        assertThat(availableFromOf(jdbc, "dem-lot")).isEqualTo("2025-02-03");
        assertThat(availableFromOf(jdbc, "merger-lot")).isEqualTo("2025-03-03");
        assertThat(availableFromOf(jdbc, "already")).isEqualTo("2024-05-05");
        assertThat(availableFromOf(jdbc, "second-only")).isNull();
        assertThat(availableFromOf(jdbc, "sell-only")).isNull();
        assertThat(availableFromOf(jdbc, "bonus-only")).isNull();
        assertThat(availableFromOf(jdbc, "plain")).isNull();
        assertThat(availableFromOf(jdbc, "no-buy-ids")).isNull();
        Integer columns = jdbc.queryForObject("SELECT count(*) FROM information_schema.columns"
                + " WHERE table_schema = 'portfolio' AND table_name = 'custody_transfer_lots'"
                + " AND column_name IN ('source_available_from', 'source_allocated_buy_charges',"
                + " 'source_allocated_buy_misc_charges')", Integer.class);
        assertThat(columns).isEqualTo(3);
    }

    private static void seedTransaction(JdbcTemplate jdbc, String holderId, String id, String type, String action,
                                        String date) {
        jdbc.update("INSERT INTO portfolio.transactions (id, email, account_holder_id, stock_code, transaction_type,"
                        + " corporate_action, transaction_date) VALUES (?, ?, ?, 'ACME', ?, ?, CAST(? AS date))",
                id, V64_USER, holderId, type, action, date);
    }

    private static void seedLot(JdbcTemplate jdbc, String holderId, String id, String buyIds, String availableFrom) {
        jdbc.update("INSERT INTO portfolio.assets (id, email, account_holder_id, stock_code, quantity, price,"
                        + " transaction_date, buy_transaction_ids_json, available_from) VALUES (?, ?, ?, 'ACME', 10, 100,"
                        + " CAST(? AS date), ?, CAST(? AS date))",
                id, V64_USER, holderId, "2024-01-01", buyIds, availableFrom);
    }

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
        return dataStatementOf("V62__asset_available_from.sql");
    }

    private static String dataStatementOfV64() throws IOException {
        return dataStatementOf("V64__custody_transfer_source_facts.sql");
    }

    private static String dataStatementOf(String file) throws IOException {
        String full = new ClassPathResource("db/migration/portfolio/" + file)
                .getContentAsString(StandardCharsets.UTF_8);
        int start = full.indexOf("UPDATE portfolio.assets");
        assertThat(start).isGreaterThan(0);
        return full.substring(start);
    }
}
