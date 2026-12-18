package com.thiru.wealthlens.integration;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.service.PortfolioService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * End-to-end tests for {@code /api/v1/me/portfolio/pending-trades}: unified listing, all four resolutions, idempotency,
 * group resolution, and release (W-540b2, C1, R2 – R5).
 */
class PendingTradeIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "pending-trades@example.com";

    @Autowired
    private HeldTradeService heldTradeService;

    @Autowired
    private PortfolioService portfolioService;

    @BeforeEach
    void registerTestInstruments() {
        registerIsins("INFY", "TCS", "BAJAJ");
    }

    @Test
    void list_returnsBothHeldAndAwaitingCorporateActionRowsInOnePage() throws IOException, InterruptedException {
        // Given — one held row and one awaiting-CA row in portfolio.pending_trades
        savePending("INFY", PendingReasonCode.RESEMBLES_RECORDED, "broker-trade:k1", TransactionType.BUY, 2, 1500.0,
                LocalDate.of(2025, 5, 1));
        savePending("TCS", PendingReasonCode.AWAITING_CORPORATE_ACTION, null, TransactionType.BUY, 1, 3500.0,
                LocalDate.of(2025, 5, 2));

        // When
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + RestAssured.port + "/api/v1/me/portfolio/pending-trades"))
                .header("Authorization", "Bearer " + generateToken(USER)).GET().build();
        HttpResponse<String> res = HttpClient.newHttpClient().send(req, HttpResponse.BodyHandlers.ofString());

        // Then
        assertThat(res.statusCode()).isEqualTo(200);
        JsonPath page = JsonPath.from(res.body());
        assertThat(page.getList("content")).hasSize(2);
        assertThat(page.getString("content[0].stockCode")).isEqualTo("INFY");
        assertThat(page.getString("content[0].reasonCode")).isEqualTo("RESEMBLES_RECORDED");
        assertThat(page.getString("content[1].stockCode")).isEqualTo("TCS");
        assertThat(page.getString("content[1].reasonCode")).isEqualTo("AWAITING_CORPORATE_ACTION");
    }

    @Test
    void release_whenAnImportedSaleIsStillShort_updatesTheNumbersAndLeavesItPending() {
        // Given — a 4-share sale with no holding, and stale quantities on its held row
        PendingTradeEntity sale = savePending("INFY", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:short-sale",
                TransactionType.SELL, 4, 150.0, LocalDate.of(2025, 5, 2));

        // When
        given().header("Authorization", "Bearer " + generateToken(USER))
                .post("/api/v1/me/portfolio/pending-trades/release").then().statusCode(200)
                .body("stillPending", equalTo(List.of(sale.getId())));

        // Then
        PendingTradeEntity current = pendingTradeRepository.findById(sale.getId()).orElseThrow();
        assertThat(current.getStatus()).isEqualTo(PendingTradeStatus.PENDING);
        assertThat(current.getReason()).isEqualTo("0 held on 2025-05-02, 4 sold");
        assertThat(transactionRepository.findByEmail(USER)).isEmpty();
    }

    @Test
    void recordHeldTrade_whenTheRowIsAlreadyResolved_namesThePendingTrade() {
        // Given — a sale the owner already dropped
        PendingTradeEntity sale = savePending("INFY", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:dropped-sale",
                TransactionType.SELL, 4, 150.0, LocalDate.of(2025, 5, 2));
        sale.setStatus(PendingTradeStatus.NOT_A_TRADE);
        pendingTradeRepository.save(sale);

        // When
        PortfolioService.HeldTradeAttempt attempt =
                portfolioService.recordHeldTrade(UserMail.from(USER), sale, HeldTradeService.asRequest(sale));

        // Then
        assertThat(attempt.answer()).isEqualTo("Pending trade " + sale.getId() + " was already resolved");
        assertThat(attempt.recorded()).isFalse();
        assertThat(pendingTradeRepository.findById(sale.getId()).orElseThrow().getStatus()).isEqualTo(PendingTradeStatus.NOT_A_TRADE);
        assertThat(transactionRepository.findByEmail(USER)).isEmpty();
    }

    @Test
    void resolve_whenAnImportedSaleStillExceedsHolding_refusesWithItsDatedQuantities() {
        // Given
        PendingTradeEntity sale = savePending("INFY", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:short-sale",
                TransactionType.SELL, 4, 150.0, LocalDate.of(2025, 5, 2));

        // When / Then
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(Map.of("resolution", "RECORD"))
                .post("/api/v1/me/portfolio/pending-trades/" + sale.getId() + "/resolution").then().statusCode(400)
                .body("detail", containsString("0 held on 2025-05-02, 4 sold"));
        assertThat(pendingTradeRepository.findById(sale.getId()).orElseThrow().getStatus()).isEqualTo(PendingTradeStatus.PENDING);
        assertThat(transactionRepository.findByEmail(USER)).isEmpty();
    }

    @Test
    void record_whenAnOpeningOnlyPartlyCoversAHeldSale_updatesItsNumbers() {
        // Given — 4 sold without any holding, followed by a 7-share buy waiting behind it.
        PendingTradeEntity sale = savePending("INFY", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:short-sale",
                TransactionType.SELL, 4, 150.0, LocalDate.of(2025, 5, 2));
        PendingTradeEntity buy = savePending("INFY", PendingReasonCode.WAITING_BEHIND, "broker-trade:waiting-buy",
                TransactionType.BUY, 7, 120.0, LocalDate.of(2025, 5, 3));
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(Map.of("resolution", "RECORD"))
                .post("/api/v1/me/portfolio/pending-trades/" + buy.getId() + "/resolution").then().statusCode(400)
                .body("detail", containsString("waits behind an earlier INFY row"));

        // When
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(Map.ofEntries(Map.entry("stockCode", "INFY"), Map.entry("isin", isinFor("INFY")),
                        Map.entry("brokerName", "ZERODHA"), Map.entry("direction", "CREDIT"),
                        Map.entry("reasonCode", "OPENING_POSITION"), Map.entry("movementDate", "2025-05-01"),
                        Map.entry("acquisitionDate", "2025-04-01"), Map.entry("acquisitionDateBound", "EXACT"),
                        Map.entry("acquisitionMode", "PURCHASE"), Map.entry("quantity", 2), Map.entry("unitCost", 100)))
                .post("/api/v1/me/portfolio/movements").then().statusCode(201);

        // Then — the full sale stays pending against 2 shares, and the later buy still waits.
        assertThat(transactionRepository.findByEmail(USER)).isEmpty();
        PendingTradeEntity held = pendingTradeRepository.findById(sale.getId()).orElseThrow();
        assertThat(held.getStatus()).isEqualTo(PendingTradeStatus.PENDING);
        assertThat(held.getReasonCode()).isEqualTo(PendingReasonCode.EXCEEDS_HOLDING);
        assertThat(held.getReason()).isEqualTo("2 held on 2025-05-02, 4 sold");
        assertThat(held.getQuantity()).isEqualTo(4.0);
        assertThat(pendingTradeRepository.findById(buy.getId()).orElseThrow().getStatus()).isEqualTo(PendingTradeStatus.PENDING);
    }

    @Test
    void resolve_whenAShortSaleIsDropped_recordsTheWaitingRow() {
        // Given
        PendingTradeEntity sale = savePending("INFY", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:short-sale",
                TransactionType.SELL, 4, 150.0, LocalDate.of(2025, 5, 2));
        PendingTradeEntity buy = savePending("INFY", PendingReasonCode.WAITING_BEHIND, "broker-trade:waiting-buy",
                TransactionType.BUY, 7, 120.0, LocalDate.of(2025, 5, 3));

        // When
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(Map.of("resolution", "NOT_A_TRADE"))
                .post("/api/v1/me/portfolio/pending-trades/" + sale.getId() + "/resolution").then().statusCode(200);

        // Then — the only recorded trade is the later buy.
        assertThat(pendingTradeRepository.findById(sale.getId()).orElseThrow().getStatus()).isEqualTo(PendingTradeStatus.NOT_A_TRADE);
        assertThat(pendingTradeRepository.findById(buy.getId()).orElseThrow().getStatus()).isEqualTo(PendingTradeStatus.RECORDED);
        assertThat(transactionRepository.findByEmail(USER)).singleElement().satisfies(row -> {
            assertThat(row.getTransactionType()).isEqualTo(TransactionType.BUY);
            assertThat(row.getQuantity()).isEqualTo(7.0);
        });
    }

    @Test
    void resolve_notATrade_keepsKeySettledIsIdempotentAndRefusesConflictingResolution() {
        // Given
        PendingTradeEntity pending = savePending("BAJAJ", PendingReasonCode.RESEMBLES_RECORDED, "broker-trade:bajaj-ret",
                TransactionType.BUY, 1, 10000.0, LocalDate.of(2024, 3, 19));

        // When — resolve as NOT_A_TRADE
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(Map.of("resolution", "NOT_A_TRADE", "note", "Rejected buyback return row"))
                .post("/api/v1/me/portfolio/pending-trades/" + pending.getId() + "/resolution").then().statusCode(200)
                .body("status", equalTo("NOT_A_TRADE"))
                .body("resolution", equalTo("NOT_A_TRADE"))
                .body("alreadyResolved", equalTo(false));

        // Then — no trade recorded, key stays settled, audit note kept
        assertThat(transactionRepository.findByEmail(USER)).isEmpty();
        assertThat(heldTradeService.isSettled(UserMail.from(USER), "broker-trade:bajaj-ret")).isTrue();
        PendingTradeEntity saved = pendingTradeRepository.findById(pending.getId()).orElseThrow();
        assertThat(saved.getResolvedBy()).isEqualTo(USER);
        assertThat(saved.getResolutionNote()).isEqualTo("Rejected buyback return row");

        // Repeat same resolution → idempotent 200
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(Map.of("resolution", "NOT_A_TRADE"))
                .post("/api/v1/me/portfolio/pending-trades/" + pending.getId() + "/resolution").then().statusCode(200)
                .body("alreadyResolved", equalTo(true));

        // Conflicting resolution → 400
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(Map.of("resolution", "SAME_TRADE"))
                .post("/api/v1/me/portfolio/pending-trades/" + pending.getId() + "/resolution").then().statusCode(400)
                .body("detail", containsString("already resolved as NOT_A_TRADE"));
    }

    @Test
    void resolve_recordCorrected_appliesQuantityPriceAndCorporateActionAndKeepsAuditRow() {
        // Given — a held BUY so we can sell against it, and a BUYBACK corporate action
        PendingTradeEntity buy = savePending("BAJAJ", PendingReasonCode.RESEMBLES_RECORDED, "broker-trade:bajaj-buy",
                TransactionType.BUY, 5, 8339.05, LocalDate.of(2024, 2, 21));
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(Map.of("resolution", "RECORD"))
                .post("/api/v1/me/portfolio/pending-trades/" + buy.getId() + "/resolution").then().statusCode(200)
                .body("status", equalTo("RECORDED"))
                .body("alreadyResolved", equalTo(false));

        // Repeating RECORD on the already-recorded row is idempotent
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(Map.of("resolution", "RECORD"))
                .post("/api/v1/me/portfolio/pending-trades/" + buy.getId() + "/resolution").then().statusCode(200)
                .body("alreadyResolved", equalTo(true));

        CorporateActionEntity buyback = new CorporateActionEntity();
        buyback.setStockCode("BAJAJ");
        buyback.setStockName("Bajaj Auto");
        buyback.setType(CorporateActionType.BUYBACK);
        buyback.setAssetType(AssetType.EQUITY);
        buyback.setRecordDate(LocalDate.of(2024, 2, 29));
        buyback.setExDate(LocalDate.of(2024, 2, 29));
        buyback.setPriority(1);
        buyback = corporateActionRepository.save(buyback);

        PendingTradeEntity tender = savePending("BAJAJ", PendingReasonCode.RESEMBLES_RECORDED, "broker-trade:bajaj-sell",
                TransactionType.SELL, 5, 9900.0, LocalDate.of(2024, 3, 20));

        // When — resolve with RECORD_CORRECTED: only 2 accepted at 10000 under the buyback action
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("resolution", "RECORD_CORRECTED");
        body.put("quantity", 2.0);
        body.put("price", 10000.0);
        body.put("corporateActionId", buyback.getId());
        body.put("note", "2 of 5 accepted in tender");

        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON).body(body)
                .post("/api/v1/me/portfolio/pending-trades/" + tender.getId() + "/resolution").then().statusCode(200)
                .body("status", equalTo("RECORDED"))
                .body("resolution", equalTo("RECORD_CORRECTED"));

        // Then — recorded sale carries corrected quantity, price, and BUYBACK corporate action
        List<TransactionEntity> sells = transactionRepository.findByEmail(USER).stream()
                .filter(t -> t.getTransactionType() == TransactionType.SELL).toList();
        assertThat(sells).singleElement().satisfies(sale -> {
            assertThat(sale.getQuantity()).isEqualTo(2.0);
            assertThat(sale.getPrice()).isEqualTo(10000.0);
            assertThat(sale.getCorporateActionType()).isEqualTo(CorporateActionType.BUYBACK);
            assertThat(sale.getCorporateActions()).hasSize(1);
        });
        PendingTradeEntity resolved = pendingTradeRepository.findById(tender.getId()).orElseThrow();
        assertThat(resolved.getStatus()).isEqualTo(PendingTradeStatus.RECORDED);
        assertThat(resolved.getResolutionCorrectionsJson()).contains("10000.0").contains(buyback.getId());
    }

    @Test
    void resolveGroup_notATrade_resolvesWholeGroupIdempotentlyAndRefusesMultiRowQuantityOverride() {
        // Given — two offsetting rows in one group
        String groupId = "grp-bajaj-1";
        PendingTradeEntity sell = savePendingInGroup(groupId, "BAJAJ", "broker-trade:g1", TransactionType.SELL, 1, 10000.0,
                LocalDate.of(2024, 3, 19));
        PendingTradeEntity buyBack = savePendingInGroup(groupId, "BAJAJ", "broker-trade:g2", TransactionType.BUY, 1, 10000.0,
                LocalDate.of(2024, 3, 19));

        // Quantity override on a multi-row group is refused
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(Map.of("resolution", "RECORD_CORRECTED", "quantity", 1.0))
                .post("/api/v1/me/portfolio/pending-trades/groups/" + groupId + "/resolution").then().statusCode(400)
                .body("detail", containsString("multi-row group"));

        // When — resolve whole group as NOT_A_TRADE
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(Map.of("resolution", "NOT_A_TRADE", "note", "Tender rejected, shares stayed in demat"))
                .post("/api/v1/me/portfolio/pending-trades/groups/" + groupId + "/resolution").then().statusCode(200)
                .body("groupId", equalTo(groupId))
                .body("status", equalTo("NOT_A_TRADE"))
                .body("alreadyResolved", equalTo(false));

        // Then — both rows marked NOT_A_TRADE, no trade recorded
        assertThat(pendingTradeRepository.findById(sell.getId()).orElseThrow().getStatus()).isEqualTo(PendingTradeStatus.NOT_A_TRADE);
        assertThat(pendingTradeRepository.findById(buyBack.getId()).orElseThrow().getStatus()).isEqualTo(PendingTradeStatus.NOT_A_TRADE);
        assertThat(transactionRepository.findByEmail(USER)).isEmpty();

        // Repeat same group resolution → idempotent 200
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(Map.of("resolution", "NOT_A_TRADE"))
                .post("/api/v1/me/portfolio/pending-trades/groups/" + groupId + "/resolution").then().statusCode(200)
                .body("alreadyResolved", equalTo(true));
    }

    @Test
    void release_recordsUnblockedAwaitingCorporateActionRow() {
        // Given — an awaiting-CA row whose corporate action is no longer blocking
        PendingTradeEntity pending = savePending("INFY", PendingReasonCode.AWAITING_CORPORATE_ACTION, null,
                TransactionType.BUY, 3, 1450.0, LocalDate.of(2025, 5, 10));

        // When
        given().header("Authorization", "Bearer " + generateToken(USER))
                .post("/api/v1/me/portfolio/pending-trades/release").then().statusCode(200)
                .body("recorded", hasSize(1))
                .body("recorded[0]", equalTo(pending.getId()))
                .body("failed.size()", equalTo(0));

        // Then
        assertThat(transactionRepository.findByEmail(USER)).hasSize(1);
    }

    private PendingTradeEntity savePendingInGroup(String groupId, String stockCode, String idempotencyKey,
                                                  TransactionType side, double qty, double price, LocalDate date) {
        PendingTradeEntity pending = savePending(stockCode, PendingReasonCode.RESEMBLES_RECORDED, idempotencyKey, side, qty, price, date);
        pending.setGroupId(groupId);
        return pendingTradeRepository.save(pending);
    }

    private PendingTradeEntity savePending(String stockCode, PendingReasonCode reasonCode,
                                           String idempotencyKey, TransactionType side, double qty, double price, LocalDate date) {
        String holderId = ownHolderId(USER);
        AssetRequest request = new AssetRequest();
        request.setEmail(USER);
        request.setStockCode(stockCode);
        request.setStockName(stockCode);
        request.setIsin(isinFor(stockCode));
        request.setExchangeName("NSE");
        request.setBrokerName(BrokerName.ZERODHA);
        request.setAccountHolderId(holderId);
        request.setAssetType(AssetType.EQUITY);
        request.setTransactionType(side);
        request.setQuantity(qty);
        request.setPrice(price);
        request.setTransactionDate(date);
        request.setIdempotencyKey(idempotencyKey);

        PendingTradeEntity pending = new PendingTradeEntity();
        pending.setEmail(USER);
        pending.setStatus(PendingTradeStatus.PENDING);
        pending.setReasonCode(reasonCode);
        pending.setReason("Pending for test: " + reasonCode);
        pending.setSource(idempotencyKey != null ? HeldTradeSource.BROKER_IMPORT : HeldTradeSource.BY_HAND);
        pending.setTradeFlow(TradeFlow.V2);
        pending.setIdempotencyKey(idempotencyKey);
        pending.setStockCode(stockCode);
        pending.setStockName(stockCode);
        pending.setAssetType(AssetType.EQUITY);
        pending.setBrokerName(BrokerName.ZERODHA);
        pending.setAccountHolderId(holderId);
        pending.setTransactionType(side);
        pending.setQuantity(qty);
        pending.setPrice(price);
        pending.setTransactionDate(date);
        pending.setExecutedAt(LocalDateTime.of(date.getYear(), date.getMonth(), date.getDayOfMonth(), 4, 45));
        pending.setAssetRequest(request);
        return pendingTradeRepository.save(pending);
    }
}
