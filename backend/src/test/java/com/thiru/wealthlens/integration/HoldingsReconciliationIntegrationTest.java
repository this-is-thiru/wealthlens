package com.thiru.wealthlens.integration;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;

import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * A Fyers holdings statement set beside the caller's open lots through the route (W-355a, D-1181). The statement is built here in
 * the layout the owner's sample shows, with made-up names, ISINs and figures; the lots come in through V2, as a person's would.
 */
class HoldingsReconciliationIntegrationTest extends AbstractIntegrationTest {

    /** The codes these tests trade, so each trade carries an ISIN (W-522). */
    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("GAMMA");
    }

    private static final String USER = "holdings-reconciliation@example.com";
    private static final String ADMIN = "holdings-reconciliation-admin@example.com";
    private static final String HOLDER = "Holder One";
    private static final String ROUTE = "/api/v1/me/portfolio/holdings/reconciliations";

    @BeforeEach
    void registerTheInstruments() {
        given().header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(ContentType.JSON)
                .body(Map.of("aliases", List.of(alias("INE000A01011", "ACME"), alias("INE000B01011", "BETA"))))
                .post("/api/v1/admin/portfolio/instrument-aliases").then().statusCode(200);
    }

    @Test
    void reconcile_whenTheAppIsBehindAndAheadOfTheStatement_answersEachLineAndTheDatesThatSayWhy() {
        // Given — ACME 10 in both; BETA 4 at the broker, 3 in the app; ZETA unregistered; GAMMA in the app only, one of its buys
        // after the statement's 01/11/2026
        buyThroughV2("ACME", 10, 100, "2026-06-01");
        buyThroughV2("BETA", 3, 200, "2026-05-01");
        buyThroughV2("GAMMA", 5, 50, "2026-04-01");
        buyThroughV2("GAMMA", 1, 56, "2026-11-15");
        byte[] statement = fyers("NSE:ACME-EQ,10.00,100.00,\"1,000.00\",0.00,0.00,0.00,0.00,INE000A01011",
                "NSE:BETA-EQ,4.00,190.00,760.00,0.00,0.00,0.00,0.00,INE000B01011",
                "NSE:ZETA-EQ,1.00,10.00,10.00,0.00,0.00,0.00,0.00,INE000Z01011");

        // When
        ValidatableResponse answer = reconcile(statement, "FYERS").statusCode(200);

        // Then — GAMMA's average (5 × 50 + 1 × 56) ÷ 6 = 51
        answer.body("statementDate", equalTo("2026-11-01"))
                .body("recordedThrough", equalTo("2026-11-15"))
                .body("tradeDatesAfterStatement", contains("2026-11-15"))
                .body("lines.status", contains("EQUAL", "QUANTITY_DIFFERS", "UNREGISTERED", "ONLY_IN_APP"))
                .body("lines.stockCode", contains("ACME", "BETA", null, "GAMMA"))
                .body("lines[0].app.averagePrice", equalTo(100.0f))
                .body("lines[0].app.replayedQuantity", equalTo(10.0f))
                .body("lines[0].app.lastTrade", equalTo("2026-06-01"))
                .body("lines[1].quantityGap", equalTo(1.0f))
                .body("lines[1].broker.averagePrice", equalTo(190.0f))
                .body("lines[2].app", nullValue())
                .body("lines[2].broker.isin", equalTo("INE000Z01011"))
                .body("lines[3].broker", nullValue())
                .body("lines[3].app.openQuantity", equalTo(6.0f))
                .body("lines[3].app.replayedQuantity", equalTo(6.0f))
                .body("lines[3].app.averagePrice", equalTo(51.0f))
                .body("lines[3].quantityGap", equalTo(-6.0f));
    }

    @Test
    void reconcile_whenTheStatementIsMalformedOrNotTheNamedBrokers_refusesItNamingWhy() {
        // Given
        byte[] fractional = fyers("NSE:ACME-EQ,1.50,100.00,150.00,0.00,0.00,0.00,0.00,INE000A01011");

        // When / Then — the header is line 4, so the holding is line 5; Upstox's statement is a workbook, not this CSV
        reconcile(fractional, "FYERS").statusCode(400).body("detail", containsString("Row 5, Qty:"));
        reconcile(fractional, "UPSTOX").statusCode(400).body("detail", containsString("not an .xlsx workbook"));
    }

    @Test
    void reconcile_whenStatementCarriesRetiredIsinAfterSplit_keepsStatusAndReportsIsinNotice() {
        // Given — ACME moved from INE000A01011 to INE000A01029 on 2026-06-01; statement is dated 2026-11-01 but still prints old ISIN
        Map<String, Object> change = new HashMap<>();
        change.put("stockCode", "ACME");
        change.put("stockName", "Acme Ltd");
        change.put("type", "ISIN_CHANGE");
        change.put("assetType", "EQUITY");
        change.put("recordDate", "2026-06-01");
        change.put("exDate", "2026-06-01");
        change.put("toIsin", "INE000A01029");
        given().header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(ContentType.JSON)
                .body(change).post("/api/v1/admin/corporate-actions").then().statusCode(200);

        buyThroughV2("ACME", 10, 100, "2026-06-05");
        byte[] statement = fyers("NSE:ACME-EQ,10.00,100.00,\"1,000.00\",0.00,0.00,0.00,0.00,INE000A01011");

        // When / Then
        reconcile(statement, "FYERS").statusCode(200)
                .body("lines[0].status", equalTo("EQUAL"))
                .body("lines[0].isinNotice", containsString("INE000A01011"))
                .body("lines[0].isinNotice", containsString("2026-11-01"))
                .body("lines[0].isinNotice", containsString("INE000A01029"));
    }

    @Test
    void reconcile_whenAKeyHasAnOpenPendingRow_namesPendingRow() {
        // Given — 10 ACME held, a pending row of the key, and a statement claiming 12
        buyThroughV2("ACME", 10, 100, "2026-06-01");
        pendingRow("ACME", 2, 100);
        byte[] statement = fyers("NSE:ACME-EQ,12.00,100.00,\"1,200.00\",0.00,0.00,0.00,0.00,INE000A01011");

        // When / Then
        reconcile(statement, "FYERS").statusCode(200)
                .body("lines[0].likelyCauses", contains("PENDING_ROW"));
    }

    @Test
    void reconcile_whenTheKeyHoldsAFlowlessTrade_namesV1OrFlowlessTrade() {
        // Given — 10 ACME held, the buy stored before trades named their flow, and a statement claiming 12
        buyThroughV2("ACME", 10, 100, "2026-06-01");
        transactionRepository.findByEmail(USER).stream()
                .filter(row -> row.getTransactionType() == TransactionType.BUY)
                .findFirst().ifPresent(buy -> {
                    buy.setTradeFlow(null);
                    transactionRepository.save(buy);
                });
        byte[] statement = fyers("NSE:ACME-EQ,12.00,100.00,\"1,200.00\",0.00,0.00,0.00,0.00,INE000A01011");

        // When / Then
        reconcile(statement, "FYERS").statusCode(200)
                .body("lines[0].likelyCauses", contains("V1_OR_FLOWLESS_TRADE"));
    }

    @Test
    void reconcile_whenASplitOfTheStockIsNotApplied_namesActionNotApplied() {
        // Given — 10 ACME held, an unapplied 2:1 split with ex-date in the past, and a statement claiming 20
        buyThroughV2("ACME", 10, 100, "2026-06-01");
        Map<String, Object> split = new HashMap<>();
        split.put("stockCode", "ACME");
        split.put("stockName", "Acme Ltd");
        split.put("type", "STOCK_SPLIT");
        split.put("assetType", "EQUITY");
        split.put("recordDate", "2026-06-10");
        split.put("exDate", "2026-06-10");
        split.put("ratio", "2:1");
        given().header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(ContentType.JSON)
                .body(split).post("/api/v1/admin/corporate-actions").then().statusCode(200);
        byte[] statement = fyers("NSE:ACME-EQ,20.00,100.00,\"2,000.00\",0.00,0.00,0.00,0.00,INE000A01011");

        // When / Then
        reconcile(statement, "FYERS").statusCode(200)
                .body("lines[0].likelyCauses", contains("ACTION_NOT_APPLIED"));
    }

    @Test
    void reconcile_whenTheSharesWereAllottedAndNeverBought_namesActionNotApplied() {
        // Given — 10 ACME allotted in an IPO, an unapplied 2:1 split after it, and a statement claiming 20
        Map<String, Object> allotment = new HashMap<>();
        allotment.put("brokerName", "FYERS");
        allotment.put("accountHolderId", holderId(USER, HOLDER));
        allotment.put("assetType", "EQUITY");
        allotment.put("stockCode", "ACME");
        allotment.put("stockName", "Acme Ltd");
        allotment.put("isin", "INE000A01011");
        allotment.put("direction", "CREDIT");
        allotment.put("reasonCode", "IPO_CREDIT");
        allotment.put("quantity", 10.0);
        allotment.put("movementDate", "2026-06-01");
        allotment.put("unitCost", 100.0);
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON).body(allotment)
                .post("/api/v1/me/portfolio/movements").then().statusCode(201);
        given().header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(ContentType.JSON)
                .body(Map.of("stockCode", "ACME", "stockName", "Acme Ltd", "type", "STOCK_SPLIT", "assetType", "EQUITY",
                        "recordDate", "2026-06-10", "exDate", "2026-06-10", "ratio", "2:1"))
                .post("/api/v1/admin/corporate-actions").then().statusCode(200);
        byte[] statement = fyers("NSE:ACME-EQ,20.00,100.00,\"2,000.00\",0.00,0.00,0.00,0.00,INE000A01011");

        // When / Then
        reconcile(statement, "FYERS").statusCode(200)
                .body("lines[0].likelyCauses", contains("ACTION_NOT_APPLIED"));
    }

    @Test
    void reconcile_whenTheSplitPredatesTheFirstBuy_doesNotNameActionNotApplied() {
        // Given — a 2:1 split ex 2026-06-10, ACME first bought after it on 2026-06-20 (10), and a statement claiming 20
        buyThroughV2("ACME", 10, 100, "2026-06-20");
        Map<String, Object> split = new HashMap<>();
        split.put("stockCode", "ACME");
        split.put("stockName", "Acme Ltd");
        split.put("type", "STOCK_SPLIT");
        split.put("assetType", "EQUITY");
        split.put("recordDate", "2026-06-10");
        split.put("exDate", "2026-06-10");
        split.put("ratio", "2:1");
        given().header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(ContentType.JSON)
                .body(split).post("/api/v1/admin/corporate-actions").then().statusCode(200);
        byte[] statement = fyers("NSE:ACME-EQ,20.00,100.00,\"2,000.00\",0.00,0.00,0.00,0.00,INE000A01011");

        // When / Then — the split never applied to this key; the statement holds 20 against a replay of 10
        reconcile(statement, "FYERS").statusCode(200)
                .body("lines[0].likelyCauses", contains("TRANSFER_NOT_RECORDED"));
    }

    @Test
    void reconcile_whenNothingElseExplainsTheGap_namesTransferNotRecorded() {
        // Given — 10 ACME held and a statement claiming 12, with no pending row, flowless trade or unapplied action
        buyThroughV2("ACME", 10, 100, "2026-06-01");
        byte[] statement = fyers("NSE:ACME-EQ,12.00,100.00,\"1,200.00\",0.00,0.00,0.00,0.00,INE000A01011");

        // When / Then
        reconcile(statement, "FYERS").statusCode(200)
                .body("lines[0].likelyCauses", contains("TRANSFER_NOT_RECORDED"));
    }

    @Test
    void reconcile_whenTheAppHoldsMoreWithNoCause_isUnexplained() {
        // Given — 10 ACME held and the statement lists it nowhere
        buyThroughV2("ACME", 10, 100, "2026-06-01");
        byte[] statement = fyers("NSE:BETA-EQ,1.00,10.00,10.00,0.00,0.00,0.00,0.00,INE000B01011");

        // When / Then
        reconcile(statement, "FYERS").statusCode(200)
                .body("lines.status", contains("ONLY_AT_BROKER", "ONLY_IN_APP"))
                .body("lines[1].likelyCauses", contains("UNEXPLAINED"));
    }

    @Test
    void reconcile_whenTheKeyMatches_givesNoCause() {
        // Given — 10 ACME held and a statement claiming 10
        buyThroughV2("ACME", 10, 100, "2026-06-01");
        byte[] statement = fyers("NSE:ACME-EQ,10.00,100.00,\"1,000.00\",0.00,0.00,0.00,0.00,INE000A01011");

        // When / Then
        reconcile(statement, "FYERS").statusCode(200)
                .body("lines[0].status", equalTo("EQUAL"))
                .body("lines[0].likelyCauses", Matchers.empty());
    }

    private void pendingRow(String stockCode, double quantity, double price) {
        TransactionEntity temp =
                new TransactionEntity();
        temp.setEmail(USER);
        temp.setAccountHolderId(holderId(USER, HOLDER));
        temp.setStockCode(stockCode);
        temp.setStockName(stockCode + " Ltd");
        temp.setBrokerName(BrokerName.FYERS);
        temp.setAssetType(AssetType.EQUITY);
        temp.setTransactionType(TransactionType.BUY);
        temp.setQuantity(quantity);
        temp.setPrice(price);
        temp.setTransactionDate(LocalDate.of(2026, 6, 1));
        savePendingTemporary(temp);
    }

    private ValidatableResponse reconcile(byte[] statement, String broker) {
        return given().header("Authorization", "Bearer " + generateToken(USER)).multiPart("file", "holdings.csv", statement)
                .multiPart("brokerName", broker).multiPart("accountHolderId", holderId(USER, HOLDER)).post(ROUTE).then();
    }

    private static byte[] fyers(String... holdings) {
        return ("Report Title,Holding statements report\nDate,01/11/2026\n\n"
                + "Name,Qty,Buy price,Invested value,Current value,Unrealised P&L,Unrealised P&L %,Previous close,ISIN\n"
                + String.join("\n", holdings) + "\n").getBytes(StandardCharsets.UTF_8);
    }

    private void buyThroughV2(String stockCode, double quantity, double price, String date) {
        Map<String, Object> trade = new HashMap<>();
        trade.put("stockCode", stockCode);
        trade.put("stockName", stockCode + " Ltd");
        trade.put("exchangeName", "NSE");
        trade.put("brokerName", "FYERS");
        trade.put("accountHolderId", holderId(USER, HOLDER));
        trade.put("assetType", "EQUITY");
        trade.put("transactionType", "BUY");
        trade.put("quantity", quantity);
        trade.put("price", price);
        trade.put("transactionDate", date);
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON).body(trade)
                .post("/api/v1/me/portfolio/transaction/v2").then().statusCode(200);
    }

    private static Map<String, Object> alias(String isin, String stockCode) {
        Map<String, Object> alias = new HashMap<>();
        alias.put("kind", "ISIN");
        alias.put("brokerName", null);
        alias.put("value", isin);
        alias.put("stockCode", stockCode);
        return alias;
    }
}
