package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.integration.portfolio.BrokerImportRoundTripIntegrationTest.rows;
import static com.thiru.wealthlens.integration.portfolio.BrokerImportRoundTripIntegrationTest.workbook;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.model.DemergerDetail;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.testsupport.UploadForm;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

class BrokerImportPerKeyEquivalenceIntegrationTest extends AbstractIntegrationTest {

    private static final String ROW_USER = "import-equivalence-row@example.com";
    private static final String FILE_USER = "import-equivalence-file@example.com";
    private static final String ADMIN_USER = "import-equivalence-admin@example.com";
    private static final String AUDIT = "id,email,account_holder_id,created_at,updated_at,created_by,updated_by,version";
    private static final Set<String> EMBEDDED_JSON = Set.of("realised_profits_json", "corporate_actions_json",
            "applied_corporate_actions_json", "buy_charge_breakup_json", "sell_charge_breakup_json", "order_time_quantities_json", "improvements_json");
    private static final JsonMapper JSON = JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

    private Account rowAccount;
    private Account fileAccount;

    @BeforeEach
    void prepareUsersAndCharges() {
        rowAccount = new Account(generateToken(ROW_USER), ownHolderId(ROW_USER));
        fileAccount = new Account(generateToken(FILE_USER), ownHolderId(FILE_USER));
        String admin = generateToken(ADMIN_USER, "SUPER_USER");
        client.post().uri("/api/v1/admin/charges/seed").header("Authorization", "Bearer " + admin).exchange().expectStatus().isEqualTo(200);
        List<Map<String, String>> aliases = IntStream.range(0, 5).mapToObj(index -> "PRB" + index)
                .map(stock -> Map.of("kind", "ISIN", "value", isin(stock), "stockCode", stock)).toList();
        putOnFile(aliases);
    }

    @Test
    void importTrades_whenRowsSpanFiveStocks_recordsWhatTheRowRouteRecords() throws IOException, InterruptedException {
        List<String[]> trades = rows(0, 40);
        compareZerodha(trades);
        assertThat(chargeRows(FILE_USER)).hasSize(trades.size()).anyMatch(charge -> charge.path("lines").size() > 0);
    }

    @Test
    void importTrades_whenAnInOrderFileFollowsEarlierHistory_recordsWhatTheRowRouteRecords() throws IOException, InterruptedException {
        compareZerodha(rows(0, 40));
        compareZerodha(rows(40, 40));
    }

    @Test
    void importTrades_whenRowsAreOutOfOrderAndOneBackfillsHistory_recordsWhatTheRowRouteRecords() throws IOException, InterruptedException {
        String[] history = equity("PRB0", "2025-06-15", "buy", "10", "100", "H1");
        recordRow(rowAccount, history, "ZERODHA", null);
        recordRow(fileAccount, history, "ZERODHA", null);

        // The file's first row executes last. Sorting still leaves the early buy before existing history.
        compareZerodha(List.of(equity("PRB0", "2025-06-20", "sell", "6", "120", "L2"),
                equity("PRB0", "2025-06-10", "buy", "5", "80", "L1")));
    }

    @Test
    void importTrades_whenASplitFallsBetweenTrades_recordsWhatTheRowRouteRecords() throws IOException, InterruptedException {
        CorporateActionEntity split = action(CorporateActionType.STOCK_SPLIT);
        split.setRatio("2:1");
        corporateActionRepository.save(split);

        // The sale requires the ten original shares to split into twenty.
        compareZerodha(List.of(equity("PRB0", "2025-06-30", "buy", "10", "100", "S1"),
                equity("PRB0", "2025-07-04", "sell", "15", "60", "S2")));
    }

    @Test
    void importTrades_whenAnIntradayPairSquaresOff_recordsWhatTheRowRouteRecords() throws IOException, InterruptedException {
        putOnFile(List.of(Map.of("kind", "BROKER_SYMBOL", "brokerName", "FYERS", "value", "PRB0", "stockCode", "PRB0")));
        String[] buy = equity("PRB0", "2025-05-02", "buy", "5", "100", "I1");
        String[] sell = equity("PRB0", "2025-05-02", "sell", "5", "120", "I2");
        buy[12] = "2025-05-02T10:00:00";
        sell[12] = "2025-05-02T11:00:00";
        recordRow(rowAccount, buy, "FYERS", "Intraday");
        recordRow(rowAccount, sell, "FYERS", "Intraday");
        byte[] file = BrokerImportIntegrationTest.fyers(
                fyersRow("02 May 2025, 10:00:00 AM", "BUY", "100.00", "500.00", "I1"),
                fyersRow("02 May 2025, 11:00:00 AM", "SELL", "120.00", "600.00", "I2"));

        importFile("FYERS", "tradebook.csv", file, 2);
        assertEquivalent();
        assertThat(tableRows("portfolio.assets", FILE_USER, "buy_transaction_ids_json,sell_transaction_ids_json")).isEmpty();
    }

    @Test
    void importTrades_whenASaleConsumesLotsFromTwoFinancialYears_recordsWhatTheRowRouteRecords() throws IOException, InterruptedException {
        compareZerodha(List.of(equity("PRB0", "2025-03-31", "buy", "5", "100", "Y1"),
                equity("PRB0", "2025-04-01", "buy", "5", "110", "Y2"), equity("PRB0", "2025-04-02", "sell", "7", "125", "Y3")));
        assertThat(tableRows("portfolio.trade_outcomes", FILE_USER, "source_buy_lot_id,source_sell_transaction_id")).hasSize(2);
    }

    @Test
    void importTrades_whenParentAndChildTradeAfterADemerger_recordsWhatTheRowRouteRecords() throws IOException, InterruptedException {
        CorporateActionEntity demerger = action(CorporateActionType.DEMERGER);
        DemergerDetail detail = new DemergerDetail();
        detail.setDemergerRatio("1:2");
        detail.setDemergerPriceRatio("80:20");
        detail.setMainStockCode("PRB0");
        detail.setMainStockName("PRB0");
        DemergerDetail.DemergerStock child = new DemergerDetail.DemergerStock();
        child.setStockCode("PRB1");
        child.setStockName("PRB1");
        detail.setDemergerStocks(List.of(child));
        demerger.setDemergerDetail(detail);
        demerger.setAllotmentDate(LocalDate.of(2025, 7, 3));
        corporateActionRepository.save(demerger);

        compareZerodha(List.of(equity("PRB0", "2025-06-30", "buy", "10", "100", "D1"),
                equity("PRB0", "2025-07-04", "sell", "2", "90", "D2"), equity("PRB1", "2025-07-05", "sell", "2", "30", "D3")));
    }

    private void compareZerodha(List<String[]> trades) throws IOException, InterruptedException {
        trades.stream().sorted(Comparator.comparing(row -> row[12])).forEach(row -> recordRow(rowAccount, row, "ZERODHA", null));
        importFile("ZERODHA", "tradebook.xlsx", workbook(trades), trades.size());
        assertEquivalent();
    }

    private static void recordRow(Account account, String[] row, String broker, String product) {
        Map<String, Object> request = new HashMap<>();
        request.put("stockCode", row[0]);
        request.put("stockName", row[0]);
        request.put("isin", row[1]);
        request.put("exchangeName", row[3]);
        request.put("brokerName", broker);
        request.put("accountHolderId", account.holder());
        request.put("assetType", "EQUITY");
        request.put("transactionType", row[6].toUpperCase(Locale.ROOT));
        request.put("quantity", Double.parseDouble(row[8]));
        request.put("price", Double.parseDouble(row[9]));
        request.put("transactionDate", row[2]);
        request.put("orderId", row[11]);
        request.put("tradeNature", product == null ? "DELIVERY" : "INTRADAY");
        request.put("product", product);
        client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + account.token())
                .contentType(MediaType.APPLICATION_JSON).body(request).exchange().expectStatus().isEqualTo(200);
    }

    private void importFile(String broker, String filename, byte[] content, int count) throws IOException, InterruptedException {
        String json = JSON.writeValueAsString(Map.of("brokerName", broker, "accountHolderId", fileAccount.holder(), "startsOn", "2025-03-01"));
        HttpRequest start = HttpRequest.newBuilder(URI.create(serverUrl
                        + "/api/v1/me/portfolio/broker-import-starts"))
                .header("Authorization", "Bearer " + fileAccount.token()).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(json)).build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> response = client.send(start, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as(response::body).isEqualTo(200);
        }
        Integer timedBefore = new JdbcTemplate(postgresDataSource).queryForObject(
                "SELECT count(*) FROM portfolio.transactions WHERE email = ? AND order_execution_time IS NOT NULL", Integer.class, FILE_USER);
        UploadForm form = UploadForm.of(filename, content).with("brokerName", broker).with("accountHolderId", fileAccount.holder());
        if ("FYERS".equals(broker)) {
            form.with("exchangeName", "NSE");
        }
        String answer = client.post().uri("/api/v1/me/portfolio/transactions/broker-imports")
                .header("Authorization", "Bearer " + fileAccount.token()).contentType(MediaType.MULTIPART_FORM_DATA).body(form.parts())
                .exchange().expectStatus().isEqualTo(200).expectBody(String.class).returnResult().getResponseBody();
        assertThat(answer).contains(count + " recorded, 0 already recorded");
        Integer timed = new JdbcTemplate(postgresDataSource).queryForObject(
                "SELECT count(*) FROM portfolio.transactions WHERE email = ? AND order_execution_time IS NOT NULL", Integer.class, FILE_USER);
        assertThat(timed - timedBefore).as("file rows that kept their execution time").isEqualTo(count);
    }

    private static CorporateActionEntity action(CorporateActionType type) {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setStockCode("PRB0");
        action.setStockName("PRB0");
        action.setAssetType(AssetType.EQUITY);
        action.setType(type);
        action.setExDate(LocalDate.of(2025, 7, 1));
        action.setRecordDate(LocalDate.of(2025, 7, 1));
        action.setPriority(1);
        return action;
    }

    private static String isin(String stock) {
        return "INE00" + stock.charAt(stock.length() - 1) + "P01011";
    }

    private static String[] equity(String stock, String date, String side, String quantity, String price, String order) {
        return new String[] {stock, isin(stock), date, "NSE", "EQ", "EQ", side, "false", quantity, price, "T" + order, order,
            date + "T10:15:30"};
    }

    private static String[] fyersRow(String time, String side, String price, String total, String order) {
        return new String[] {"PRB0", "PRB0", time, side, "Intraday", "5.00", price, total, "Equity",
            "=\"" + order + "\"", "=\"OMS" + order + "\""};
    }

    private void assertEquivalent() {
        // The row route cannot carry an execution time (AssetRequest.orderExecutionDateTime is @JsonIgnore); importFile checks the file's.
        assertTable("portfolio.transactions",
                "idempotency_key,trade_fingerprint,submitted_at,source_temp_transaction_id,source_lot_id,order_execution_time");
        assertTable("portfolio.assets", "buy_transaction_ids_json,sell_transaction_ids_json");
        assertThat(outcomes(FILE_USER)).as("portfolio.trade_outcomes with source buys").containsExactlyInAnyOrderElementsOf(outcomes(ROW_USER));
        assertTable("portfolio.profit_and_loss", "");
        assertTable("portfolio.holding_corrections", "recorded_at");
        assertThat(chargeRows(FILE_USER)).as("user charges with lines and amounts by code").containsExactlyInAnyOrderElementsOf(chargeRows(ROW_USER));
    }

    private List<JsonNode> outcomes(String email) {
        // Each account generates its own entry ids. Compare the linked buy and leave dangling ids visible.
        return new JdbcTemplate(postgresDataSource).queryForList("""
                SELECT ((to_jsonb(o) - string_to_array(?, ',')) || jsonb_build_object('source_buy_entry_id',
                        CASE WHEN b.id IS NULL THEN to_jsonb(o.source_buy_entry_id)
                             ELSE jsonb_build_array(b.stock_code, b.transaction_date, b.order_id, b.price, b.quantity, b.transaction_type) END))::text
                FROM portfolio.trade_outcomes o
                LEFT JOIN portfolio.transactions b ON b.id = o.source_buy_entry_id AND b.email = o.email
                WHERE o.email = ?
                """, String.class, AUDIT + ",source_buy_lot_id,source_sell_transaction_id", email).stream()
                .map(BrokerImportPerKeyEquivalenceIntegrationTest::normalize).toList();
    }

    private void assertTable(String table, String metadata) {
        assertThat(tableRows(table, FILE_USER, metadata)).as(table).containsExactlyInAnyOrderElementsOf(tableRows(table, ROW_USER, metadata));
    }

    private List<JsonNode> tableRows(String table, String email, String metadata) {
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        return jdbc.queryForList("SELECT (to_jsonb(r) - string_to_array(?, ','))::text FROM " + table + " r WHERE email = ?",
                        String.class, AUDIT + "," + metadata, email).stream()
                .map(BrokerImportPerKeyEquivalenceIntegrationTest::normalize).toList();
    }

    private List<JsonNode> chargeRows(String email) {
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        return jdbc.queryForList("""
                SELECT ((to_jsonb(c) - string_to_array(?, ',')) || jsonb_build_object(
                    'lines', COALESCE((SELECT jsonb_agg(to_jsonb(line) - 'user_charge_id' ORDER BY line.line_order)
                                       FROM portfolio.user_charge_lines line WHERE line.user_charge_id = c.id), '[]'::jsonb),
                    'amountByCode', COALESCE((SELECT jsonb_object_agg(amount.charge_code, amount.amount)
                                              FROM portfolio.user_charge_amounts amount WHERE amount.user_charge_id = c.id), '{}'::jsonb)
                ))::text FROM portfolio.user_charges c WHERE c.email = ?
                """, String.class, AUDIT + ",transaction_id,computed_on", email).stream()
                .map(BrokerImportPerKeyEquivalenceIntegrationTest::normalize).toList();
    }

    private static JsonNode normalize(String storedRow) {
        ObjectNode row = (ObjectNode) JSON.readTree(storedRow);
        for (String column : EMBEDDED_JSON) {
            JsonNode embedded = row.path(column);
            if (embedded.isString()) {
                row.set(column, JSON.readTree(embedded.asString()));
            }
        }
        removeUpdateTimes(row);
        // The two routes store "none" differently in two columns today (a demerged lot's order times, a part-sold lot's charge
        // breakup): one writes null, the other an empty list or map. Same meaning; compared as null.
        row.propertyNames().stream().filter(column -> row.get(column).isContainer() && row.get(column).isEmpty()).toList()
                .forEach(row::putNull);
        return row;
    }

    private static void removeUpdateTimes(JsonNode node) {
        if (node instanceof ObjectNode object) {
            object.remove("lastUpdatedTime");
            // An embedded copy of a corporate action carries the action's own audit, stamped by whichever user performed it last.
            object.remove("auditMetadata");
        }
        node.forEach(BrokerImportPerKeyEquivalenceIntegrationTest::removeUpdateTimes);
    }

    private record Account(String token, String holder) {
    }
}
