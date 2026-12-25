package com.thiru.wealthlens.integration.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * One schema per module (W-399, D-1190): V25 moved each module's tables into a schema named after it, and a transaction still spans
 * them — the proof the backlog row asked for before the move.
 */
class SchemaPerModuleIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void schemas_whenTheAppStarts_holdEachModulesTablesAndWealthlensOnlyTheHistory() {
        // When
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        Map<String, Integer> tablesBySchema = new TreeMap<>();
        jdbc.query("SELECT table_schema, count(*) AS tables FROM information_schema.tables"
                        + " WHERE table_schema NOT IN ('pg_catalog', 'information_schema') AND table_type = 'BASE TABLE'"
                        + " GROUP BY table_schema",
                row -> {
                    tablesBySchema.put(row.getString("table_schema"), row.getInt("tables"));
                });

        // Then — the CREATE TABLEs of each module's migration folder, less V23's two dropped tables (plans/W-399.md (tag docs-history-m6) §1) and V78's three; portfolio's
        // tenth is V35's account_holders (W-502a), eleventh is V48's pending_trades (W-540b1), twelfth is V51's holding_corrections
        // (W-540d2b), thirteenth is V55's trade_amendments (W-540k), fifteenth and sixteenth are V60's custody_transfers and
        // custody_transfer_lots (W-525a); corporate's fourth is V49's applied_corporate_actions (W-540c1), fifth is V50's
        // corporate_action_legs (W-540c2), sixth is V59's staged_corporate_actions (W-540q1); portfolio's last is V75's
        // instruments (W-650b)
        assertThat(tablesBySchema).isEqualTo(Map.of("auth", 3, "portfolio", 18, "brokercharges", 8, "corporate", 6, "shared", 7,
                "taxplanning", 26, "wealthlens", 1));
        assertThat(jdbc.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema = 'wealthlens'", String.class))
                .containsExactly("flyway_schema_history");
    }

    @Test
    void transaction_whenItWritesTwoModulesSchemasAndFails_leavesNeither() {
        // Given
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        // When — a write to portfolio and one to tax.planning, then a failure, all in one transaction
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO portfolio.instruments (stock_code) VALUES ('ACME')");
            jdbc.update("INSERT INTO portfolio.instrument_aliases (id, kind, value, stock_code) VALUES ('a1', 'ISIN', 'INE000A01011', 'ACME')");
            jdbc.update("INSERT INTO taxplanning.tax_gazette_cursor (id, year, last_number) VALUES ('c1', 2026, 1)");
            throw new IllegalStateException("fails after both writes");
        })).hasMessage("fails after both writes");

        // Then — neither write was kept
        assertThat(jdbc.queryForObject("SELECT count(*) FROM portfolio.instrument_aliases", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM taxplanning.tax_gazette_cursor", Integer.class)).isZero();
    }
}
