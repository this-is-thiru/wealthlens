package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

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

    @Autowired
    private AccountHolders accountHolders;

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
        HttpRequest req = HttpRequest.newBuilder(URI.create(serverUrl + "/api/v1/me/portfolio/pending-trades"))
                .header("Authorization", "Bearer " + generateToken(USER)).GET().build();
        HttpResponse<String> res = HttpClient.newHttpClient().send(req, HttpResponse.BodyHandlers.ofString());

        // Then
        assertThat(res.statusCode()).isEqualTo(200);
        DocumentContext page = JsonPath.parse(res.body());
        assertThat(page.<List<Object>>read("$.content")).hasSize(2);
        assertThat(page.read("$.content[0].stockCode", String.class)).isEqualTo("INFY");
        assertThat(page.read("$.content[0].reasonCode", String.class)).isEqualTo("RESEMBLES_RECORDED");
        assertThat(page.read("$.content[1].stockCode", String.class)).isEqualTo("TCS");
        assertThat(page.read("$.content[1].reasonCode", String.class)).isEqualTo("AWAITING_CORPORATE_ACTION");
    }

    @Test
    void list_whenReasonsAreAsked_answersThoseAloneAndTheCountsNameEach() {
        // Given: two sales short of shares, one resembling a trade, and one short sale already answered
        savePending("INFY", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:c1", TransactionType.SELL, 3, 10.5, LocalDate.of(2025, 5, 1));
        savePending("TCS", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:c2", TransactionType.SELL, 1, 10.0, LocalDate.of(2025, 5, 2));
        savePending("INFY", PendingReasonCode.RESEMBLES_RECORDED, "broker-trade:c3", TransactionType.BUY, 1, 10.0, LocalDate.of(2025, 5, 3));
        PendingTradeEntity answered = savePending("TCS", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:c4", TransactionType.SELL, 1, 10.0,
                LocalDate.of(2025, 5, 4));
        answered.setStatus(PendingTradeStatus.NOT_A_TRADE);
        pendingTradeRepository.save(answered);

        // When / Then
        client.get().uri("/api/v1/me/portfolio/pending-trades?reasonCode=EXCEEDS_HOLDING").header("Authorization", "Bearer " + generateToken(USER))
                .exchange().expectStatus().isEqualTo(200).expectBody()
                .jsonPath("$.page.totalElements").isEqualTo(2)
                .jsonPath("$.content[0].stockCode").isEqualTo("INFY")
                .jsonPath("$.content[1].stockCode").isEqualTo("TCS");
        client.get().uri("/api/v1/me/portfolio/pending-trades?reasonCode=EXCEEDS_HOLDING,RESEMBLES_RECORDED")
                .header("Authorization", "Bearer " + generateToken(USER))
                .exchange().expectStatus().isEqualTo(200).expectBody().jsonPath("$.page.totalElements").isEqualTo(3);
        client.get().uri("/api/v1/me/portfolio/pending-trades/counts").header("Authorization", "Bearer " + generateToken(USER))
                .exchange().expectStatus().isEqualTo(200).expectBody()
                .jsonPath("$.length()").isEqualTo(2)
                .jsonPath("$[?(@.reasonCode == 'EXCEEDS_HOLDING')].count").isEqualTo(2)
                .jsonPath("$[?(@.reasonCode == 'RESEMBLES_RECORDED')].count").isEqualTo(1)
                // 3 at 10.50 and 1 at 10; the one answered is left out
                .jsonPath("$[?(@.reasonCode == 'EXCEEDS_HOLDING')].valueRupees").isEqualTo(41.5)
                .jsonPath("$[?(@.reasonCode == 'RESEMBLES_RECORDED')].valueRupees").isEqualTo(10.0);
        client.get().uri("/api/v1/me/portfolio/pending-trades/counts").header("Authorization", "Bearer " + generateToken("other@example.com"))
                .exchange().expectStatus().isEqualTo(200).expectBody().jsonPath("$.length()").isEqualTo(0);
    }

    @Test
    void list_whenNarrowed_keepsTheMatchingTradesInTradeOrderAndTheCountsAgree() {
        // Given — in trade order: INFY sold (3 at 10), TCS bought at Upstox (2 at 100), INFY bought for Asha (1 at 50), BAJAJ sold (1 at 10)
        String asha = accountHolders.register(USER, "Asha").getId();
        savePending("BAJAJ", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:n4", TransactionType.SELL, 1, 10.0, LocalDate.of(2025, 6, 9));
        PendingTradeEntity ashas = savePending("INFY", PendingReasonCode.RESEMBLES_RECORDED, "broker-trade:n3", TransactionType.BUY, 1, 50.0,
                LocalDate.of(2025, 5, 3));
        ashas.setAccountHolderId(asha);
        pendingTradeRepository.save(ashas);
        PendingTradeEntity atUpstox = savePending("TCS", PendingReasonCode.RESEMBLES_RECORDED, "broker-trade:n2", TransactionType.BUY, 2, 100.0,
                LocalDate.of(2025, 5, 2));
        atUpstox.setStockName("Tata Consultancy Services");
        atUpstox.setBrokerName(BrokerName.UPSTOX);
        pendingTradeRepository.save(atUpstox);
        savePending("INFY", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:n1", TransactionType.SELL, 3, 10.0, LocalDate.of(2025, 5, 1));

        // When / Then — each with the value of what it keeps: quantity times price
        assertWaiting("", List.of("INFY", "TCS", "INFY", "BAJAJ"), 290);
        assertWaiting("search=infy", List.of("INFY", "INFY"), 80);
        assertWaiting("search=SELL%20inf", List.of("INFY"), 30);
        assertWaiting("search=consultancy%20upstox", List.of("TCS"), 200);
        assertWaiting("search=2025-05", List.of("INFY", "TCS", "INFY"), 280);
        assertWaiting("search=%25", List.of(), 0);
        assertWaiting("search=%20&accountHolderId=", List.of("INFY", "TCS", "INFY", "BAJAJ"), 290);
        assertWaiting("brokerName=UPSTOX", List.of("TCS"), 200);
        assertWaiting("accountHolderId=" + asha, List.of("INFY"), 50);
        assertWaiting("from=2025-05-02&to=2025-05-03", List.of("TCS", "INFY"), 250);
        assertWaiting("search=infy&brokerName=ZERODHA&from=2025-05-02&to=2025-06-30", List.of("INFY"), 50);
        assertThat(waiting(USER, "?reasonCode=EXCEEDS_HOLDING&search=infy").<List<String>>read("$.content[*].stockCode")).containsExactly("INFY");
        assertThat(waiting("other@example.com", "?search=infy").<List<String>>read("$.content[*].stockCode")).isEmpty();
        assertThat(waiting("other@example.com", "?accountHolderId=" + asha).<List<String>>read("$.content[*].stockCode")).isEmpty();
    }

    @Test
    void list_whenNarrowedOverSeveralPages_answersEachTradeOnce() {
        // Given
        IntStream.rangeClosed(1, 5).forEach(day -> savePending("INFY", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:p" + day,
                TransactionType.SELL, day, 10.0, LocalDate.of(2025, 5, day)));
        savePending("TCS", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:p6", TransactionType.SELL, 6, 10.0, LocalDate.of(2025, 5, 1));

        // When
        DocumentContext first = waiting(USER, "?search=infy&size=2");
        DocumentContext last = waiting(USER, "?search=infy&size=2&page=2");

        // Then
        assertThat(first.<List<Double>>read("$.content[*].quantity")).containsExactly(1.0, 2.0);
        assertThat(last.<List<Double>>read("$.content[*].quantity")).containsExactly(5.0);
        assertThat(first.read("$.page.totalElements", Integer.class)).isEqualTo(5);
        assertThat(first.read("$.page.totalPages", Integer.class)).isEqualTo(3);
    }

    @Test
    void list_whenOneEndOfTheDaysIsMissing_refusesTheListAndTheCountsAlike() {
        for (String route : List.of("/pending-trades", "/pending-trades/counts")) {
            // When / Then
            client.get().uri("/api/v1/me/portfolio" + route + "?from=2025-05-01").header("Authorization", "Bearer " + generateToken(USER))
                    .exchange().expectStatus().isEqualTo(400).expectBody()
                    .jsonPath("$.refusal.reason").isEqualTo("DAY_MISSING")
                    .jsonPath("$.refusal.field").isEqualTo("to");
        }
    }

    @Test
    void list_whenAStockIsAFundOrNotOnFile_saysWhatItIsOrNothing() {
        // Given — TCS is made an exchange-traded fund on file; NOWHERE is on no register
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.instruments SET kind = 'EXCHANGE_TRADED_FUND' WHERE stock_code = 'TCS'");
        savePending("INFY", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:k1", TransactionType.SELL, 1, 10.0, LocalDate.of(2025, 5, 1));
        savePending("TCS", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:k2", TransactionType.SELL, 1, 10.0, LocalDate.of(2025, 5, 2));
        savePending("NOWHERE", PendingReasonCode.UNKNOWN_INSTRUMENT, "broker-trade:k3", TransactionType.SELL, 1, 10.0, LocalDate.of(2025, 5, 3));

        // When
        DocumentContext page = waiting(USER, "");

        // Then
        assertThat(page.read("$.content[0].instrumentKind", String.class)).isEqualTo("COMPANY_SHARE");
        assertThat(page.read("$.content[1].instrumentKind", String.class)).isEqualTo("EXCHANGE_TRADED_FUND");
        assertThat(page.read("$.content[2].stockCode", String.class)).isEqualTo("NOWHERE");
        assertThat(page.<Object>read("$.content[2].instrumentKind")).isNull();
    }

    private void assertWaiting(String narrowed, List<String> stocks, double valueRupees) {
        DocumentContext page = waiting(USER, "?" + narrowed);
        DocumentContext counts = waiting(USER, "/counts?" + narrowed);
        assertThat(page.<List<String>>read("$.content[*].stockCode")).as(narrowed).isEqualTo(stocks);
        assertThat(page.read("$.page.totalElements", Integer.class)).as(narrowed).isEqualTo(stocks.size());
        assertThat(counts.<List<Integer>>read("$[*].count").stream().mapToInt(Integer::intValue).sum()).as(narrowed).isEqualTo(stocks.size());
        assertMoney(valueRupees, counts.<List<Double>>read("$[*].valueRupees").stream().mapToDouble(Double::doubleValue).sum());
    }

    private DocumentContext waiting(String email, String asked) {
        byte[] body = client.get().uri(URI.create(serverUrl + "/api/v1/me/portfolio/pending-trades" + asked))
                .header("Authorization", "Bearer " + generateToken(email)).exchange().expectStatus().isEqualTo(200)
                .expectBody().returnResult().getResponseBody();
        return JsonPath.parse(new String(body, StandardCharsets.UTF_8));
    }

    @Test
    void release_whenOneSaleGoesInAndOneIsStillShort_answersBothTrades() {
        // Given
        client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("stockCode", "INFY", "stockName", "INFY", "exchangeName", "NSE", "brokerName", "ZERODHA",
                        "assetType", "EQUITY", "transactionType", "BUY", "quantity", 10, "price", 100, "transactionDate", "2025-04-01"))
                .exchange().expectStatus().isEqualTo(200);
        PendingTradeEntity infy = savePending("INFY", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:infy",
                TransactionType.SELL, 4, 150.0, LocalDate.of(2025, 5, 2));
        PendingTradeEntity tcs = savePending("TCS", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:tcs",
                TransactionType.SELL, 3, 150.0, LocalDate.of(2025, 5, 2));

        // When
        var answer = client.post().uri("/api/v1/me/portfolio/pending-trades/release").header("Authorization", "Bearer " + generateToken(USER))
                .exchange().expectStatus().isEqualTo(200).expectBody();

        // Then
        answer.jsonPath("$.recorded").isEqualTo(List.of(infy.getId()))
                .jsonPath("$.released.length()").isEqualTo(1)
                .jsonPath("$.released[0].id").isEqualTo(infy.getId())
                .jsonPath("$.released[0].status").isEqualTo("RECORDED")
                .jsonPath("$.stillPending").isEqualTo(List.of(tcs.getId()))
                .jsonPath("$.stillWaiting.length()").isEqualTo(1)
                .jsonPath("$.stillWaiting[0].id").isEqualTo(tcs.getId())
                .jsonPath("$.stillWaiting[0].status").isEqualTo("PENDING")
                .jsonPath("$.stillWaiting[0].heldQuantity").isEqualTo(0.0);
    }

    @Test
    void release_whenAnImportedSaleIsStillShort_updatesTheNumbersAndLeavesItPending() {
        // Given — a 4-share sale with no holding, and stale quantities on its held row
        PendingTradeEntity sale = savePending("INFY", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:short-sale",
                TransactionType.SELL, 4, 150.0, LocalDate.of(2025, 5, 2));

        // When
        client.post().uri("/api/v1/me/portfolio/pending-trades/release").header("Authorization", "Bearer " + generateToken(USER))
                .exchange().expectStatus().isEqualTo(200).expectBody().jsonPath("$.stillPending").isEqualTo(List.of(sale.getId()));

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
        client.post().uri("/api/v1/me/portfolio/pending-trades/" + sale.getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "RECORD")).exchange().expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("0 held on 2025-05-02, 4 sold"));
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
        client.post().uri("/api/v1/me/portfolio/pending-trades/" + buy.getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "RECORD")).exchange().expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("waits behind an earlier INFY row"));

        // When
        client.post().uri("/api/v1/me/portfolio/movements").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.ofEntries(Map.entry("stockCode", "INFY"), Map.entry("isin", isinFor("INFY")), Map.entry("brokerName", "ZERODHA"), Map.entry("direction", "CREDIT"), Map.entry("reasonCode", "OPENING_POSITION"), Map.entry("movementDate", "2025-05-01"), Map.entry("acquisitionDate", "2025-04-01"), Map.entry("acquisitionDateBound", "EXACT"), Map.entry("acquisitionMode", "PURCHASE"), Map.entry("quantity", 2), Map.entry("unitCost", 100)))
                .exchange().expectStatus().isEqualTo(201);

        // Then — the full sale stays pending against 2 shares, and the later buy still waits.
        assertThat(transactionRepository.findByEmail(USER)).isEmpty();
        PendingTradeEntity held = pendingTradeRepository.findById(sale.getId()).orElseThrow();
        assertThat(held.getStatus()).isEqualTo(PendingTradeStatus.PENDING);
        assertThat(held.getReasonCode()).isEqualTo(PendingReasonCode.EXCEEDS_HOLDING);
        assertThat(held.getReason()).isEqualTo("2 held on 2025-05-02, 4 sold");
        assertThat(held.getHeldQuantity()).isEqualTo(2.0);
        assertThat(held.getMissingFrom()).isNull();
        assertThat(held.getQuantity()).isEqualTo(4.0);
        assertThat(pendingTradeRepository.findById(buy.getId()).orElseThrow().getStatus()).isEqualTo(PendingTradeStatus.PENDING);
    }

    @Test
    void holdRefused_whenTheRowWasShortBefore_dropsWhatItWasShortOf() {
        // Given
        PendingTradeEntity sale = savePending("INFY", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:short-sale",
                TransactionType.SELL, 4, 150.0, LocalDate.of(2025, 5, 2));
        sale.setHeldQuantity(2.0);
        sale.setMissingFrom(LocalDate.of(2025, 1, 1));
        sale.setMissingTo(LocalDate.of(2025, 1, 31));
        pendingTradeRepository.save(sale);

        // When
        heldTradeService.holdRefused(sale.getId(), "another reason");

        // Then
        assertThat(pendingTradeRepository.findById(sale.getId()).orElseThrow()).satisfies(held -> {
            assertThat(held.getReasonCode()).isEqualTo(PendingReasonCode.REFUSED_ON_RELEASE);
            assertThat(held.getHeldQuantity()).isNull();
            assertThat(held.getMissingFrom()).isNull();
            assertThat(held.getMissingTo()).isNull();
        });
    }

    @Test
    void resolve_whenAShortSaleIsDropped_recordsTheWaitingRow() {
        // Given
        PendingTradeEntity sale = savePending("INFY", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:short-sale",
                TransactionType.SELL, 4, 150.0, LocalDate.of(2025, 5, 2));
        PendingTradeEntity buy = savePending("INFY", PendingReasonCode.WAITING_BEHIND, "broker-trade:waiting-buy",
                TransactionType.BUY, 7, 120.0, LocalDate.of(2025, 5, 3));

        // When
        client.post().uri("/api/v1/me/portfolio/pending-trades/" + sale.getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "NOT_A_TRADE")).exchange().expectStatus().isEqualTo(200);

        // Then — the only recorded trade is the later buy.
        assertThat(pendingTradeRepository.findById(sale.getId()).orElseThrow().getStatus()).isEqualTo(PendingTradeStatus.NOT_A_TRADE);
        assertThat(pendingTradeRepository.findById(buy.getId()).orElseThrow().getStatus()).isEqualTo(PendingTradeStatus.RECORDED);
        assertThat(transactionRepository.findByEmail(USER)).singleElement().satisfies(row -> {
            assertThat(row.getTransactionType()).isEqualTo(TransactionType.BUY);
            assertThat(row.getQuantity()).isEqualTo(7.0);
        });
    }

    @Test
    void resolve_whenOneWaitingTradeGoesThroughAndTheNextCannot_namesBoth() {
        // Given — a sale to drop, then a purchase of 7 and a sale of 9 that waited behind it
        PendingTradeEntity dropped = savePending("INFY", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:dropped",
                TransactionType.SELL, 4, 150.0, LocalDate.of(2025, 5, 2));
        PendingTradeEntity buy = savePending("INFY", PendingReasonCode.WAITING_BEHIND, "broker-trade:buy",
                TransactionType.BUY, 7, 120.0, LocalDate.of(2025, 5, 3));
        PendingTradeEntity tooMany = savePending("INFY", PendingReasonCode.WAITING_BEHIND, "broker-trade:too-many",
                TransactionType.SELL, 9, 150.0, LocalDate.of(2025, 5, 4));

        // When / Then
        client.post().uri("/api/v1/me/portfolio/pending-trades/" + dropped.getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "NOT_A_TRADE")).exchange().expectStatus().isEqualTo(200).expectBody()
                .jsonPath("$.releasedCount").isEqualTo(1)
                .jsonPath("$.released.length()").isEqualTo(1)
                .jsonPath("$.released[0].id").isEqualTo(buy.getId())
                .jsonPath("$.released[0].status").isEqualTo("RECORDED")
                .jsonPath("$.stillWaiting.length()").isEqualTo(1)
                .jsonPath("$.stillWaiting[0].id").isEqualTo(tooMany.getId())
                .jsonPath("$.stillWaiting[0].status").isEqualTo("PENDING")
                .jsonPath("$.stillWaiting[0].reasonCode").isEqualTo("EXCEEDS_HOLDING");
    }

    @Test
    void resolve_notATrade_keepsKeySettledIsIdempotentAndRefusesConflictingResolution() {
        // Given
        PendingTradeEntity pending = savePending("BAJAJ", PendingReasonCode.RESEMBLES_RECORDED, "broker-trade:bajaj-ret",
                TransactionType.BUY, 1, 10000.0, LocalDate.of(2024, 3, 19));

        // When — resolve as NOT_A_TRADE
        client.post().uri("/api/v1/me/portfolio/pending-trades/" + pending.getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "NOT_A_TRADE", "note", "Rejected buyback return row")).exchange()
                .expectStatus().isEqualTo(200).expectBody().jsonPath("$.status").isEqualTo("NOT_A_TRADE")
                .jsonPath("$.resolution").isEqualTo("NOT_A_TRADE").jsonPath("$.alreadyResolved").isEqualTo(false);

        // Then — no trade recorded, key stays settled, audit note kept
        assertThat(transactionRepository.findByEmail(USER)).isEmpty();
        assertThat(heldTradeService.isSettled(UserMail.from(USER), "broker-trade:bajaj-ret")).isTrue();
        PendingTradeEntity saved = pendingTradeRepository.findById(pending.getId()).orElseThrow();
        assertThat(saved.getResolvedBy()).isEqualTo(USER);
        assertThat(saved.getResolutionNote()).isEqualTo("Rejected buyback return row");

        // Repeat same resolution → idempotent 200
        client.post().uri("/api/v1/me/portfolio/pending-trades/" + pending.getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "NOT_A_TRADE")).exchange().expectStatus().isEqualTo(200)
                .expectBody().jsonPath("$.alreadyResolved").isEqualTo(true);

        // Conflicting resolution → 400
        client.post().uri("/api/v1/me/portfolio/pending-trades/" + pending.getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "SAME_TRADE")).exchange().expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("already resolved as NOT_A_TRADE"));
    }

    @Test
    void resolve_recordCorrected_appliesQuantityPriceAndCorporateActionAndKeepsAuditRow() {
        // Given — a held BUY so we can sell against it, and a BUYBACK corporate action
        PendingTradeEntity buy = savePending("BAJAJ", PendingReasonCode.RESEMBLES_RECORDED, "broker-trade:bajaj-buy",
                TransactionType.BUY, 5, 8339.05, LocalDate.of(2024, 2, 21));
        client.post().uri("/api/v1/me/portfolio/pending-trades/" + buy.getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "RECORD")).exchange().expectStatus().isEqualTo(200)
                .expectBody().jsonPath("$.status").isEqualTo("RECORDED").jsonPath("$.alreadyResolved").isEqualTo(false);

        // Repeating RECORD on the already-recorded row is idempotent
        client.post().uri("/api/v1/me/portfolio/pending-trades/" + buy.getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "RECORD")).exchange().expectStatus().isEqualTo(200)
                .expectBody().jsonPath("$.alreadyResolved").isEqualTo(true);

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

        client.post().uri("/api/v1/me/portfolio/pending-trades/" + tender.getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.APPLICATION_JSON).body(body).exchange()
                .expectStatus().isEqualTo(200).expectBody().jsonPath("$.status").isEqualTo("RECORDED")
                .jsonPath("$.resolution").isEqualTo("RECORD_CORRECTED");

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
        client.post().uri("/api/v1/me/portfolio/pending-trades/groups/" + groupId + "/resolution")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "RECORD_CORRECTED", "quantity", 1.0)).exchange().expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("multi-row group"));

        // When — resolve whole group as NOT_A_TRADE
        client.post().uri("/api/v1/me/portfolio/pending-trades/groups/" + groupId + "/resolution")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "NOT_A_TRADE", "note", "Tender rejected, shares stayed in demat")).exchange()
                .expectStatus().isEqualTo(200).expectBody().jsonPath("$.groupId").isEqualTo(groupId)
                .jsonPath("$.status").isEqualTo("NOT_A_TRADE").jsonPath("$.alreadyResolved").isEqualTo(false);

        // Then — both rows marked NOT_A_TRADE, no trade recorded
        assertThat(pendingTradeRepository.findById(sell.getId()).orElseThrow().getStatus()).isEqualTo(PendingTradeStatus.NOT_A_TRADE);
        assertThat(pendingTradeRepository.findById(buyBack.getId()).orElseThrow().getStatus()).isEqualTo(PendingTradeStatus.NOT_A_TRADE);
        assertThat(transactionRepository.findByEmail(USER)).isEmpty();

        // Repeat same group resolution → idempotent 200
        client.post().uri("/api/v1/me/portfolio/pending-trades/groups/" + groupId + "/resolution")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "NOT_A_TRADE")).exchange().expectStatus().isEqualTo(200)
                .expectBody().jsonPath("$.alreadyResolved").isEqualTo(true);
    }

    @Test
    void list_whenAnsweredTradesAreAsked_givesTheLatestAnswerFirstAndOneOfAnUnknownDayLast() {
        // Given: the later answer is to the earlier trade; one answer has no day, and one trade still waits
        answered("INFY", PendingTradeStatus.RECORDED, LocalDate.of(2025, 5, 3), LocalDateTime.of(2025, 6, 1, 9, 0));
        answered("TCS", PendingTradeStatus.NOT_A_TRADE, LocalDate.of(2025, 5, 1), LocalDateTime.of(2025, 6, 2, 9, 0));
        answered("BAJAJ", PendingTradeStatus.RECORDED, LocalDate.of(2025, 5, 2), null);
        savePending("INFY", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:open", TransactionType.SELL, 1, 10.0, LocalDate.of(2025, 5, 4));

        // When / Then
        client.get().uri("/api/v1/me/portfolio/pending-trades?status=RECORDED,NOT_A_TRADE,SAME_TRADE")
                .header("Authorization", "Bearer " + generateToken(USER)).exchange().expectStatus().isEqualTo(200).expectBody()
                .jsonPath("$.content[*].stockCode").isEqualTo(List.of("TCS", "INFY", "BAJAJ"));
        client.get().uri("/api/v1/me/portfolio/pending-trades?status=RECORDED&reasonCode=EXCEEDS_HOLDING")
                .header("Authorization", "Bearer " + generateToken(USER)).exchange().expectStatus().isEqualTo(200).expectBody()
                .jsonPath("$.content[*].stockCode").isEqualTo(List.of("INFY", "BAJAJ"));
    }

    @Test
    void release_whenATradeIsRefused_givesItsReasonAsACode() {
        // Given: TCS was renamed, and the 10 INFY of an allotment are already a buy entered by hand at its price
        rename("TCS", "TCSNEW");
        client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("stockCode", "INFY", "stockName", "INFY", "exchangeName", "NSE", "brokerName", "ZERODHA",
                        "assetType", "EQUITY", "transactionType", "BUY", "quantity", 10, "price", 100, "transactionDate", "2025-04-01"))
                .exchange().expectStatus().isEqualTo(200);
        PendingTradeEntity renamed = savePending("TCS", PendingReasonCode.AWAITING_CORPORATE_ACTION, null, TransactionType.BUY, 1, 3500.0,
                LocalDate.of(2025, 5, 2));
        PendingTradeEntity allotted = savePending("INFY", PendingReasonCode.AWAITING_CORPORATE_ACTION, "broker-trade:ipo", TransactionType.BUY,
                10, 100.0, LocalDate.of(2025, 5, 3));
        allotted.setMovementReason(MovementReasonCode.IPO_CREDIT);
        pendingTradeRepository.save(allotted);

        // When / Then
        client.post().uri("/api/v1/me/portfolio/pending-trades/release").header("Authorization", "Bearer " + generateToken(USER))
                .exchange().expectStatus().isEqualTo(200).expectBody()
                .jsonPath("$.failures[*].id").isEqualTo(List.of(renamed.getId(), allotted.getId()))
                .jsonPath("$.failures[*].reason").isEqualTo(List.of("STOCK_RENAMED", "ENTERED_BY_HAND"))
                .jsonPath("$.failed." + renamed.getId()).value(String.class, why -> assertThat(why).contains("was renamed TCSNEW"));
        client.post().uri("/api/v1/me/portfolio/pending-trades/" + renamed.getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "RECORD")).exchange().expectStatus().isEqualTo(400).expectBody()
                .jsonPath("$.refusal.reason").isEqualTo("STOCK_RENAMED")
                .jsonPath("$.detail").value(String.class, why -> assertThat(why).endsWith("; it stays pending"));
    }

    @Test
    void release_whenAnEventDueFirstCannotBeApplied_saysSoAndKeepsTheSentenceOnTheRow() {
        // Given: a waiting purchase after a bonus whose allotment date is not on file
        CorporateActionEntity bonus = new CorporateActionEntity();
        bonus.setStockCode("INFY");
        bonus.setStockName("INFY");
        bonus.setType(CorporateActionType.BONUS);
        bonus.setAssetType(AssetType.EQUITY);
        bonus.setRecordDate(LocalDate.of(2025, 4, 20));
        bonus.setExDate(LocalDate.of(2025, 4, 20));
        bonus.setRatio("1:1");
        bonus.setPriority(1);
        corporateActionRepository.save(bonus);
        PendingTradeEntity waiting = savePending("INFY", PendingReasonCode.AWAITING_CORPORATE_ACTION, null, TransactionType.BUY, 3, 1450.0,
                LocalDate.of(2025, 5, 10));

        // When / Then
        client.post().uri("/api/v1/me/portfolio/pending-trades/release").header("Authorization", "Bearer " + generateToken(USER))
                .exchange().expectStatus().isEqualTo(200).expectBody()
                .jsonPath("$.failures[0].id").isEqualTo(waiting.getId())
                .jsonPath("$.failures[0].reason").isEqualTo("CORPORATE_ACTION_NOT_APPLIED")
                .jsonPath("$.failures[0].message").value(String.class, why -> assertThat(why).contains("has no allotment date"));
        PendingTradeEntity kept = pendingTradeRepository.findById(waiting.getId()).orElseThrow();
        assertThat(kept.getReason()).startsWith("Not recorded on release: The bonus on INFY (record date 2025-04-20) has no allotment date; a bonus share's")
                .endsWith("— add it before performing");
        assertThat(kept.getReasonCode()).isEqualTo(PendingReasonCode.REFUSED_ON_RELEASE);
        answer(waiting.getId(), Map.of("resolution", "RECORD"), "ALLOTMENT_DATE_MISSING");
    }

    @Test
    void resolve_whenWhatItNamesIsNotOnFile_givesTheReasonAsACode() {
        // Given
        PendingTradeEntity waiting = savePending("INFY", PendingReasonCode.RESEMBLES_RECORDED, "broker-trade:k", TransactionType.BUY, 3, 1450.0,
                LocalDate.of(2025, 5, 10));

        // When / Then
        answer("no-such-trade", Map.of("resolution", "RECORD"), "NOT_ON_FILE");
        answer("groups/no-such-group", Map.of("resolution", "RECORD"), "NOT_ON_FILE");
        answer(waiting.getId(), Map.of("resolution", "RECORD_CORRECTED", "corporateActionId", "no-such-event"), "EVENT_NOT_ON_FILE");
    }

    private void answer(String path, Map<String, Object> resolution, String refusedFor) {
        client.post().uri("/api/v1/me/portfolio/pending-trades/" + path + "/resolution").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON).body(resolution).exchange().expectStatus().isEqualTo(400).expectBody()
                .jsonPath("$.refusal.reason").isEqualTo(refusedFor);
    }

    @Test
    void resolve_whenTheTradeBehindIsRefused_givesItsReasonAsACode() {
        // Given: a sale to drop and a purchase behind it, of a stock renamed since
        PendingTradeEntity dropped = savePending("TCS", PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:d", TransactionType.SELL, 4, 150.0,
                LocalDate.of(2025, 5, 2));
        PendingTradeEntity behind = savePending("TCS", PendingReasonCode.WAITING_BEHIND, "broker-trade:b", TransactionType.BUY, 7, 120.0,
                LocalDate.of(2025, 5, 3));
        rename("TCS", "TCSNEW");

        // When / Then
        client.post().uri("/api/v1/me/portfolio/pending-trades/" + dropped.getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "NOT_A_TRADE")).exchange().expectStatus().isEqualTo(200).expectBody()
                .jsonPath("$.failures.length()").isEqualTo(1)
                .jsonPath("$.failures[0].id").isEqualTo(behind.getId())
                .jsonPath("$.failures[0].reason").isEqualTo("STOCK_RENAMED");
    }

    private void answered(String stockCode, PendingTradeStatus status, LocalDate tradedOn, LocalDateTime answeredAt) {
        PendingTradeEntity row = savePending(stockCode, PendingReasonCode.EXCEEDS_HOLDING, "broker-trade:" + stockCode, TransactionType.SELL,
                1, 10.0, tradedOn);
        row.setStatus(status);
        row.setResolvedAt(answeredAt);
        pendingTradeRepository.save(row);
    }

    private void rename(String from, String to) {
        CorporateActionEntity rename = new CorporateActionEntity();
        rename.setStockCode(from);
        rename.setStockName(from);
        rename.setToStockCode(to);
        rename.setType(CorporateActionType.NAME_OR_SYMBOL_CHANGE);
        rename.setAssetType(AssetType.EQUITY);
        rename.setRecordDate(LocalDate.of(2025, 4, 15));
        rename.setExDate(LocalDate.of(2025, 4, 15));
        rename.setPriority(1);
        corporateActionRepository.save(rename);
    }

    @Test
    void release_recordsUnblockedAwaitingCorporateActionRow() {
        // Given — an awaiting-CA row whose corporate action is no longer blocking
        PendingTradeEntity pending = savePending("INFY", PendingReasonCode.AWAITING_CORPORATE_ACTION, null,
                TransactionType.BUY, 3, 1450.0, LocalDate.of(2025, 5, 10));

        // When
        client.post().uri("/api/v1/me/portfolio/pending-trades/release").header("Authorization", "Bearer " + generateToken(USER))
                .exchange().expectStatus().isEqualTo(200).expectBody().jsonPath("$.recorded.length()").isEqualTo(1)
                .jsonPath("$.recorded[0]").isEqualTo(pending.getId()).jsonPath("$.failed.length()").isEqualTo(0);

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
