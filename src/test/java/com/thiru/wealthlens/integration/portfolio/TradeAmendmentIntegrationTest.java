package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeAmendmentRepository;
import java.net.URI;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Correcting a trade (W-540k): VOID removes the lot, AMEND recomputes the holding, and a repeat or another user's trade is refused. */
class TradeAmendmentIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "amend@example.com";
    private static final String OTHER = "amend-other@example.com";
    private static final String PATH = "/api/v1/me/portfolio/transactions";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private TradeAmendmentRepository tradeAmendmentRepository;

    @BeforeEach
    void registerTheTradedIsin() {
        registerIsins("INFY");
    }

    @Test
    void void_whenABuyIsVoided_removesItsLotAndLogsOneAmendment() {
        // Given — 10 INFY held
        buy(EMAIL, 10, 100, "2024-05-01");
        String id = transactionRepository.findByEmail(EMAIL).getFirst().getId();

        // When — VOID
        assertThat(amend(EMAIL, id, "VOID", null, null).getStatusCode().value()).isEqualTo(200);

        // Then — the lot is gone, the trade is voided, one amendment row
        assertThat(lots()).isEmpty();
        assertThat(transactionRepository.findByEmail(EMAIL).getFirst().getVoidedAt()).isNotNull();
        assertThat(tradeAmendmentRepository.findByEmailAndTransactionId(EMAIL, id)).hasSize(1);
    }

    @Test
    void amend_whenASalesPriceChanges_recomputesTheRealisedProfit() {
        // Given — 10 bought at 100, 4 sold at 120 → realised (120 − 100) × 4 = 80
        buy(EMAIL, 10, 100, "2024-05-01");
        buy(EMAIL, -4, 120, "2024-05-02");
        String saleId = transactionRepository.findByEmail(EMAIL).stream()
                .filter(row -> row.getTransactionType() == TransactionType.SELL).findFirst().orElseThrow().getId();
        assertMoney(80.0, tradeOutcomeRepository.findByEmail(EMAIL).getFirst().getNetProfit());

        // When — the sale's price is amended to 130
        assertThat(amend(EMAIL, saleId, "AMEND", null, 130.0).getStatusCode().value()).isEqualTo(200);

        // Then — realised (130 − 100) × 4 = 120
        assertMoney(120.0, tradeOutcomeRepository.findByEmail(EMAIL).getFirst().getNetProfit());
    }

    @Test
    void amend_whenTheTradeIsAlreadyVoided_refusesIt() {
        // Given — a voided buy
        buy(EMAIL, 10, 100, "2024-05-01");
        String id = transactionRepository.findByEmail(EMAIL).getFirst().getId();
        amend(EMAIL, id, "VOID", null, null);

        // When / Then — a second void is refused by name
        ResponseEntity<String> again = amend(EMAIL, id, "VOID", null, null);
        assertThat(again.getStatusCode().value()).isEqualTo(400);
        assertThat(again.getBody()).contains("already voided");
    }

    @Test
    void amend_whenTheTradeIsAnotherUsers_refusesIt() {
        // Given — a trade of another user
        buy(OTHER, 10, 100, "2024-05-01");
        String id = transactionRepository.findByEmail(OTHER).getFirst().getId();

        // When / Then — the caller cannot amend it
        assertThat(amend(EMAIL, id, "VOID", null, null).getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void amend_whenTheCorrectionCannotBe_givesTheReasonAsACode() {
        // Given
        buy(EMAIL, 10, 100, "2024-05-01");
        String id = transactionRepository.findByEmail(EMAIL).getFirst().getId();

        // When / Then
        assertThat(reason(amend(EMAIL, id, "AMEND", 0.0, null))).isEqualTo("QUANTITY_NOT_ABOVE_NIL");
        assertThat(reason(amend(EMAIL, id, "AMEND", null, -1.0))).isEqualTo("PRICE_BELOW_NIL");
        assertThat(reason(amend(OTHER, id, "VOID", null, null))).isEqualTo("NOT_ON_FILE");
    }

    private static String reason(ResponseEntity<String> refused) {
        assertThat(refused.getStatusCode().value()).as(refused.getBody()).isEqualTo(400);
        return JSON.readTree(refused.getBody()).get("refusal").get("reason").asString();
    }

    @Test
    void void_whenTheTradeIsVoided_isShownVoidedAndNoLongerOffsetsASale() {
        // Given — 10 held from 2024-05-01, and a buy of 5 at 100 on 2024-05-02 that is then voided
        buy(EMAIL, 10, 100, "2024-05-01");
        buy(EMAIL, 5, 100, "2024-05-02");
        String voided = transactionRepository.findByEmail(EMAIL).stream()
                .filter(row -> row.getQuantity() == 5.0).findFirst().orElseThrow().getId();
        assertThat(amend(EMAIL, voided, "VOID", null, null).getStatusCode().value()).isEqualTo(200);

        // When — a sale of 5 at 100 on 2024-05-02: equal and opposite to the voided buy only
        buy(EMAIL, -5, 100, "2024-05-02");

        // Then — the sale records from the 2024-05-01 lot (10 − 5 = 5 held) instead of pending as a pair, and the list shows the void
        assertThat(lots()).singleElement().satisfies(lot -> assertMoney(5.0, lot.getQuantity()));
        String list = call(HttpMethod.GET, "/api/v1/me/portfolio/transactions", EMAIL, null).getBody();
        assertThat(list).contains("\"voidedAt\"");
        assertThat(list).contains(voided);
    }

    @Test
    void void_whenAnIntradayBuyIsVoided_leavesItOutOfTheDaysProfit() {
        // Given — intraday BUY 10 at 100, SELL 10 at 110, and an extra intraday BUY 5 at 100 that is voided
        intraday(EMAIL, "BUY", 10, 100);
        intraday(EMAIL, "SELL", 10, 110);
        intraday(EMAIL, "BUY", 5, 100);
        String extra = transactionRepository.findByEmail(EMAIL).stream()
                .filter(row -> row.getQuantity() == 5.0).findFirst().orElseThrow().getId();
        assertThat(amend(EMAIL, extra, "VOID", null, null).getStatusCode().value()).isEqualTo(200);

        // Then — the day's profit is (110 − 100) × 10 = 100, not 100 − 500
        String list = call(HttpMethod.GET, "/api/v1/me/portfolio/transactions", EMAIL, null).getBody();
        assertThat(list).contains("\"intradayProfit\":100.0");
        assertThat(list).doesNotContain("\"intradayProfit\":-400.0");
    }

    @Test
    void amend_whenTheNewDateIsAfterToday_refusesItAndKeepsTheOldOne() {
        // Given
        buy(EMAIL, 10, 100, "2024-05-01");
        String id = transactionRepository.findByEmail(EMAIL).getFirst().getId();

        // When
        ResponseEntity<String> answer = call(HttpMethod.POST, PATH + "/" + id + "/amendments", EMAIL,
                Map.of("kind", "AMEND", "reason", "wrong day", "transactionDate", "2999-01-01"));

        // Then
        assertThat(answer.getStatusCode().value()).isEqualTo(400);
        assertThat(JSON.readTree(answer.getBody()).get("refusal").get("reason").asString()).isEqualTo("DATED_IN_THE_FUTURE");
        assertThat(transactionRepository.findByEmail(EMAIL).getFirst().getTransactionDate()).isEqualTo(LocalDate.of(2024, 5, 1));
    }

    @Test
    void preview_whenAPriceWouldChange_answersWhatMakingItDoesAndKeepsNothing() {
        // Given — 10 bought at 100, 4 sold at 120: 6 held, realised (120 − 100) × 4 = 80
        String saleId = tenBoughtAndFourSold();
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.instruments SET name = 'Infosys Limited' WHERE stock_code = 'INFY'");
        Map<String, Object> toOneThirty = Map.of("kind", "AMEND", "reason", "wrong price", "price", 130.0);

        // When
        JsonNode previewed = ok(call(HttpMethod.POST, PATH + "/" + saleId + "/amendments/preview", EMAIL, toOneThirty));

        // Then — the profit would be (130 − 100) × 4 = 120, and everything stored is as it was
        assertMoney(120.0, previewed.get("years").get(0).get("realisedGainAfter").asDouble());
        assertMoney(80.0, tradeOutcomeRepository.findByEmail(EMAIL).getFirst().getNetProfit());
        assertMoney(120.0, transactionRepository.findById(saleId).orElseThrow().getPrice());
        assertThat(tradeAmendmentRepository.findByEmailAndTransactionId(EMAIL, saleId)).isEmpty();
        assertThat(ok(call(HttpMethod.GET, "/api/v1/me/portfolio/holding-corrections", EMAIL, null)).get("content").size()).isZero();

        // When it is made
        JsonNode effect = ok(call(HttpMethod.POST, PATH + "/" + saleId + "/amendments", EMAIL, toOneThirty)).get("effect");

        // Then — it did what the preview said
        assertThat(effect).isEqualTo(previewed);
        JsonNode held = effect.get("holdings").get(0);
        assertThat(held.get("stockCode").asString()).isEqualTo("INFY");
        assertThat(held.get("brokerName").asString()).isEqualTo("ZERODHA");
        assertMoney(6.0, held.get("quantityBefore").asDouble());
        assertMoney(6.0, held.get("quantityAfter").asDouble());
        assertThat(held.get("stockName").asString()).isEqualTo("Infosys Limited");
        assertThat(held.get("instrumentKind").asString()).isEqualTo("COMPANY_SHARE");
        JsonNode year = effect.get("years").get(0);
        assertThat(year.get("financialYear").asString()).isEqualTo("2024-2025");
        assertMoney(80.0, year.get("realisedGainBefore").asDouble());
        assertMoney(120.0, tradeOutcomeRepository.findByEmail(EMAIL).getFirst().getNetProfit());
    }

    @Test
    void void_whenASaleWouldLoseItsShares_namesTheSaleAsFacts() {
        // Given
        String saleId = tenBoughtAndFourSold();
        String buyId = transactionRepository.findByEmail(EMAIL).stream()
                .filter(row -> row.getTransactionType() == TransactionType.BUY).findFirst().orElseThrow().getId();

        // When — the preview and the correction refuse alike
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.instruments SET name = 'Infosys Limited' WHERE stock_code = 'INFY'");
        for (String path : List.of("/amendments/preview", "/amendments")) {
            ResponseEntity<String> answer = call(HttpMethod.POST, PATH + "/" + buyId + path, EMAIL, Map.of("kind", "VOID", "reason", "not mine"));

            // Then — with the buy gone nothing is held on 2 May 2024, when 4 were sold
            assertThat(answer.getStatusCode().value()).isEqualTo(400);
            JsonNode problem = JSON.readTree(answer.getBody());
            assertThat(problem.get("detail").asString()).contains("not corrected");
            assertThat(problem.get("refusal").get("reason").asString()).isEqualTo("SALE_SHORT_OF_SHARES");
            JsonNode sale = problem.get("refusal").get("shortSales").get(0);
            assertThat(sale.get("transactionId").asString()).isEqualTo(saleId);
            assertThat(sale.get("stockCode").asString()).isEqualTo("INFY");
            assertThat(sale.get("stockName").asString()).isEqualTo("Infosys Limited");
            assertThat(sale.get("date").asString()).isEqualTo("2024-05-02");
            assertMoney(0.0, sale.get("heldQuantity").asDouble());
            assertMoney(4.0, sale.get("soldQuantity").asDouble());
        }
        assertThat(transactionRepository.findById(buyId).orElseThrow().getVoidedAt()).isNull();
    }

    @Test
    void amend_whenTheTradeWasRecordedInTheFirstFlow_saysSo() {
        // Given
        buy(EMAIL, 10, 100, "2024-05-01");
        TransactionEntity trade = transactionRepository.findByEmail(EMAIL).getFirst();
        trade.setTradeFlow(null);
        transactionRepository.save(trade);

        // When
        ResponseEntity<String> answer = amend(EMAIL, trade.getId(), "AMEND", 5.0, null);

        // Then
        assertThat(answer.getStatusCode().value()).isEqualTo(400);
        assertThat(JSON.readTree(answer.getBody()).get("refusal").get("reason").asString()).isEqualTo("RECORDED_IN_FIRST_FLOW");
    }

    @Test
    void amendments_whenListed_nameTheTradeAndEachFieldBeforeAndAfter() {
        // Given
        String saleId = tenBoughtAndFourSold();
        assertThat(amend(EMAIL, saleId, "AMEND", null, 130.0).getStatusCode().value()).isEqualTo(200);

        // When
        JsonNode listed = ok(call(HttpMethod.GET, PATH + "/amendments", EMAIL, null)).get("content").get(0);

        // Then
        assertThat(listed.get("transactionId").asString()).isEqualTo(saleId);
        assertThat(listed.get("stockCode").asString()).isEqualTo("INFY");
        assertThat(listed.get("stockName").asString()).isEqualTo("Infosys");
        assertThat(listed.get("brokerName").asString()).isEqualTo("ZERODHA");
        assertThat(listed.get("accountHolderId").asString()).isEqualTo(ownHolderId(EMAIL));
        assertThat(listed.get("transactionType").asString()).isEqualTo("SELL");
        assertMoney(120.0, listed.get("fieldsBefore").get("price").asDouble());
        assertMoney(130.0, listed.get("fieldsAfter").get("price").asDouble());
        assertMoney(4.0, listed.get("fieldsAfter").get("quantity").asDouble());
        assertThat(listed.get("fieldsAfter").get("transactionDate").asString()).isEqualTo("2024-05-02");
        assertThat(listed.hasNonNull("effect")).isFalse();
    }

    @Test
    void amendments_whenNarrowed_keepThoseOfTheTradesThatMatch() {
        // Given — a sale corrected and then a buy voided, both of INFY at Zerodha, and another user's correction
        String saleId = tenBoughtAndFourSold();
        assertThat(amend(EMAIL, saleId, "AMEND", null, 130.0).getStatusCode().value()).isEqualTo(200);
        buy(EMAIL, 5, 100, "2024-05-04");
        TransactionEntity moved = transactionRepository.findByEmail(EMAIL).stream().filter(row -> row.getQuantity() == 5.0).findFirst().orElseThrow();
        assertThat(amend(EMAIL, moved.getId(), "VOID", null, null).getStatusCode().value()).isEqualTo(200);
        buy(OTHER, 10, 100, "2024-05-01");
        assertThat(amend(OTHER, transactionRepository.findByEmail(OTHER).getFirst().getId(), "VOID", null, null).getStatusCode().value())
                .isEqualTo(200);
        // The voided buy is made one of TCS at Upstox, so the two corrections differ in stock and broker
        registerIsins("TCS");
        TransactionEntity voided = transactionRepository.findById(moved.getId()).orElseThrow();
        voided.setStockCode("TCS");
        voided.setBrokerName(BrokerName.UPSTOX);
        transactionRepository.save(voided);

        // When / Then
        assertThat(corrected("")).containsExactly(moved.getId(), saleId);
        assertThat(corrected("?stockCode=INFY")).containsExactly(saleId);
        assertThat(corrected("?brokerName=UPSTOX")).containsExactly(moved.getId());
        assertThat(corrected("?stockCode=INFY&brokerName=UPSTOX")).isEmpty();
        assertThat(corrected("?accountHolderId=" + ownHolderId(EMAIL))).containsExactly(moved.getId(), saleId);
        assertThat(corrected("?accountHolderId=" + ownHolderId(OTHER))).isEmpty();
        assertThat(corrected("?stockCode=&accountHolderId=")).hasSize(2);
        assertThat(ok(call(HttpMethod.GET, PATH + "/amendments?stockCode=INFY", EMAIL, null)).at("/page/totalElements").asInt()).isOne();
    }

    /** @return the trades whose corrections are listed, newest first */
    private List<String> corrected(String narrowed) {
        return ok(call(HttpMethod.GET, PATH + "/amendments" + narrowed, EMAIL, null)).get("content").valueStream()
                .map(row -> row.get("transactionId").asString()).toList();
    }

    /** @return the sale's id */
    private String tenBoughtAndFourSold() {
        buy(EMAIL, 10, 100, "2024-05-01");
        buy(EMAIL, -4, 120, "2024-05-02");
        return transactionRepository.findByEmail(EMAIL).stream()
                .filter(row -> row.getTransactionType() == TransactionType.SELL).findFirst().orElseThrow().getId();
    }

    private static JsonNode ok(ResponseEntity<String> answer) {
        assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(200);
        return JSON.readTree(answer.getBody());
    }

    private void intraday(String email, String side, double quantity, double price) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("accountHolderId", ownHolderId(email));
        body.put("transactionType", side);
        body.put("price", price);
        body.put("quantity", quantity);
        body.put("transactionDate", "2024-05-03");
        body.put("tradeNature", "INTRADAY");
        assertThat(call(HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", email, body).getStatusCode().value())
                .isEqualTo(200);
    }

    private void buy(String email, double quantity, double price, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("accountHolderId", ownHolderId(email));
        body.put("transactionType", quantity > 0 ? "BUY" : "SELL");
        body.put("price", price);
        body.put("quantity", Math.abs(quantity));
        body.put("transactionDate", date);
        assertThat(call(HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", email, body).getStatusCode().value())
                .isEqualTo(200);
    }

    private ResponseEntity<String> amend(String email, String id, String kind, Double quantity, Double price) {
        Map<String, Object> body = new HashMap<>();
        body.put("kind", kind);
        body.put("reason", "W-540k test correction");
        if (quantity != null) {
            body.put("quantity", quantity);
        }
        if (price != null) {
            body.put("price", price);
        }
        return call(HttpMethod.POST, "/api/v1/me/portfolio/transactions/" + id + "/amendments", email, body);
    }

    private ResponseEntity<String> call(HttpMethod method, String path, String email, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(generateToken(email));
        return exchange(URI.create(serverUrl + path), method,
                new HttpEntity<>(body, headers), String.class);
    }

    private List<AssetEntity> lots() {
        return portfolioRepository.findByEmail(EMAIL).stream().filter(lot -> lot.getQuantity() != 0).toList();
    }
}
