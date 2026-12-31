package com.thiru.wealthlens.integration.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Proves the W-337b baseline (D-939) and W-337f's follow-on (D-951) apply cleanly against a real PostgreSQL 18
 * Testcontainer: every script in every module folder (V1 - V10) runs without error, in order, once each.
 */
class FlywaySchemaBaselineIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Test
    void flyway_whenTheAppStarts_appliesEveryModuleScriptExactlyOnce() {
        // When
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        List<String> appliedScripts = jdbc.queryForList(
                "SELECT description FROM flyway_schema_history WHERE success = true ORDER BY installed_rank", String.class);

        // Then — V10 shares V5's derived description ("taxplanning"), both from the folder name
        assertThat(appliedScripts).containsExactly("auth and insurance", "corporate", "privacy", "charge catalogue",
                "taxplanning", "insurances audit", "corporate action", "brokercharges", "portfolio", "taxplanning", "unique nulls not distinct", "pnl unique nulls not distinct", "taxplanning unique nulls not distinct", "plain personal data",
                "instrument aliases", "broker import starts", "held trades", "instrument fund shares",
                "trade outcome maturity date", "instrument bond facts", "transaction idempotency key per user",
                "tax erasure and access log indexes", "drop insurances", "drop asset order execution time",
                "schema per module", "trade outcome property kind", "trade outcome stamp duty value",
                "trade outcome improvements", "trade outcome valuation", "trade outcome agreement",
                "trade outcome previous owner", "trade outcome taxed on receipt", "asset buy charge breakup",
                "profile account holder", "account holders", "account holder ids", "profile account holder id",
                "drop account holder text", "drop account holder text", "profit and loss per holder", "drop holds portfolio",
                "drop account type and outsourced profits", "profile holder unique", "instrument alias validity", "trade isin",
                "corporate action isin", "trade isin required", "pending trades", "applied corporate actions",
                "corporate action facts and legs", "holding corrections", "draft holdings changed", "transaction source lot", "trade nature", "trade amendments",
                "security movements", "security movement allotment date", "trade outcome disposal action",
                "staged corporate actions", "custody transfers", "gift movement fields", "asset available from",
                "gift movement trace", "custody transfer source facts", "buyback outcome disposal action",
                "security movement opening position", "lot cost evidence", "pending trade instrument kind", "covered periods", "instrument valuations", "previous owner acquisition", "instrument business trusts", "instrument valuation exchanges",
                "instrument maturities", "instruments", "pending credits and buybacks",
                "staged exchange code", "instrument facts", "instrument links",
                "charge schedule instrument kind", "schemas of three modules", "voided when and why", "pending sale shortfall",
                "instrument kind required", "drop unused tables and trade status", "share evidence",
                "plan decisions",
                "gift relationship");
    }

    @Test
    void schema_whenTheAppStarts_isWealthlensAndPublicHoldsNoTable() {
        // wealthlens is the connection's schema and holds Flyway's history; each module's tables are in its own (W-399, D-1190)
        // When
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        String schema = jdbc.queryForObject("SELECT current_schema()", String.class);
        List<String> inPublic = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'", String.class);

        // Then — every table where D-929 put it, none left in the default (W-413)
        assertThat(schema).isEqualTo("wealthlens");
        assertThat(inPublic).isEmpty();
    }

    @Test
    void entityManagerFactory_whenStarted_validatesEveryEntityAgainstItsTable() {
        // When
        Object schemaAction = entityManagerFactory.getProperties().get("hibernate.hbm2ddl.auto");

        // Then — the app refuses to start when an entity and its table disagree (W-405, D-963)
        assertThat(schemaAction).isEqualTo("validate");
    }

    @Test
    void uniqueIndexes_whenTheNullableColumnIsNullTwice_refuseTheSecondRow() {
        // Given — MongoDB's non-sparse unique indexes refused a second missing (null) value; PostgreSQL must too (W-407c G-1, W-407d)
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        jdbc.update("INSERT INTO portfolio.charge_accounts (id, email, broker_name, account_holder_id) VALUES ('a1', 'e', 'ZERODHA', 'h')");
        jdbc.update("INSERT INTO portfolio.user_charges (id, email, account_holder_id) VALUES ('u1', 'e', 'h')");
        jdbc.update("INSERT INTO portfolio.charge_instruments (id, stock_code) VALUES ('i1', 'FUND')");
        jdbc.update("INSERT INTO portfolio.profit_and_loss (id, email, account_holder_id) VALUES ('p1', 'e', 'h')");
        jdbc.update("INSERT INTO tax.tax_employers (id, profile_id) VALUES ('t1', 'pr')");
        jdbc.update("INSERT INTO tax.tax_documents (id, profile_id) VALUES ('d1', 'pr')");
        jdbc.update("INSERT INTO tax.tax_draft_computations (id, draft_id, email) VALUES ('c1', 'dr', 'e')");

        // When / Then
        assertThatThrownBy(() -> jdbc.update("INSERT INTO portfolio.charge_accounts (id, email, broker_name, account_holder_id) VALUES ('a2', 'e', 'ZERODHA', 'h')"))
                .isInstanceOf(DuplicateKeyException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO portfolio.user_charges (id, email, account_holder_id) VALUES ('u2', 'e', 'h')"))
                .isInstanceOf(DuplicateKeyException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO portfolio.charge_instruments (id, stock_code) VALUES ('i2', 'FUND')"))
                .isInstanceOf(DuplicateKeyException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO portfolio.profit_and_loss (id, email, account_holder_id) VALUES ('p2', 'e', 'h')"))
                .isInstanceOf(DuplicateKeyException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO tax.tax_employers (id, profile_id) VALUES ('t2', 'pr')"))
                .isInstanceOf(DuplicateKeyException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO tax.tax_documents (id, profile_id) VALUES ('d2', 'pr')"))
                .isInstanceOf(DuplicateKeyException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO tax.tax_draft_computations (id, draft_id, email) VALUES ('c2', 'dr', 'e')"))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void profitAndLoss_whenARowNamesNoHolder_refusesIt() {
        // Given — every row is one holder's year since W-505a, and the rows from before were rebuilt on every database (W-507)
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);

        // When / Then
        assertThatThrownBy(() -> jdbc.update("INSERT INTO portfolio.profit_and_loss (id, email) VALUES ('p3', 'e')"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void securityIsinConstraints_whenSecurityMissingIsinOrNonSecurityCarriesOne_refuseIt() {
        // Given — V47 requires an ISIN on security rows and forbids one on non-security rows across all three tables (W-524, D-1298)
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        String validIsin = isinFor("INFY");

        // When / Then — security rows without an ISIN (or empty) are refused on all three tables
        for (String table : List.of("portfolio.transactions", "portfolio.assets", "portfolio.trade_outcomes")) {
            for (String secType : List.of("EQUITY", "MUTUAL_FUND", "BOND", "GOLD_BOND")) {
                assertThatThrownBy(() -> jdbc.update("INSERT INTO " + table + " (id, email, asset_type, account_holder_id) VALUES (?, 'e', ?, 'h')",
                        table + "-null-" + secType, secType)).isInstanceOf(DataIntegrityViolationException.class);
            }
            assertThatThrownBy(() -> jdbc.update("INSERT INTO " + table + " (id, email, asset_type, isin, account_holder_id) VALUES (?, 'e', 'EQUITY', '', 'h')",
                    table + "-empty")).isInstanceOf(DataIntegrityViolationException.class);
            for (String nonSecType : List.of("FD", "INSURANCE", "LAND_OR_BUILDING")) {
                assertThatThrownBy(() -> jdbc.update("INSERT INTO " + table + " (id, email, asset_type, isin, account_holder_id) VALUES (?, 'e', ?, ?, 'h')",
                        table + "-nonsec-" + nonSecType, nonSecType, validIsin)).isInstanceOf(DataIntegrityViolationException.class);
            }
            // Valid rows: security with ISIN and non-security with NULL ISIN are accepted
            jdbc.update("INSERT INTO " + table + " (id, email, asset_type, isin, account_holder_id) VALUES (?, 'e', 'EQUITY', ?, 'h')",
                    table + "-ok-sec", validIsin);
            jdbc.update("INSERT INTO " + table + " (id, email, asset_type, isin, account_holder_id) VALUES (?, 'e', 'FD', NULL, 'h')",
                    table + "-ok-fd");
        }
    }

    @Test
    void schema_whenBuilt_everyNewTableAndItsChildTableExist() {
        // When
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        List<String> tables = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema IN ('identity', 'portfolio', 'tax') ORDER BY table_name",
                String.class);

        // Then — one per module, main tables and their child tables
        assertThat(tables).contains("applied_corporate_actions", "corporate_action",
                "corporate_action_demerger_stocks", "staged_corporate_actions", "privacy_erasure_requests", "privacy_consents",
                "privacy_breach_intimations", "privacy_processing_log", "privacy_grievances", "privacy_breach_notices",
                "privacy_breach_notice_affected", "charge_catalogue", "charge_schedules", "charge_instruments",
                "charge_accounts", "charge_account_billing_events", "user_charges", "user_charge_lines",
                "user_charge_amounts", "assets", "transactions", "trade_outcomes", "profit_and_loss", "security_movements",
                "custody_transfers", "custody_transfer_lots",
                "tax_gazette_cursor", "tax_gazette_leads",
                "tax_gazette_lead_matched_terms", "tax_gazette_lead_possibly_affected", "tax_regime_election_history",
                "tax_regime_election_events", "tax_year_workspaces", "tax_access_log", "tax_employers",
                "tax_family_members", "tax_bank_accounts", "tax_profile_erasures", "tax_profiles", "tax_documents",
                "tax_parse_attempts", "tax_document_confirmations", "tax_document_confirmation_rejected_fields",
                "tax_job_leases", "tax_job_failures", "tax_lenders", "tax_landlords",
                "tax_draft_computations", "tax_draft_computation_law_and_exec", "tax_draft_revisions",
                "tax_filing_drafts", "tax_document_bytes", "tax_plan_decisions", "tax_followed_plans");
    }

    @Test
    void indexes_whenV22Applied_coverTaxAccessLogAndProfileErasureQueries() {
        // When
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        List<String> indexes = jdbc.queryForList(
                "SELECT indexname FROM pg_indexes WHERE schemaname = 'tax'"
                        + " AND tablename IN ('tax_access_log', 'tax_profile_erasures') ORDER BY indexname",
                String.class);

        // Then — V5's principal index plus V22's six indexes (W-395c, W-398d)
        assertThat(indexes).contains("tax_access_log_principal_idx", "tax_access_log_subject_id_idx",
                "tax_access_log_read_at_idx", "tax_profile_erasures_open_profile_idx",
                "tax_profile_erasures_erased_at_idx", "tax_profile_erasures_open_requested_at_idx",
                "tax_profile_erasures_email_idx");
    }
}
