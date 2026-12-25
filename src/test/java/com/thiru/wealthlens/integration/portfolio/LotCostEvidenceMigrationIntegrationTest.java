package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

/** V67 adds cost_evidence and acquisition_date_bound to assets and trade_outcomes and marks stored openings (W-586c figure 8). */
class LotCostEvidenceMigrationIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "migration-v67@example.com";

    @Test
    void v67Backfill_whenRunTwice_marksStoredOpeningsOnLotsAndRowsWithoutChangingAnythingOnRepeat() throws IOException {
        // Given — a non-voided opening stored before V67 (with lot and sale row), a voided opening, and a plain buy
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        String holderId = ownHolderId(USER);
        String isin = isinFor("TCS");
        putOnFile("TCS", AssetType.EQUITY);

        jdbc.update("INSERT INTO portfolio.security_movements (id, email, account_holder_id, direction, reason_code,"
                        + " quantity, movement_date, unit_cost, charges, voided, acquisition_date, acquisition_date_bound,"
                        + " acquisition_mode, opening_source) VALUES ('open-1', ?, ?, 'CREDIT', 'OPENING_POSITION', 100,"
                        + " DATE '2023-04-01', 1000.0, 0, false, DATE '2019-05-02', 'ON_OR_BEFORE', 'PURCHASE', 'HAND')",
                USER, holderId);
        jdbc.update("INSERT INTO portfolio.security_movements (id, email, account_holder_id, direction, reason_code,"
                        + " quantity, movement_date, unit_cost, charges, voided, acquisition_date, acquisition_date_bound,"
                        + " acquisition_mode, opening_source) VALUES ('open-void', ?, ?, 'CREDIT', 'OPENING_POSITION', 10,"
                        + " DATE '2023-04-01', 1000.0, 0, true, DATE '2019-05-02', 'ON_OR_BEFORE', 'PURCHASE', 'HAND')",
                USER, holderId);

        jdbc.update("INSERT INTO portfolio.assets (id, email, account_holder_id, stock_code, asset_type, isin, quantity, price,"
                        + " transaction_date) VALUES ('open-1', ?, ?, 'TCS', 'EQUITY', ?, 60, 1000, DATE '2019-05-02')",
                USER, holderId, isin);
        jdbc.update("INSERT INTO portfolio.assets (id, email, account_holder_id, stock_code, asset_type, isin, quantity, price,"
                        + " transaction_date) VALUES ('open-void', ?, ?, 'TCS', 'EQUITY', ?, 10, 1000, DATE '2019-05-02')",
                USER, holderId, isin);
        jdbc.update("INSERT INTO portfolio.assets (id, email, account_holder_id, stock_code, asset_type, isin, quantity, price,"
                        + " transaction_date) VALUES ('buy-1', ?, ?, 'TCS', 'EQUITY', ?, 10, 1000, DATE '2024-01-01')",
                USER, holderId, isin);

        jdbc.update("INSERT INTO portfolio.trade_outcomes (id, email, account_holder_id, stock_code, asset_type, isin,"
                        + " source_buy_lot_id, buy_quantity, sell_quantity, sell_date) VALUES ('row-open', ?, ?, 'TCS', 'EQUITY',"
                        + " ?, 'open-1', 40, 40, DATE '2024-08-01')",
                USER, holderId, isin);
        jdbc.update("INSERT INTO portfolio.trade_outcomes (id, email, account_holder_id, stock_code, asset_type, isin,"
                        + " source_buy_lot_id, buy_quantity, sell_quantity, sell_date) VALUES ('row-buy', ?, ?, 'TCS', 'EQUITY',"
                        + " ?, 'buy-1', 10, 10, DATE '2024-08-01')",
                USER, holderId, isin);

        String script = new ClassPathResource("db/migration/portfolio/V67__lot_cost_evidence.sql")
                .getContentAsString(StandardCharsets.UTF_8);

        // When — run V67 twice
        jdbc.execute(script);
        Map<String, Object> lotAfterFirst = lotEvidence(jdbc, "open-1");
        Map<String, Object> rowAfterFirst = rowEvidence(jdbc, "row-open");
        jdbc.execute(script);

        // Then — opening lot and row read STATED_OPENING / ON_OR_BEFORE; others stay COMPLETE / EXACT; repeat changes nothing
        assertThat(lotAfterFirst).containsEntry("cost_evidence", "STATED_OPENING")
                .containsEntry("acquisition_date_bound", "ON_OR_BEFORE");
        assertThat(rowAfterFirst).containsEntry("cost_evidence", "STATED_OPENING")
                .containsEntry("acquisition_date_bound", "ON_OR_BEFORE");
        assertThat(lotEvidence(jdbc, "open-1")).isEqualTo(lotAfterFirst);
        assertThat(rowEvidence(jdbc, "row-open")).isEqualTo(rowAfterFirst);
        assertThat(lotEvidence(jdbc, "open-void")).containsEntry("cost_evidence", "COMPLETE")
                .containsEntry("acquisition_date_bound", "EXACT");
        assertThat(lotEvidence(jdbc, "buy-1")).containsEntry("cost_evidence", "COMPLETE")
                .containsEntry("acquisition_date_bound", "EXACT");
        assertThat(rowEvidence(jdbc, "row-buy")).containsEntry("cost_evidence", "COMPLETE")
                .containsEntry("acquisition_date_bound", "EXACT");
    }

    private static Map<String, Object> lotEvidence(JdbcTemplate jdbc, String id) {
        return jdbc.queryForMap("SELECT cost_evidence, acquisition_date_bound FROM portfolio.assets WHERE id = ?", id);
    }

    private static Map<String, Object> rowEvidence(JdbcTemplate jdbc, String id) {
        return jdbc.queryForMap("SELECT cost_evidence, acquisition_date_bound FROM portfolio.trade_outcomes WHERE id = ?", id);
    }
}
