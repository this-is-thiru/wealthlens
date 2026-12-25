package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeResolution;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Proves V48's data migration from {@code portfolio.held_trades} and {@code portfolio.transactions} ({@code status = TEMPORARY})
 * into {@code portfolio.pending_trades}, and proves a second run is idempotent (W-540b1, R15).
 */
class PendingTradeMigrationIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "migration-v48@example.com";

    @Autowired
    private PendingTradeRepository pendingTradeRepository;

    @Test
    void v48DataStep_whenRunTwice_migratesHeldAndTemporaryRowsIdempotently() throws IOException {
        // Given — legacy rows in held_trades (HELD, WAITING, SAME_TRADE) and transactions (TEMPORARY + PROCESSED)
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        String holderId = ownHolderId(USER);
        putOnFile("RELIANCE", AssetType.EQUITY);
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

        // When — run V48's data step twice
        jdbc.execute(migrationSql);
        jdbc.execute(migrationSql);

        // Then — all 4 legacy rows migrated with exact status and reason code, TEMPORARY removed from transactions, PROCESSED kept
        List<PendingTradeEntity> migrated = pendingTradeRepository.findAll();
        assertThat(migrated).hasSize(4);

        PendingTradeEntity held = pendingTradeRepository.findById("h-held").orElseThrow();
        assertThat(held.getStatus()).isEqualTo(PendingTradeStatus.PENDING);
        assertThat(held.getReasonCode()).isEqualTo(PendingReasonCode.RESEMBLES_RECORDED);
        assertThat(held.getResemblesId()).isEqualTo("tx-1");

        PendingTradeEntity waiting = pendingTradeRepository.findById("h-wait").orElseThrow();
        assertThat(waiting.getStatus()).isEqualTo(PendingTradeStatus.PENDING);
        assertThat(waiting.getReasonCode()).isEqualTo(PendingReasonCode.WAITING_BEHIND);

        PendingTradeEntity same = pendingTradeRepository.findById("h-same").orElseThrow();
        assertThat(same.getStatus()).isEqualTo(PendingTradeStatus.SAME_TRADE);
        assertThat(same.getReasonCode()).isEqualTo(PendingReasonCode.RESEMBLES_RECORDED);
        assertThat(same.getResolution()).isEqualTo(PendingTradeResolution.SAME_TRADE);

        PendingTradeEntity temp = pendingTradeRepository.findById("t-temp").orElseThrow();
        assertThat(temp.getStatus()).isEqualTo(PendingTradeStatus.PENDING);
        assertThat(temp.getReasonCode()).isEqualTo(PendingReasonCode.AWAITING_CORPORATE_ACTION);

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
