package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * V35 – V37 on a database holding the typed holders W-502a replaces (D-1273): rows are written at V34, then migrated. Expected
 * values are the fixture's own, by hand: login A wrote "Self", "self ", none, "" and "Ravi" twice, "ravi  ", "RAVI"; login C
 * has a profile holding the portfolio and no trade.
 */
class AccountHolderBackfillIntegrationTest extends AbstractIntegrationTest {

    private static final String DATABASE = "w502_backfill";
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrateWrittenHolders() throws SQLException {
        try (Connection admin = DriverManager.getConnection(POSTGRES_CONTAINER.getJdbcUrl(), POSTGRES_CONTAINER.getUsername(),
                POSTGRES_CONTAINER.getPassword()); Statement statement = admin.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + DATABASE);
            statement.execute("CREATE DATABASE " + DATABASE);
        }
        String url = POSTGRES_CONTAINER.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + DATABASE + "$1");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(url, POSTGRES_CONTAINER.getUsername(),
                POSTGRES_CONTAINER.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE SCHEMA wealthlens");
        flyway(dataSource, "34").migrate();
        written();
        flyway(dataSource, "37").migrate();
    }

    private static Flyway flyway(DriverManagerDataSource dataSource, String target) {
        return Flyway.configure().dataSource(dataSource).defaultSchema("wealthlens").createSchemas(false)
                .locations("classpath:db/migration").target(target).load();
    }

    private static void written() {
        jdbc.update("INSERT INTO portfolio.assets (id, email, account_holder) VALUES"
                + " ('a1', 'a', 'Self'), ('a2', 'a', 'Ravi'), ('a3', 'a', 'Ravi'), ('b1', 'b', 'Asha')");
        jdbc.update("INSERT INTO portfolio.transactions (id, email, account_holder) VALUES ('t1', 'a', 'self '), ('t2', 'a', NULL)");
        jdbc.update("INSERT INTO portfolio.trade_outcomes (id, email, account_holder) VALUES ('o1', 'a', NULL)");
        jdbc.update("INSERT INTO portfolio.held_trades (id, email, account_holder, status, source, trade_flow, reason, stock_code,"
                + " broker_name, transaction_type, quantity, price, transaction_date, asset_request_json)"
                + " VALUES ('h1', 'a', '', 'HELD', 'IMPORT', 'V2', 'r', 'INFY', 'ZERODHA', 'BUY', 1, 1, DATE '2025-05-01', '{}')");
        jdbc.update("INSERT INTO portfolio.broker_import_starts (id, email, broker_name, account_holder, starts_on)"
                + " VALUES ('s1', 'a', 'ZERODHA', 'RAVI', DATE '2025-04-01')");
        jdbc.update("INSERT INTO brokercharges.charge_accounts (id, email, broker_name, account_holder) VALUES ('c1', 'a', 'ZERODHA', 'ravi  ')");
        jdbc.update("INSERT INTO brokercharges.user_charges (id, email, account_holder) VALUES ('u1', 'a', 'Ravi')");
        jdbc.update("INSERT INTO taxplanning.tax_profiles (id, email, holds_portfolio) VALUES ('pa', 'a', true), ('pb', 'b', false),"
                + " ('pc', 'c', true)");
    }

    private static String holderOf(String table, String id) {
        return jdbc.queryForObject("SELECT h.name || '/' || h.own FROM " + table + " t JOIN portfolio.account_holders h"
                + " ON h.id = t.account_holder_id AND h.email = t.email WHERE t.id = ?", String.class, id);
    }

    @Test
    void migrate_whenHoldersWereTyped_makesOneHolderPerPersonPerLogin() {
        // When
        List<Map<String, Object>> holders = jdbc.queryForList("SELECT email, name, own FROM portfolio.account_holders ORDER BY email, own DESC");

        // Then — A: its own and Ravi (written "Ravi" thrice, "ravi" and "RAVI" once each); B: its own and Asha; C: its own
        assertThat(holders).extracting(row -> row.get("email") + ":" + row.get("name") + ":" + row.get("own"))
                .containsExactly("a:Self:true", "a:Ravi:false", "b:Self:true", "b:Asha:false", "c:Self:true");
    }

    @Test
    void migrate_whenAHolderWasSelfBlankOrNone_namesTheLoginsOwnAndWritesItsName() {
        // When / Then
        assertThat(holderOf("portfolio.assets", "a1")).isEqualTo("Self/true");
        assertThat(holderOf("portfolio.transactions", "t1")).isEqualTo("Self/true");
        assertThat(holderOf("portfolio.transactions", "t2")).isEqualTo("Self/true");
        assertThat(holderOf("portfolio.trade_outcomes", "o1")).isEqualTo("Self/true");
        assertThat(holderOf("portfolio.held_trades", "h1")).isEqualTo("Self/true");
        assertThat(jdbc.queryForObject("SELECT account_holder FROM portfolio.transactions WHERE id = 't1'", String.class))
                .isEqualTo("Self");
    }

    @Test
    void migrate_whenOneHolderWasSpeltSeveralWays_namesOneHolderAndItsSpelling() {
        // When / Then
        assertThat(holderOf("portfolio.assets", "a2")).isEqualTo("Ravi/false");
        assertThat(holderOf("portfolio.broker_import_starts", "s1")).isEqualTo("Ravi/false");
        assertThat(holderOf("brokercharges.charge_accounts", "c1")).isEqualTo("Ravi/false");
        assertThat(holderOf("brokercharges.user_charges", "u1")).isEqualTo("Ravi/false");
        assertThat(jdbc.queryForObject("SELECT account_holder FROM brokercharges.charge_accounts WHERE id = 'c1'", String.class))
                .isEqualTo("Ravi");
    }

    @Test
    void migrate_whenAProfileHoldsThePortfolio_namesTheLoginsOwnHolderEvenWithoutATrade() {
        // When / Then — B's profile holds nothing and names nothing
        assertThat(holderOf("taxplanning.tax_profiles", "pa")).isEqualTo("Self/true");
        assertThat(holderOf("taxplanning.tax_profiles", "pc")).isEqualTo("Self/true");
        assertThat(jdbc.queryForObject("SELECT account_holder_id FROM taxplanning.tax_profiles WHERE id = 'pb'", String.class))
                .isNull();
    }
}
