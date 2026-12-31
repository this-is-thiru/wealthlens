package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.testsupport.UploadForm;
import jakarta.persistence.EntityManagerFactory;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

/** That a page's queries do not grow with the trades or stocks behind it: at prod's distance each one costs its reader 54 ms (W-680). */
@TestPropertySource(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class ReadQueryCountIntegrationTest extends AbstractChargeAuditIntegrationTest {

    private static final List<String> READS = List.of("/api/v1/me/portfolio/stocks", "/api/v1/me/portfolio/transactions",
            "/api/v1/me/portfolio/holding-entries", "/api/v1/me/portfolio/analytics/portfolio-summary",
            "/api/v1/me/portfolio/analytics/trade-activity", "/api/v1/me/charges/user-charges", "/api/v1/me/charges/user-charges/totals",
            "/api/v1/me/charges/user-charges/reconciliation",
            "/api/v1/admin/portfolio/users/" + EMAIL + "/holding-rebuild/differences");
    private static final String PORTFOLIO = "/api/v1/me/portfolio";
    private static final int FEW = 2;
    private static final int ADDED = 15;
    private static final List<String> STOCKS = IntStream.range(0, FEW + 8).mapToObj(number -> "STOCK" + number).toList();
    private static final long DRIFT_QUERIES = 12;
    private static final long REGIMES_OF_A_YEAR = 2;
    /** The access log's row is written after the answer, so a count can hold the row of the call before. */
    private static final long LATE_LOG_ROWS = 2;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private String profileRoute;
    private String heldAssets;

    @BeforeEach
    void registerTheStocksAndAProfile() {
        haveAccounts(EMAIL);
        registerIsins("INFY");
        registerIsins(STOCKS.toArray(String[]::new));
        Map<String, Object> profile = Map.of("name", "Self", "pan", "ABCDE1234F", "kind", "INDIVIDUAL", "dateOfBirth", "1985-06-01",
                "residentialStatus", "RESIDENT", "accountHolderId", ownHolderId(EMAIL));
        ResponseEntity<String> created = call(HttpMethod.POST, "/api/v1/me/tax/profiles", generateToken(EMAIL), profile);
        assertThat(created.getStatusCode().value()).as(created.getBody()).isEqualTo(200);
        profileRoute = "/api/v1/me/tax/profiles/" + json(created).get("id").asString();
        heldAssets = profileRoute + "/held-assets?asOf=2025-12-01";
    }

    @Test
    void reads_whenAUserHasManyMoreTrades_askTheDatabaseNoMoreOften() {
        // Given
        buyOnDays(0, FEW);
        Map<String, Long> few = statementsPerRead();
        buyOnDays(FEW, FEW + ADDED);

        // When
        Map<String, Long> many = statementsPerRead();

        // Then
        assertNoMoreQueries(few, many);
    }

    /** Each stock is a family of its own to the rebuild check, and a lot of its own to the held lots' terms (W-685, W-687). */
    @Test
    void reads_whenAUserHoldsManyMoreStocks_askTheDatabaseNoMoreOften() {
        // Given
        STOCKS.subList(0, FEW).forEach(stock -> buy(stock, 0));
        Map<String, Long> few = statementsPerRead();
        STOCKS.subList(FEW, STOCKS.size()).forEach(stock -> buy(stock, 0));

        // When
        Map<String, Long> many = statementsPerRead();

        // Then
        assertNoMoreQueries(few, many);
    }

    /** The people and stocks of a list are named together, whatever its length (W-929). */
    @Test
    void entryLists_whenManyMoreEntriesWereRecordedAndRemoved_askTheDatabaseNoMoreOften() {
        // Given
        List<String> lists = List.of(PORTFOLIO + "/movements", PORTFOLIO + "/holding-entries/removed", PORTFOLIO + "/transactions/amendments");
        STOCKS.subList(0, FEW).forEach(this::allotAndRemoveABuy);
        Map<String, Long> few = statementsOf(lists);
        STOCKS.subList(FEW, STOCKS.size()).forEach(this::allotAndRemoveABuy);

        // When
        Map<String, Long> many = statementsOf(lists);

        // Then
        assertNoMoreQueries(few, many);
    }

    @Test
    void custodyTransfers_whenManyMoreWereRecorded_askTheDatabaseNoMoreOftenAndKeepEachOnesLots() {
        // Given
        List<String> lists = List.of(PORTFOLIO + "/custody-transfers");
        STOCKS.subList(0, FEW).forEach(this::buyAndMove);
        Map<String, Long> few = statementsOf(lists);
        STOCKS.subList(FEW, STOCKS.size()).forEach(this::buyAndMove);

        // When
        Map<String, Long> many = statementsOf(lists);

        // Then — each move has the one lot of its own stock
        assertNoMoreQueries(few, many);
        JsonNode transfers = json(call(HttpMethod.GET, lists.getFirst(), generateToken(EMAIL), null));
        assertThat(transfers.size()).isEqualTo(STOCKS.size());
        assertThat(transfers.valueStream().map(transfer -> transfer.at("/lots/0/movedQuantity").asDouble()).sorted().toList())
                .containsExactlyElementsOf(IntStream.rangeClosed(1, STOCKS.size()).mapToObj(Double::valueOf).toList());
        assertThat(transfers).allSatisfy(transfer -> {
            assertThat(transfer.get("lots").size()).isEqualTo(1);
            assertThat(transfer.at("/lots/0/movedQuantity").asDouble()).isEqualTo(transfer.get("quantity").asDouble());
        });
    }

    /** Moves a different number of each stock's shares, so a lot under another transfer shows. */
    private void buyAndMove(String stock) {
        buy(stock, 0);
        ok(call(HttpMethod.POST, PORTFOLIO + "/custody-transfers", generateToken(EMAIL), Map.of("accountHolderId", ownHolderId(EMAIL),
                "fromBroker", "ZERODHA", "toBroker", "UPSTOX", "assetType", "EQUITY", "stockCode", stock,
                "quantity", STOCKS.indexOf(stock) + 1.0, "transferDate", "2025-06-10")));
    }

    private void allotAndRemoveABuy(String stock) {
        buy(stock, 0);
        String trade = json(call(HttpMethod.GET, PORTFOLIO + "/holding-entries?stockCode=" + stock, generateToken(EMAIL), null))
                .at("/content/0/id").asString();
        ok(call(HttpMethod.POST, PORTFOLIO + "/transactions/" + trade + "/amendments", generateToken(EMAIL),
                Map.of("kind", "VOID", "reason", "entered twice")));
        ok(call(HttpMethod.POST, PORTFOLIO + "/movements", generateToken(EMAIL), Map.ofEntries(Map.entry("direction", "CREDIT"),
                Map.entry("reasonCode", "IPO_CREDIT"), Map.entry("accountHolderId", ownHolderId(EMAIL)), Map.entry("brokerName", "ZERODHA"),
                Map.entry("assetType", "EQUITY"), Map.entry("stockCode", stock), Map.entry("stockName", stock), Map.entry("isin", isinFor(stock)),
                Map.entry("quantity", 1.0), Map.entry("unitCost", 100.0), Map.entry("movementDate", "2025-06-02"),
                Map.entry("allotmentOrTransferDate", "2025-06-02"))));
    }

    private static void ok(ResponseEntity<String> answer) {
        assertThat(answer.getStatusCode().is2xxSuccessful()).as(answer.getBody()).isTrue();
    }

    /** Every shipped card and profile is on file here, so a query for each would be many times this (W-688). */
    @Test
    void driftReports_whenEveryShippedFileIsOnFile_readThemAtOnce() {
        // When
        Map<String, Long> statements = statementsOf(List.of("/api/v1/admin/charges/charge-schedules/drift",
                "/api/v1/admin/charges/instrument-profiles/drift"));

        // Then
        assertThat(statements).allSatisfy((read, queries) -> assertThat(queries).as(read).isLessThan(DRIFT_QUERIES));
    }

    /** The overview reads both drift reports and five counts, never a query for each card (W-808). */
    @Test
    void overview_whenEveryShippedFileIsOnFile_readsThemAtOnce() {
        // When
        Map<String, Long> statements = statementsOf(List.of("/api/v1/admin/overview"));

        // Then
        assertThat(statements).allSatisfy((read, queries) -> assertThat(queries).as(read).isLessThan(2 * DRIFT_QUERIES));
    }

    /** Six trades of two stocks on six days: the rate cards, the stocks' events and each group's year are read once, not once a trade. */
    @Test
    void brokerImport_whenEveryTradeHasADayOfItsOwn_readsCardsEventsAndTheYearOnce() {
        // Given
        List<String> stocks = List.of("STOCK0", "STOCK1");
        Map<String, Object> start = Map.of("brokerName", "ZERODHA", "accountHolderId", ownHolderId(EMAIL), "startsOn", "2025-04-01");
        assertThat(call(HttpMethod.PUT, "/api/v1/me/portfolio/broker-import-starts", generateToken(EMAIL), start).getStatusCode().value())
                .isEqualTo(200);
        String[][] rows = IntStream.range(0, 6).mapToObj(row -> importedBuy(stocks.get(row % 2), LocalDate.of(2025, 6, 2).plusDays(row),
                "T" + row)).toArray(String[][]::new);
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();

        // When
        client.post().uri("/api/v1/me/portfolio/transactions/broker-imports").header("Authorization", "Bearer " + generateToken(EMAIL))
                .contentType(MediaType.MULTIPART_FORM_DATA).body(UploadForm.of("tradebook.xlsx", BrokerImportIntegrationTest.tradebook(rows))
                        .with("brokerName", "ZERODHA").with("accountHolderId", ownHolderId(EMAIL)).parts())
                .exchange().expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("6 recorded"));

        // Then — the broker's cards and the statutory ones; the file's events at once, and each stock's demergers by the gap check after
        // the file; a year for each stock's group
        assertThat(queriesNaming(statistics, "ChargeScheduleEntity")).isLessThanOrEqualTo(2);
        assertThat(queriesNaming(statistics, "CorporateActionEntity")).isEqualTo(1 + stocks.size());
        assertThat(queriesNaming(statistics, "ProfitAndLossEntity")).isEqualTo(2);
    }

    private static String[] importedBuy(String stock, LocalDate day, String tradeId) {
        return new String[] {stock, isinFor(stock), day.toString(), "NSE", "EQ", "EQ", "buy", "false", "10", "100", tradeId, "O" + tradeId,
            day + "T10:15:30"};
    }

    private static long queriesNaming(Statistics statistics, String entity) {
        return Arrays.stream(statistics.getQueries()).filter(query -> Pattern.compile("\\b" + entity + "\\b").matcher(query).find())
                .mapToLong(query -> statistics.getQueryStatistics(query).getExecutionCount()).sum();
    }

    /** A trade asks which of its stock's splits, bonuses and demergers are applied; one query answers for all of them (W-695). */
    @Test
    void trade_whenItsStockHasManyMoreActions_asksTheDatabaseNoMoreOften() {
        // Given — each stock's first buy performs its actions, all before the trades
        splits(STOCKS.getFirst(), FEW);
        splits(STOCKS.getLast(), FEW + ADDED);
        buy(STOCKS.getFirst(), 0);
        buy(STOCKS.getLast(), 0);

        // When
        long few = statementsOfABuy(STOCKS.getFirst());
        long many = statementsOfABuy(STOCKS.getLast());

        // Then
        assertThat(appliedCorporateActionRepository.findAll()).hasSize(FEW + FEW + ADDED);
        assertThat(many).as("queries of a buy, %d with few actions", few).isLessThanOrEqualTo(few + LATE_LOG_ROWS);
    }

    /** The buys' charges and prices, earlier sales and movements are read once for a sale, whatever the lots it takes (W-961). */
    @Test
    void sale_whenItTakesManyMoreLots_asksTheDatabaseNoMoreOften() {
        // Given — a lot for each day's buy; the first sale of each stock leaves a part-sold lot to read an earlier sale of
        IntStream.range(0, 1 + FEW).forEach(day -> buy(STOCKS.getFirst(), day));
        IntStream.range(0, 1 + ADDED).forEach(day -> buy(STOCKS.getLast(), day));
        statementsOfASale(STOCKS.getFirst(), 5);
        statementsOfASale(STOCKS.getLast(), 5);

        // When — every lot is sold whole
        long few = statementsOfASale(STOCKS.getFirst(), 10 * FEW + 5);
        long many = statementsOfASale(STOCKS.getLast(), 10 * ADDED + 5);

        // Then
        assertThat(portfolioRepository.findAll()).isEmpty();
        assertThat(many).as("queries of a sale, %d with few lots", few).isLessThanOrEqualTo(few + LATE_LOG_ROWS);
    }

    private long statementsOfASale(String stock, double quantity) {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        ok(tradeV2(trade(stock, "DELIVERY", "SELL", quantity, 1100, "2025-08-01")));
        return statistics.getPrepareStatementCount();
    }

    /** A first figure compares the year's regimes and computes each, from one read of the draft and its trades (W-697). */
    @Test
    void firstFigure_whenItComputesEachRegime_readsTheTradesOnce() {
        // Given
        String workspace = profileRoute + "/workspaces/2026";
        Map<String, Object> firstFigure = Map.of("label", "First figure", "grossPay", Map.of("amountInRupees", 1200000), "dueDate", "2027-07-31");
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        ResponseEntity<String> made = call(HttpMethod.POST, workspace + "/first-figure", generateToken(EMAIL), firstFigure);
        String draft = "/api/v1/me/tax/drafts/" + json(made).get("draftId").asString();

        // When
        statistics.clear();
        ResponseEntity<String> compared = call(HttpMethod.POST, draft + "/compare-regimes", generateToken(EMAIL), null);
        long readingOnce = statistics.getPrepareStatementCount();
        statistics.clear();
        ResponseEntity<String> answer = call(HttpMethod.POST, workspace + "/first-figure", generateToken(EMAIL), firstFigure);
        long queries = statistics.getPrepareStatementCount();

        // Then
        assertThat(compared.getStatusCode().value()).as(compared.getBody()).isEqualTo(200);
        assertThat(json(answer).get("figures").size()).as(answer.getBody()).isEqualTo((int) REGIMES_OF_A_YEAR);
        assertThat(queries).as("queries of a first figure, %d to compare the regimes", readingOnce)
                .isLessThan((1 + REGIMES_OF_A_YEAR) * readingOnce);
    }

    private void splits(String stock, int count) {
        for (int year = 0; year < count; year++) {
            CorporateActionEntity split = new CorporateActionEntity();
            split.setStockCode(stock);
            split.setStockName(stock);
            split.setType(CorporateActionType.STOCK_SPLIT);
            split.setAssetType(AssetType.EQUITY);
            split.setRecordDate(LocalDate.of(2001 + year, 6, 1));
            split.setExDate(LocalDate.of(2001 + year, 6, 1));
            split.setRatio("2:1");
            split.setPriority(1);
            corporateActionRepository.save(split);
        }
    }

    private long statementsOfABuy(String stock) {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        buy(stock, 1);
        return statistics.getPrepareStatementCount();
    }

    private static void assertNoMoreQueries(Map<String, Long> few, Map<String, Long> many) {
        assertThat(few).allSatisfy((read, queries) -> assertThat(many.get(read)).as("queries of %s, %d before", read, queries)
                .isLessThanOrEqualTo(queries + LATE_LOG_ROWS));
    }

    private void buyOnDays(int from, int to) {
        for (int day = from; day < to; day++) {
            buy("INFY", day);
        }
    }

    private void buy(String stock, int day) {
        ResponseEntity<String> answer = tradeV2(trade(stock, "DELIVERY", "BUY", 10, 1000, LocalDate.of(2025, 6, 2).plusDays(day).toString()));
        assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(200);
    }

    private Map<String, Long> statementsPerRead() {
        return statementsOf(Stream.concat(READS.stream(), Stream.of(heldAssets)).toList());
    }

    private Map<String, Long> statementsOf(List<String> reads) {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        Map<String, Long> statements = new LinkedHashMap<>();
        for (String read : reads) {
            statistics.clear();
            ResponseEntity<String> answer = call(HttpMethod.GET, read, admin(), null);
            assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(200);
            statements.put(read, statistics.getPrepareStatementCount());
        }
        return statements;
    }
}
