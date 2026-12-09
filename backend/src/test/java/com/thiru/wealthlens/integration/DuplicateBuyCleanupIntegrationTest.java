package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Runbook §1.41 (W-537) deletes two buys V1 stored twice on prod and sets their lots back to one buy each. The rows are
 * named by their prod ids, so they are stored here under those ids, shaped as W-537's read-only count found them: the lot
 * holding both buys' quantity (V1 added the repeat to the same-day lot) and both ids, nothing sold. Removed with the entry
 * (W-538).
 */
class DuplicateBuyCleanupIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "duplicate-buy@example.com";
    private static final Path RUNBOOK = Path.of("..", "docs", "taxplanning-build", "post-deployment-runbook.md");
    private static final Pattern DEDUPE = Pattern.compile("<<'DEDUPE'\\n(.*?);\\nDEDUPE\\n", Pattern.DOTALL);

    private static final String FMCG = "ICICI PRUDENTIAL FMCG FUND - DIRECT PLAN - GROWTH";
    private static final String FMCG_LOT = "68d2dd9759825ea2f98d7ff2";
    private static final String FMCG_KEPT = "68d2dd9759825ea2f98d7ff1";
    private static final String FMCG_REPEAT = "692b2e37865aa367049333bc";
    private static final String QUANT = "QUANT SMALL CAP FUND DIRECT PLAN - GROWTH";
    private static final String QUANT_LOT = "68d2dd9759825ea2f98d7ff0";
    private static final String QUANT_KEPT = "68d2dd9759825ea2f98d7fef";
    private static final String QUANT_REPEAT = "692b2e37865aa367049333bd";

    @Test
    void runbookCleanup_whenRunTwice_restoresEachLotOnceAndThenChangesNothing() throws Exception {
        // Given — 1.87 units at 536.11 and 3.53 at 283.4, each stored twice and added twice to its lot
        storeTwice(FMCG, LocalDate.of(2025, 7, 9), 536.11, 1.87, FMCG_LOT, FMCG_KEPT, FMCG_REPEAT);
        storeTwice(QUANT, LocalDate.of(2025, 7, 2), 283.4, 3.53, QUANT_LOT, QUANT_KEPT, QUANT_REPEAT);

        // When
        int first = runTheCleanup();
        int second = runTheCleanup();

        // Then — both repeats deleted, then nothing
        assertThat(first).isEqualTo(2);
        assertThat(second).isZero();
        assertThat(transactionRepository.findByEmail(OWNER)).extracting(TransactionEntity::getId)
                .containsExactlyInAnyOrder(FMCG_KEPT, QUANT_KEPT);
        assertThat(portfolioRepository.findByEmail(OWNER))
                .extracting(AssetEntity::getId, AssetEntity::getQuantity, AssetEntity::getBuyTransactionIds)
                .containsExactlyInAnyOrder(tuple(FMCG_LOT, 1.87, List.of(FMCG_KEPT)), tuple(QUANT_LOT, 3.53, List.of(QUANT_KEPT)));
    }

    @Test
    void runbookCleanup_whenALotWasSoldFrom_leavesThatLotAndItsRepeat() throws Exception {
        // Given — the FMCG lot sold from after the count
        storeTwice(FMCG, LocalDate.of(2025, 7, 9), 536.11, 1.87, FMCG_LOT, FMCG_KEPT, FMCG_REPEAT);
        storeTwice(QUANT, LocalDate.of(2025, 7, 2), 283.4, 3.53, QUANT_LOT, QUANT_KEPT, QUANT_REPEAT);
        AssetEntity sold = portfolioRepository.findById(FMCG_LOT).orElseThrow();
        sold.getSellTransactionIds().add("a-later-sale");
        portfolioRepository.save(sold);

        // When
        int deleted = runTheCleanup();

        // Then — only Quant's repeat goes; the FMCG lot and both its buys stay as they were
        assertThat(deleted).isEqualTo(1);
        assertThat(transactionRepository.findByEmail(OWNER)).extracting(TransactionEntity::getId)
                .containsExactlyInAnyOrder(FMCG_KEPT, FMCG_REPEAT, QUANT_KEPT);
        assertThat(portfolioRepository.findById(FMCG_LOT).orElseThrow())
                .extracting(AssetEntity::getQuantity, AssetEntity::getBuyTransactionIds)
                .containsExactly(1.87 + 1.87, List.of(FMCG_KEPT, FMCG_REPEAT));
    }

    /** A buy stored twice by V1: two transactions, one lot holding both quantities and both ids. */
    private void storeTwice(String stockCode, LocalDate day, double price, double quantity, String lotId, String keptId,
                            String repeatId) {
        transactionRepository.save(buy(keptId, stockCode, day, price, quantity));
        transactionRepository.save(buy(repeatId, stockCode, day, price, quantity));
        AssetEntity lot = new AssetEntity();
        lot.setId(lotId);
        lot.setEmail(OWNER);
        lot.setAccountHolderId(ownHolderId(OWNER));
        lot.setStockCode(stockCode);
        lot.setBrokerName(BrokerName.UPSTOX);
        lot.setAssetType(AssetType.MUTUAL_FUND);
        lot.setTransactionType(TransactionType.BUY);
        lot.setTransactionDate(day);
        lot.setPrice(price);
        lot.setQuantity(quantity + quantity);
        lot.getBuyTransactionIds().addAll(List.of(keptId, repeatId));
        portfolioRepository.save(lot);
    }

    private TransactionEntity buy(String id, String stockCode, LocalDate day, double price, double quantity) {
        TransactionEntity trade = new TransactionEntity();
        trade.setId(id);
        trade.setEmail(OWNER);
        trade.setAccountHolderId(ownHolderId(OWNER));
        trade.setStockCode(stockCode);
        trade.setBrokerName(BrokerName.UPSTOX);
        trade.setAssetType(AssetType.MUTUAL_FUND);
        trade.setTransactionType(TransactionType.BUY);
        trade.setTransactionDate(day);
        trade.setPrice(price);
        trade.setQuantity(quantity);
        return trade;
    }

    /** Runbook §1.41's cleanup as the owner runs it: the number of repeats it deleted. */
    private int runTheCleanup() throws IOException, SQLException {
        Matcher cleanup = DEDUPE.matcher(Files.readString(RUNBOOK));
        assertThat(cleanup.find()).as("runbook §1.41's DEDUPE block").isTrue();
        try (Connection connection = postgresDataSource.getConnection(); Statement statement = connection.createStatement()) {
            String schema = connection.getSchema();
            statement.execute("SET search_path TO portfolio");
            try {
                return statement.executeUpdate(cleanup.group(1));
            } finally {
                // The pooled connection goes back in the pool's schema, not the server's default (FlywaySchemaBaselineIntegrationTest)
                connection.setSchema(schema);
            }
        }
    }
}
