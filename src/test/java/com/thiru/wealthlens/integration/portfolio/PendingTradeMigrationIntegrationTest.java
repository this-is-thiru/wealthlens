package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.integration.MigrationDatabase;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Proves V48's data migration from {@code portfolio.held_trades} and {@code portfolio.transactions} ({@code status = TEMPORARY})
 * into {@code portfolio.pending_trades}, and proves a second run is idempotent (W-540b1, R15).
 */
class PendingTradeMigrationIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "migration-v48@example.com";

    @Test
    void v48DataStep_whenRunTwice_migratesHeldAndTemporaryRowsIdempotently() throws IOException, SQLException {
        // Given — legacy rows in held_trades (HELD, WAITING, SAME_TRADE) and transactions (TEMPORARY + PROCESSED)
        MigrationDatabase database = MigrationDatabase.atVersion("pending_trade_migration", "47");
        JdbcTemplate jdbc = database.jdbc();
        String holderId = "self";
        jdbc.update("INSERT INTO portfolio.held_trades (id, email, status, source, trade_flow, reason, resembles_id,"
                + " idempotency_key, stock_code, broker_name, account_holder_id, transaction_type, quantity, price,"
                + " transaction_date, asset_request_json) VALUES"
                + " ('h-held', ?, 'HELD', 'BROKER_IMPORT', 'V2', 'resembles', 'tx-1', 'broker-trade:k1', 'INFY', 'ZERODHA', ?,"
                + " 'BUY', 2, 1500, DATE '2025-05-01', '{\"assetType\":\"EQUITY\"}'),"
                + " ('h-wait', ?, 'WAITING', 'BROKER_IMPORT', 'V2', 'waits', NULL, 'broker-trade:k2', 'INFY', 'ZERODHA', ?,"
                + " 'SELL', 1, 1550, DATE '2025-05-02', '{\"assetType\":\"EQUITY\"}'),"
                + " ('h-same', ?, 'SAME_TRADE', 'BY_HAND', 'V2', 'resembles', 'tx-2', 'upload-trade:k3', 'TCS', 'ZERODHA', ?,"
                + " 'BUY', 1, 3500, DATE '2025-05-03', '{\"assetType\":\"EQUITY\"}')",
                USER, holderId, USER, holderId, USER, holderId);
        jdbc.update("INSERT INTO portfolio.transactions (id, email, status, stock_code, asset_type, isin, broker_name,"
                + " account_holder_id, transaction_type, quantity, price, transaction_date, trade_flow, asset_request_json) VALUES"
                + " ('t-temp', ?, 'TEMPORARY', 'RELIANCE', 'EQUITY', ?, 'ZERODHA', ?, 'BUY', 5, 2500, DATE '2025-05-04', 'V2', '{}'),"
                + " ('t-real', ?, 'PROCESSED', 'RELIANCE', 'EQUITY', ?, 'ZERODHA', ?, 'BUY', 3, 2400, DATE '2025-05-01', 'V2', NULL)",
                USER, isinFor("RELIANCE"), holderId, USER, isinFor("RELIANCE"), holderId);

        String migrationSql = dataStatementsOfV48();

        // When — Flyway runs the data step once, then repeat it.
        database.migrateTo("48");
        jdbc.execute(migrationSql);

        // Then
        assertThat(jdbc.queryForList("SELECT id, status, reason_code, resembles_id, resolution FROM portfolio.pending_trades ORDER BY id"))
                .extracting(row -> row.get("id"), row -> row.get("status"), row -> row.get("reason_code"),
                        row -> row.get("resembles_id"), row -> row.get("resolution"))
                .containsExactly(tuple("h-held", "PENDING", "RESEMBLES_RECORDED", "tx-1", null),
                        tuple("h-same", "SAME_TRADE", "RESEMBLES_RECORDED", "tx-2", "SAME_TRADE"),
                        tuple("h-wait", "PENDING", "WAITING_BEHIND", null, null),
                        tuple("t-temp", "PENDING", "AWAITING_CORPORATE_ACTION", null, null));
        Long tempLeft = jdbc.queryForObject("SELECT COUNT(*) FROM portfolio.transactions WHERE status = 'TEMPORARY'", Long.class);
        Long realLeft = jdbc.queryForObject("SELECT COUNT(*) FROM portfolio.transactions WHERE id = 't-real'", Long.class);
        Long legacyHeldLeft = jdbc.queryForObject("SELECT COUNT(*) FROM portfolio.held_trades WHERE email = ?", Long.class, USER);
        assertThat(tempLeft).isZero();
        assertThat(realLeft).isEqualTo(1L);
        assertThat(legacyHeldLeft).isEqualTo(3L);
    }

    private static String dataStatementsOfV48() throws IOException {
        String full = new ClassPathResource("db/migration/portfolio/V48__pending_trades.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        int start = full.indexOf("INSERT INTO portfolio.pending_trades");
        assertThat(start).isGreaterThan(0);
        return full.substring(start);
    }
}
