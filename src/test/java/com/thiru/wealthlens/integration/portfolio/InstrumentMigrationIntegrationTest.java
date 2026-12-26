package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * V75, V78, V79 and V84 over a database of its own with rows written before them (W-650), by hand: ACME has two EQUITY trades and one
 * MUTUAL_FUND, so EQUITY, named as its latest trade names it, its kind left to the owner; FUND's type settles its kind; TRUST is a registered
 * REIT; NCD's facts and day become its own; ONLYVALUE has no record, so nothing but its code; a deposit goes on file, a property does not.
 */
class InstrumentMigrationIntegrationTest extends AbstractIntegrationTest {

    private static final String DATABASE = "instrument_migration";

    private static DriverManagerDataSource newDatabase() throws SQLException {
        try (Connection admin = DriverManager.getConnection(POSTGRES_CONTAINER.getJdbcUrl(), POSTGRES_CONTAINER.getUsername(),
                POSTGRES_CONTAINER.getPassword()); Statement statement = admin.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + DATABASE);
            statement.execute("CREATE DATABASE " + DATABASE);
        }
        return new DriverManagerDataSource(POSTGRES_CONTAINER.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + DATABASE + "$1"),
                POSTGRES_CONTAINER.getUsername(), POSTGRES_CONTAINER.getPassword());
    }

    private static void migrate(DriverManagerDataSource dataSource, String target) {
        Flyway.configure().dataSource(dataSource).defaultSchema("wealthlens").createSchemas(false).locations("classpath:db/migration")
                .target(target).load().migrate();
    }

    private static void written(JdbcTemplate jdbc) {
        jdbc.update("INSERT INTO portfolio.transactions (id, email, account_holder_id, stock_code, stock_name, asset_type, isin, transaction_date) VALUES"
                + " ('t1', 'e', 'h', 'ACME', 'Acme Old', 'EQUITY', 'INE000A01010', DATE '2023-01-02'), ('t2', 'e', 'h', 'ACME', 'Acme New', 'EQUITY', 'INE000A01010', DATE '2025-01-02'),"
                + " ('t3', 'e', 'h', 'ACME', 'Acme Fund', 'MUTUAL_FUND', 'INE000A01010', DATE '2024-01-02'),"
                + " ('t4', 'e', 'h', 'FUND', 'A Fund', 'MUTUAL_FUND', 'INE000A01010', DATE '2024-01-02'), ('t5', 'e', 'h', 'TRUST', 'A Trust', 'EQUITY', 'INE000A01010', DATE '2024-01-02'),"
                + " ('t6', 'e', 'h', 'NCD', 'A Bond', 'BOND', 'INE000A01010', DATE '2024-01-02'), ('t7', 'e', 'h', 'MYFD', 'A Deposit', 'FD', NULL, DATE '2024-01-02')");
        jdbc.update("INSERT INTO portfolio.trade_outcomes (id, email, account_holder_id, stock_code, asset_type, sell_date)"
                + " VALUES ('o1', 'e', 'h', 'a plot', 'LAND_OR_BUILDING', DATE '2024-01-02')");
        jdbc.update("INSERT INTO portfolio.instrument_valuations (id, stock_code, valued_on, basis)"
                + " VALUES ('v1', 'ONLYVALUE', DATE '2018-01-31', 'NOT_LISTED')");
        jdbc.update("INSERT INTO portfolio.instrument_business_trusts (id, stock_code, kind) VALUES ('b1', 'TRUST', 'REIT')");
        jdbc.update("INSERT INTO portfolio.instrument_bond_facts (id, stock_code, listed, market_linked) VALUES ('f1', 'NCD', TRUE, FALSE)");
        jdbc.update("INSERT INTO portfolio.instrument_maturities (id, stock_code, matures_on) VALUES ('m1', 'NCD', DATE '2032-02-28')");
    }

    @Test
    void migrate_whenRecordsNameStocks_fillsTheInstrumentsAndLinksOnlyRecordsOfTheirType() throws SQLException {
        // Given
        DriverManagerDataSource dataSource = newDatabase();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE SCHEMA wealthlens");
        migrate(dataSource, "74");
        written(jdbc);

        // When / Then — the trade typed wrongly stops V79, which then runs once it is corrected
        assertThatThrownBy(() -> migrate(dataSource, "79")).isInstanceOf(FlywayException.class)
                .hasMessageContaining("(ACME, MUTUAL_FUND) is not present in table \"instruments\"");
        jdbc.update("UPDATE portfolio.transactions SET asset_type = 'EQUITY' WHERE id = 't3'");
        migrate(dataSource, "79");

        List<String> instruments = jdbc.queryForList("SELECT concat_ws('|', stock_code, coalesce(name, '-'), coalesce(asset_type, '-'),"
                + " coalesce(kind, '-'), listed, market_linked, matures_on) FROM portfolio.instruments ORDER BY stock_code", String.class);
        assertThat(instruments).containsExactly("ACME|Acme New|EQUITY|-", "FUND|A Fund|MUTUAL_FUND|MUTUAL_FUND", "MYFD|A Deposit|FD|-",
                "NCD|A Bond|BOND|BOND|t|f|2032-02-28", "ONLYVALUE|-|-|-", "TRUST|A Trust|EQUITY|REIT");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM portfolio.instruments WHERE confirmed_at IS NOT NULL", Integer.class)).isZero();

        // When / Then — V84 stops while a stock has no kind and changes nothing, then runs once each has one; the deposit needs none (W-782)
        assertThatThrownBy(() -> migrate(dataSource, "84")).isInstanceOf(FlywayException.class).hasMessageContaining("V84__");
        jdbc.update("UPDATE portfolio.instruments SET asset_type = 'EQUITY', kind = 'COMPANY_SHARE' WHERE stock_code IN ('ACME', 'ONLYVALUE')");
        migrate(dataSource, "84");
        assertThat(jdbc.queryForList("SELECT stock_code FROM portfolio.instruments WHERE kind IS NULL", String.class)).containsExactly("MYFD");
    }
}
