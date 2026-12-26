package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import com.thiru.wealthlens.integration.MigrationDatabase;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionPerformDto;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionPerformResult.PerformedAction;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionPerformOutcome;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.service.TradeCorporateActions;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Proves the applied-action ledger (W-540c1, C4): (1) E10 fix — an older corporate action entered after a newer one of the same
 * type was already performed still applies, proved on recorded history (W-552); (2) a bare legacy lot refuses the older action
 * once a later one has been performed (W-540e2); (3) V49's backfill from {@code lastly_performed_corporate_action} is idempotent.
 */
class AppliedCorporateActionIntegrationTest extends AbstractChargeAuditIntegrationTest {

    private static final String USER = "applied-ca@example.com";

    @Autowired
    private CorporateActionService corporateActionService;

    @Autowired
    private TradeCorporateActions tradeCorporateActions;

    @Test
    void performPendingCorporateActions_whenOlderActionEnteredAfterNewerPerformed_appliesTheOlderAction() {
        // Given — BUY 10 SPLITCO on 2023-01-10 recorded as a trade; a 2024-06-15 split (2:1) is recorded and performed first
        registerIsins("SPLITCO");
        ResponseEntity<String> recorded = tradeV2(trade("SPLITCO", "DELIVERY", "BUY", 10, 1000, "2023-01-10"));
        assertThat(recorded.getStatusCode().value()).as(recorded.getBody()).isEqualTo(200);

        CorporateActionEntity newer = saveSplit("SPLITCO", LocalDate.of(2024, 6, 15), "2:1");
        corporateActionService.performPendingCorporateActions(EMAIL, new CorporateActionPerformDto("APRIL", 2024, BrokerName.ZERODHA), false);
        assertThat(portfolioRepository.findByEmail(EMAIL)).singleElement().extracting(AssetEntity::getQuantity).isEqualTo(20.0);
        assertThat(dueOnSplitCo()).isEmpty();

        // When — an older 2023-09-10 split (2:1) is entered afterwards (E10: a date watermark would have suppressed it)
        CorporateActionEntity older = saveSplit("SPLITCO", LocalDate.of(2023, 9, 10), "2:1");
        assertThat(dueOnSplitCo()).containsExactly(older.getId());
        corporateActionService.performPendingCorporateActions(EMAIL, new CorporateActionPerformDto("JULY", 2023, BrokerName.ZERODHA), false);

        // Then — the older split applied too (20 -> 40), and both actions are in the ledger
        assertThat(portfolioRepository.findByEmail(EMAIL)).singleElement().extracting(AssetEntity::getQuantity).isEqualTo(40.0);
        assertThat(appliedCorporateActionRepository.findByEmail(EMAIL))
                .extracting(AppliedCorporateActionEntity::getCorporateActionId)
                .containsExactlyInAnyOrder(newer.getId(), older.getId());
    }

    @Test
    void performPendingCorporateAction_whenAnOlderActionFollowsALaterOneOnABareLegacyLot_isRefused() {
        // Given — a bare lot of 10 with no recorded trade (a legacy family); a 2024-06-15 split (2:1) is performed first
        AssetEntity lot = new AssetEntity();
        lot.setEmail(USER);
        lot.setAccountHolderId(ownHolderId(USER));
        lot.setStockCode("SPLITCO");
        lot.setStockName("Split Co");
        lot.setAssetType(AssetType.EQUITY);
        lot.setBrokerName(BrokerName.ZERODHA);
        lot.setExchangeName("NSE");
        lot.setTransactionType(TransactionType.BUY);
        lot.setQuantity(10.0);
        lot.setPrice(1000.0);
        lot.setTransactionDate(LocalDate.of(2023, 1, 10));
        saveAsset(lot);

        CorporateActionEntity newer = saveSplit("SPLITCO", LocalDate.of(2024, 6, 15), "2:1");
        corporateActionService.performPendingCorporateActions(USER, new CorporateActionPerformDto("APRIL", 2024, BrokerName.ZERODHA), false);
        assertThat(portfolioRepository.findByEmail(USER)).singleElement().extracting(AssetEntity::getQuantity).isEqualTo(20.0);

        // When — an older 2023-09-10 split (2:1) is entered afterwards and performed directly
        CorporateActionEntity older = saveSplit("SPLITCO", LocalDate.of(2023, 9, 10), "2:1");
        PerformedAction refused = corporateActionService.performPendingCorporateAction(USER, older, BrokerName.ZERODHA);

        // Then — the legacy opening holding cannot be established after a later action (W-540e2); nothing changes
        assertThat(refused.outcome()).isEqualTo(CorporateActionPerformOutcome.SKIPPED);
        assertThat(refused.reason()).contains(ownHolderId(USER), "legacy opening holding");
        assertThat(portfolioRepository.findByEmail(USER)).singleElement().extracting(AssetEntity::getQuantity).isEqualTo(20.0);
        assertThat(appliedCorporateActionRepository.findByEmail(USER))
                .extracting(AppliedCorporateActionEntity::getCorporateActionId)
                .containsExactly(newer.getId());
    }

    @Test
    void v49Backfill_whenRunTwice_migratesWatermarkRowsIdempotently() throws IOException, SQLException {
        // Given — two splits for BACKCO (one on/before watermark 2024-06-15, one after 2024-09-01) and a legacy watermark row
        MigrationDatabase database = MigrationDatabase.atVersion("applied_action_migration", "48");
        JdbcTemplate jdbc = database.jdbc();
        jdbc.update("""
                INSERT INTO corporate.corporate_action (id, stock_code, stock_name, type, asset_type, record_date, ex_date, ratio, priority)
                VALUES ('before', 'BACKCO', 'BACKCO', 'STOCK_SPLIT', 'EQUITY', DATE '2024-06-15', DATE '2024-06-15', '2:1', 1),
                       ('after', 'BACKCO', 'BACKCO', 'STOCK_SPLIT', 'EQUITY', DATE '2024-09-01', DATE '2024-09-01', '2:1', 1)
                """);
        jdbc.update("INSERT INTO corporate.lastly_performed_corporate_action (id, email, stock_code, asset_type, action_type,"
                + " action_date, broker_name) VALUES ('lpca-1', ?, 'BACKCO', 'EQUITY', 'STOCK_SPLIT', DATE '2024-06-15', 'ZERODHA')",
                USER);

        String backfillSql = backfillSqlOfV49();

        // When — run V49's backfill twice
        database.migrateTo("49");
        jdbc.execute(backfillSql);

        // Then — only the split on/before 2024-06-15 is in applied_corporate_actions, once; the later split is untouched
        assertThat(jdbc.queryForList("SELECT corporate_action_id, broker_name, account_holder_id FROM corporate.applied_corporate_actions WHERE email = ?", USER))
                .singleElement().satisfies(row -> {
                    assertThat(row.get("corporate_action_id")).isEqualTo("before");
                    assertThat(row.get("broker_name")).isEqualTo("ZERODHA");
                    assertThat(row.get("account_holder_id")).isNull();
                });
    }

    @Test
    void appliedAmong_whenTheBackfilledActionNamesNoHolder_findsOnlyThatAction() {
        // Given
        CorporateActionEntity before = saveSplit("BACKCO", LocalDate.of(2024, 6, 15), "2:1");
        CorporateActionEntity after = saveSplit("BACKCO", LocalDate.of(2024, 9, 1), "2:1");
        saveAppliedAction(USER, before, BrokerName.ZERODHA);

        // When / Then
        assertThat(appliedCorporateActionRepository.appliedAmong(List.of(before, after), USER, BrokerName.ZERODHA))
                .containsExactly(before.getId());
    }

    private List<String> dueOnSplitCo() {
        return tradeCorporateActions.dueActions(UserMail.from(EMAIL), "SPLITCO", LocalDate.of(2024, 12, 31), BrokerName.ZERODHA)
                .stream().map(CorporateActionEntity::getId).toList();
    }

    private CorporateActionEntity saveSplit(String stockCode, LocalDate date, String ratio) {
        CorporateActionEntity ca = new CorporateActionEntity();
        ca.setStockCode(stockCode);
        ca.setStockName(stockCode);
        ca.setType(CorporateActionType.STOCK_SPLIT);
        ca.setAssetType(AssetType.EQUITY);
        ca.setRecordDate(date);
        ca.setExDate(date);
        ca.setRatio(ratio);
        ca.setPriority(1);
        return corporateActionRepository.save(ca);
    }

    private static String backfillSqlOfV49() throws IOException {
        String full = new ClassPathResource("db/migration/corporate/V49__applied_corporate_actions.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        int start = full.indexOf("INSERT INTO corporate.applied_corporate_actions");
        assertThat(start).isGreaterThan(0);
        return full.substring(start);
    }
}
