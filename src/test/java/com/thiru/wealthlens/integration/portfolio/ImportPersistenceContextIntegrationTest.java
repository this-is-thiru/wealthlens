package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.integration.portfolio.OpeningBackfillIntegrationTest.tradebook;
import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportStartRequest;
import com.thiru.wealthlens.portfolio.importing.service.BrokerImportStartService;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentAliasRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.testsupport.UploadForm;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.hibernate.Interceptor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * W-604 p2 &amp; p3 / W-605 (D-1478, D-1480, D-1483): verifies that with {@code spring.jpa.open-in-view: false},
 * each holding group runs in its own persistence context so Hibernate's auto-flush never accumulates earlier groups'
 * {@link TransactionEntity} rows, a rebuild loads only its holding's stock closure, and P&amp;L year-sum reads no
 * other holder's {@link TradeOutcomeEntity} rows into the persistence context.
 */
class ImportPersistenceContextIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "import-persistence-ctx@example.com";
    private static final String REBUILD_EMAIL = "import-persistence-rebuild@example.com";
    private static final String HOLDER_EMAIL = "import-persistence-holder@example.com";
    private static final String IMPORTS = "/api/v1/me/portfolio/transactions/broker-imports";
    private static final String HOLDERS = "/api/v1/me/portfolio/account-holders";

    @Autowired
    private BrokerImportStartService starts;

    @Autowired
    private InstrumentAliasService aliases;

    @DynamicPropertySource
    static void registerFlushInterceptor(DynamicPropertyRegistry registry) {
        registry.add("spring.jpa.properties.hibernate.session_factory.interceptor", FlushCounter.class::getName);
    }

    @Test
    void importTrades_whenAFileHoldsThreeHoldings_keepsOnlyOneGroupsTradesInAnyFlush() {
        // Given — 3 stocks × 4 buys = 12 rows, no earlier trade, so 3 groups and no rebuild
        String[] stocks = {"INFY", "TCS", "WIPRO"};
        String[] isins = {"INE009A01021", "INE467B01029", "INE075A01022"};
        registerAliases(stocks, isins);
        String holder = ownHolderId(EMAIL);
        starts.setStart(UserMail.from(EMAIL), new BrokerImportStartRequest(BrokerName.ZERODHA, holder, LocalDate.of(2023, 1, 1)));

        List<String[]> rows = new ArrayList<>();
        LocalDate base = LocalDate.of(2023, 4, 3);
        for (int s = 0; s < stocks.length; s++) {
            for (int t = 0; t < 4; t++) {
                LocalDate date = base.plusDays(t * 7L);
                rows.add(tradeRow(stocks[s], isins[s], date, "buy", 10, 100 + t * 10, stocks[s] + "_" + t));
            }
        }
        byte[] file = tradebook(rows.toArray(String[][]::new));
        FlushCounter.reset();

        // When
        upload(EMAIL, holder, "three-holdings.xlsx", file);

        // Then — each flush saw at most one group's 4 transactions (without clear(), the third group's flush sees 12)
        assertThat(FlushCounter.maxTransactionsInFlush())
                .as("max TransactionEntity instances seen in any single Hibernate flush")
                .isGreaterThanOrEqualTo(1)
                .isLessThanOrEqualTo(4);
    }

    @Test
    void importTrades_whenAnotherStockHasHistory_rebuildFlushesNoRowOfIt() {
        // Given — user holds stock B (TCS, 4 buys) and stock A (INFY, 2 later buys) recorded through the import route
        registerAliases(new String[] {"INFY", "TCS"}, new String[] {"INE009A01021", "INE467B01029"});
        String holder = ownHolderId(REBUILD_EMAIL);
        starts.setStart(UserMail.from(REBUILD_EMAIL),
                new BrokerImportStartRequest(BrokerName.ZERODHA, holder, LocalDate.of(2023, 1, 1)));

        List<String[]> initialRows = new ArrayList<>();
        LocalDate baseB = LocalDate.of(2023, 4, 3);
        for (int t = 0; t < 4; t++) {
            initialRows.add(tradeRow("TCS", "INE467B01029", baseB.plusDays(t * 7L), "buy", 10, 3000 + t * 10, "TCS_" + t));
        }
        initialRows.add(tradeRow("INFY", "INE009A01021", LocalDate.of(2023, 6, 5), "buy", 10, 1300, "INFY_LATE_1"));
        initialRows.add(tradeRow("INFY", "INE009A01021", LocalDate.of(2023, 6, 12), "buy", 10, 1320, "INFY_LATE_2"));
        upload(REBUILD_EMAIL, holder, "seed-b-and-late-a.xlsx", tradebook(initialRows.toArray(String[][]::new)));

        // When — a second file backfills INFY with buys dated before INFY's stored trades, triggering a rebuild of INFY
        byte[] backfillFile = tradebook(
                tradeRow("INFY", "INE009A01021", LocalDate.of(2023, 5, 1), "buy", 10, 1250, "INFY_EARLY_1"),
                tradeRow("INFY", "INE009A01021", LocalDate.of(2023, 5, 8), "buy", 10, 1260, "INFY_EARLY_2"));
        FlushCounter.reset();
        upload(REBUILD_EMAIL, holder, "backfill-a.xlsx", backfillFile);

        // Then — no TransactionEntity, AssetEntity or TradeOutcomeEntity of stock B (TCS) entered any flush
        assertThat(FlushCounter.maxRowsForStockInFlush("TCS"))
                .as("max TCS rows (TransactionEntity, AssetEntity, TradeOutcomeEntity) seen in any flush during INFY rebuild")
                .isZero();
    }

    @Test
    void importTrades_whenAnotherHolderSoldThatYear_flushesNoSaleRowOfTheirs() {
        // Given — holder 2 has 3 sale rows in FY 2023-24 recorded through the import route
        registerAliases(new String[] {"INFY", "WIPRO"}, new String[] {"INE009A01021", "INE075A01022"});
        String holder1 = ownHolderId(HOLDER_EMAIL);
        String holder2 = JsonPath.read(client.post().uri(HOLDERS).header("Authorization", "Bearer " + generateToken(HOLDER_EMAIL))
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("name", "Spouse")).exchange().expectStatus().isEqualTo(200)
                .expectBody(String.class).returnResult().getResponseBody(), "$.id");
        starts.setStart(UserMail.from(HOLDER_EMAIL),
                new BrokerImportStartRequest(BrokerName.ZERODHA, holder2, LocalDate.of(2023, 1, 1)));
        starts.setStart(UserMail.from(HOLDER_EMAIL),
                new BrokerImportStartRequest(BrokerName.ZERODHA, holder1, LocalDate.of(2023, 1, 1)));

        byte[] holder2File = tradebook(
                tradeRow("WIPRO", "INE075A01022", LocalDate.of(2023, 4, 10), "buy", 30, 400, "H2_B1"),
                tradeRow("WIPRO", "INE075A01022", LocalDate.of(2023, 5, 5), "sell", 10, 420, "H2_S1"),
                tradeRow("WIPRO", "INE075A01022", LocalDate.of(2023, 5, 12), "sell", 10, 430, "H2_S2"),
                tradeRow("WIPRO", "INE075A01022", LocalDate.of(2023, 5, 19), "sell", 10, 440, "H2_S3"));
        upload(HOLDER_EMAIL, holder2, "holder2-sales.xlsx", holder2File);

        // When — holder 1 buys and sells in the same FY 2023-24
        byte[] holder1File = tradebook(
                tradeRow("INFY", "INE009A01021", LocalDate.of(2023, 6, 1), "buy", 10, 1300, "H1_B1"),
                tradeRow("INFY", "INE009A01021", LocalDate.of(2023, 6, 15), "sell", 10, 1400, "H1_S1"));
        FlushCounter.reset();
        upload(HOLDER_EMAIL, holder1, "holder1-sale.xlsx", holder1File);

        // Then — no TradeOutcomeEntity of holder 2 entered any flush during holder 1's upload (without C2: 3)
        assertThat(FlushCounter.maxOutcomesForHolderInFlush(holder2))
                .as("max holder-2 TradeOutcomeEntity instances seen in any flush during holder-1 upload")
                .isZero();
    }

    private void registerAliases(String[] stocks, String[] isins) {
        List<InstrumentAliasRequest> aliasRequests = new ArrayList<>();
        for (int i = 0; i < stocks.length; i++) {
            putOnFile(stocks[i], AssetType.EQUITY);
            aliasRequests.add(new InstrumentAliasRequest(InstrumentAliasKind.ISIN, null, isins[i], stocks[i], null, null));
        }
        aliases.register(aliasRequests);
    }

    private void upload(String email, String holderId, String filename, byte[] file) {
        client.post().uri(uri -> uri.path(IMPORTS).queryParam("brokerName", "ZERODHA").queryParam("accountHolderId", holderId).build())
                .header("Authorization", "Bearer " + generateToken(email)).contentType(MediaType.MULTIPART_FORM_DATA)
                .body(UploadForm.of(filename, file).parts()).exchange().expectStatus().isEqualTo(200);
    }

    private static String[] tradeRow(String stock, String isin, LocalDate date, String side, int quantity, int price, String id) {
        return new String[] {stock, isin, date.toString(), "NSE", "EQ", "EQ", side, "false",
            String.valueOf(quantity), String.valueOf(price), id, id, date + "T10:15:30"};
    }

    /** Test-only Hibernate interceptor counting entities seen in any single flush. */
    public static class FlushCounter implements Interceptor {

        private static final AtomicInteger MAX_TRANSACTIONS_IN_FLUSH = new AtomicInteger();
        private static final Map<String, AtomicInteger> MAX_ROWS_BY_STOCK = new ConcurrentHashMap<>();
        private static final Map<String, AtomicInteger> MAX_OUTCOMES_BY_HOLDER = new ConcurrentHashMap<>();

        static void reset() {
            MAX_TRANSACTIONS_IN_FLUSH.set(0);
            MAX_ROWS_BY_STOCK.clear();
            MAX_OUTCOMES_BY_HOLDER.clear();
        }

        static int maxTransactionsInFlush() {
            return MAX_TRANSACTIONS_IN_FLUSH.get();
        }

        static int maxRowsForStockInFlush(String stockCode) {
            AtomicInteger max = MAX_ROWS_BY_STOCK.get(stockCode);
            return max == null ? 0 : max.get();
        }

        static int maxOutcomesForHolderInFlush(String holderId) {
            AtomicInteger max = MAX_OUTCOMES_BY_HOLDER.get(holderId);
            return max == null ? 0 : max.get();
        }

        @Override
        public void preFlush(Iterator<Object> entities) {
            int transactions = 0;
            Map<String, Integer> byStock = new ConcurrentHashMap<>();
            Map<String, Integer> outcomesByHolder = new ConcurrentHashMap<>();
            while (entities.hasNext()) {
                Object entity = entities.next();
                if (entity instanceof TransactionEntity trade) {
                    transactions++;
                    increment(byStock, trade.getStockCode());
                } else if (entity instanceof AssetEntity lot) {
                    increment(byStock, lot.getStockCode());
                } else if (entity instanceof TradeOutcomeEntity outcome) {
                    increment(byStock, outcome.getStockCode());
                    increment(outcomesByHolder, outcome.getAccountHolderId());
                }
            }
            MAX_TRANSACTIONS_IN_FLUSH.accumulateAndGet(transactions, Math::max);
            byStock.forEach((stock, count) -> MAX_ROWS_BY_STOCK
                    .computeIfAbsent(stock, ignored -> new AtomicInteger())
                    .accumulateAndGet(count, Math::max));
            outcomesByHolder.forEach((holder, count) -> MAX_OUTCOMES_BY_HOLDER
                    .computeIfAbsent(holder, ignored -> new AtomicInteger())
                    .accumulateAndGet(count, Math::max));
        }

        private static void increment(Map<String, Integer> counts, String key) {
            if (key != null) {
                counts.merge(key, 1, Integer::sum);
            }
        }
    }
}
