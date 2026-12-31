package com.thiru.wealthlens.integration.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.integration.MigrationDatabase;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * One schema per module (W-399, D-1190; W-694, D-1659): V25 and V81 moved each module's tables into a schema named after it, and a transaction still spans
 * them — the proof the backlog row asked for before the move.
 */
class SchemaPerModuleIntegrationTest extends AbstractIntegrationTest {

    private static final Map<String, Integer> BEFORE_V85 = Map.of("identity", 10, "portfolio", 32, "tax", 28, "wealthlens", 1);

    private static final Map<String, Integer> IN_THREE_SCHEMAS = Map.of("identity", 10, "portfolio", 30, "tax", 28, "wealthlens", 1);
    /** V87 added two tables to tax. */
    private static final Map<String, Integer> AT_V85 = Map.of("identity", 10, "portfolio", 30, "tax", 26, "wealthlens", 1);
    private static final Path UNDO_V85 = Path.of("docs/taxplanning-build/tools/undo_v85.sql");

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void schemas_whenTheAppStarts_holdEachModulesTablesAndWealthlensOnlyTheHistory() {
        // When
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);

        // Then — V81 brought 18 + 8 + 6 tables into portfolio. V85 removed two.
        assertThat(tablesBySchema(jdbc)).isEqualTo(IN_THREE_SCHEMAS);
        assertThat(jdbc.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema = 'wealthlens'", String.class))
                .containsExactly("flyway_schema_history");
    }

    /** The way back before a release that needs it: undo_v81.sql as the runbook runs it, then V81 again, all rolled back here. */
    @Test
    void undoOfV81_whenRunAndV81AppliedAgain_returnsEachTableToItsOldSchemaAndBack() throws IOException {
        // Given
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        String undoV85 = Files.readString(UNDO_V85);
        String v85 = new ClassPathResource("db/migration/portfolio/V85__drop_unused_tables_and_trade_status.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        String undo = Files.readString(Path.of("docs/taxplanning-build/tools/undo_v81.sql"));
        String v81 = new ClassPathResource("db/migration/V81__schemas_of_three_modules.sql").getContentAsString(StandardCharsets.UTF_8);

        // When / Then
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.execute(undoV85);
            assertThat(tablesBySchema(jdbc)).isEqualTo(BEFORE_V85);
            jdbc.execute(undo);
            assertThat(tablesBySchema(jdbc)).isEqualTo(Map.of("auth", 3, "portfolio", 18, "brokercharges", 8, "corporate", 6,
                    "shared", 7, "taxplanning", 28, "wealthlens", 1));
            assertThat(jdbc.queryForList("SELECT version FROM wealthlens.flyway_schema_history WHERE version::int IN (80, 81)", String.class))
                    .containsExactly("80");
            jdbc.execute(v81);
            assertThat(tablesBySchema(jdbc)).isEqualTo(BEFORE_V85);
            jdbc.execute(v85);
            assertThat(tablesBySchema(jdbc)).isEqualTo(IN_THREE_SCHEMAS);
        });
        assertThat(tablesBySchema(jdbc)).isEqualTo(IN_THREE_SCHEMAS);
    }

    @Test
    void undoOfV85_whenRun_returnsTheTablesAsV84LeftThem() throws SQLException, IOException {
        // Given
        MigrationDatabase database = MigrationDatabase.atVersion("undo_v85", "84");
        JdbcTemplate jdbc = database.jdbc();
        var originalColumns = columns(jdbc);
        var originalIndexes = indexes(jdbc);
        database.migrateTo("85");

        // When
        jdbc.execute(Files.readString(UNDO_V85));

        // Then
        assertThat(columns(jdbc)).isEqualTo(originalColumns);
        assertThat(indexes(jdbc)).isEqualTo(originalIndexes);
        assertThat(jdbc.queryForList("SELECT version FROM wealthlens.flyway_schema_history WHERE version IN ('84','85')", String.class))
                .containsExactly("84");
    }

    private static List<Map<String, Object>> columns(JdbcTemplate jdbc) {
        return jdbc.queryForList("""
                SELECT table_name, column_name, data_type, character_maximum_length, datetime_precision,
                       numeric_precision, numeric_scale, is_nullable, column_default
                FROM information_schema.columns
                WHERE table_schema = 'portfolio' AND table_name IN ('held_trades', 'lastly_performed_corporate_action', 'transactions')
                ORDER BY table_name, column_name
                """);
    }

    private static List<Map<String, Object>> indexes(JdbcTemplate jdbc) {
        return jdbc.queryForList("""
                SELECT tablename, indexname, indexdef FROM pg_indexes
                WHERE schemaname = 'portfolio' AND tablename IN ('held_trades', 'lastly_performed_corporate_action', 'transactions')
                ORDER BY tablename, indexname
                """);
    }

    @Test
    void v85_whenBothTradesAreRecorded_keepsThemAndDropsTheOldTablesAndStatus() throws SQLException {
        // Given
        MigrationDatabase database = MigrationDatabase.atVersion("recorded_trades", "84");
        JdbcTemplate jdbc = database.jdbc();
        jdbc.update("INSERT INTO portfolio.transactions (id, email, account_holder_id, status) VALUES"
                + " ('older', 'e', 'h', NULL), ('recorded', 'e', 'h', 'PROCESSED')");

        // When
        database.migrateTo("85");

        // Then
        assertThat(jdbc.queryForList("SELECT id FROM portfolio.transactions ORDER BY id", String.class)).containsExactly("older", "recorded");
        assertThat(tablesBySchema(jdbc)).isEqualTo(AT_V85);
        assertThat(columns(jdbc)).isNotEmpty().allSatisfy(column -> {
            assertThat(column.get("table_name")).isEqualTo("transactions");
            assertThat(column.get("column_name")).isNotEqualTo("status");
        });
    }

    @Test
    void v85_whenOneTradeIsTemporary_reportsOneAndChangesNothing() throws SQLException {
        // Given
        MigrationDatabase database = MigrationDatabase.atVersion("unrecorded_trades", "84");
        JdbcTemplate jdbc = database.jdbc();
        jdbc.update("INSERT INTO portfolio.transactions (id, email, account_holder_id, status) VALUES"
                + " ('older', 'e', 'h', NULL), ('recorded', 'e', 'h', 'PROCESSED'), ('waiting', 'e', 'h', 'TEMPORARY')");
        var originalColumns = columns(jdbc);
        var originalIndexes = indexes(jdbc);
        var trades = jdbc.queryForList("SELECT * FROM portfolio.transactions ORDER BY id");

        // When / Then
        assertThatThrownBy(() -> database.migrateTo("85")).isInstanceOf(FlywayException.class)
                .hasMessageContaining("Cannot drop portfolio.transactions.status: 1 unrecorded trades");
        assertThat(columns(jdbc)).isEqualTo(originalColumns);
        assertThat(indexes(jdbc)).isEqualTo(originalIndexes);
        assertThat(jdbc.queryForList("SELECT * FROM portfolio.transactions ORDER BY id")).isEqualTo(trades);
        assertThat(jdbc.queryForList("SELECT version FROM wealthlens.flyway_schema_history WHERE version = '85'")).isEmpty();
    }

    private static Map<String, Integer> tablesBySchema(JdbcTemplate jdbc) {
        Map<String, Integer> tables = new TreeMap<>();
        jdbc.query("SELECT table_schema, count(*) AS tables FROM information_schema.tables"
                        + " WHERE table_schema NOT IN ('pg_catalog', 'information_schema') AND table_type = 'BASE TABLE'"
                        + " GROUP BY table_schema",
                row -> {
                    tables.put(row.getString("table_schema"), row.getInt("tables"));
                });
        return tables;
    }

    @Test
    void transaction_whenItWritesTwoModulesSchemasAndFails_leavesNeither() {
        // Given
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        // When — a write to portfolio and one to tax.planning, then a failure, all in one transaction
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO portfolio.instruments (stock_code, asset_type) VALUES ('ACME', 'FD')");
            jdbc.update("INSERT INTO portfolio.instrument_aliases (id, kind, value, stock_code) VALUES ('a1', 'ISIN', 'INE000A01011', 'ACME')");
            jdbc.update("INSERT INTO tax.tax_gazette_cursor (id, year, last_number) VALUES ('c1', 2026, 1)");
            throw new IllegalStateException("fails after both writes");
        })).hasMessage("fails after both writes");

        // Then — neither write was kept
        assertThat(jdbc.queryForObject("SELECT count(*) FROM portfolio.instrument_aliases", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tax.tax_gazette_cursor", Integer.class)).isZero();
    }
}
