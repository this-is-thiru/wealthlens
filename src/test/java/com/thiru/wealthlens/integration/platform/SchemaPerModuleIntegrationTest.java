package com.thiru.wealthlens.integration.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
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

    private static final Map<String, Integer> IN_THREE_SCHEMAS = Map.of("identity", 10, "portfolio", 32, "tax", 26, "wealthlens", 1);

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void schemas_whenTheAppStarts_holdEachModulesTablesAndWealthlensOnlyTheHistory() {
        // When
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);

        // Then — V25's six schemas in three (W-694): identity is auth's 3 and shared's 7, portfolio its own 18 with brokercharges' 8
        // and corporate's 6, tax taxplanning's 26
        assertThat(tablesBySchema(jdbc)).isEqualTo(IN_THREE_SCHEMAS);
        assertThat(jdbc.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema = 'wealthlens'", String.class))
                .containsExactly("flyway_schema_history");
    }

    /** The way back before a release that needs it: undo_v81.sql as the runbook runs it, then V81 again, all rolled back here. */
    @Test
    void undoOfV81_whenRunAndV81AppliedAgain_returnsEachTableToItsOldSchemaAndBack() throws IOException {
        // Given
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        String undo = Files.readString(Path.of("docs/taxplanning-build/tools/undo_v81.sql"));
        String v81 = new ClassPathResource("db/migration/V81__schemas_of_three_modules.sql").getContentAsString(StandardCharsets.UTF_8);

        // When / Then
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.execute(undo);
            assertThat(tablesBySchema(jdbc)).isEqualTo(Map.of("auth", 3, "portfolio", 18, "brokercharges", 8, "corporate", 6,
                    "shared", 7, "taxplanning", 26, "wealthlens", 1));
            assertThat(jdbc.queryForList("SELECT version FROM wealthlens.flyway_schema_history WHERE version::int IN (80, 81)", String.class))
                    .containsExactly("80");
            jdbc.execute(v81);
            assertThat(tablesBySchema(jdbc)).isEqualTo(IN_THREE_SCHEMAS);
        });
        assertThat(tablesBySchema(jdbc)).isEqualTo(IN_THREE_SCHEMAS);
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
