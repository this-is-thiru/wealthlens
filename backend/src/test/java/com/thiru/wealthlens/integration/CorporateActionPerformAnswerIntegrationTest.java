package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import io.restassured.RestAssured;
import java.net.URI;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The quarterly perform's answer (W-540d3b): what it considered, what it performed and the keys it rebuilt, what it skipped and
 * why. The route is `PUT /api/v1/me/corporate-actions/perform`; the request body is unchanged. No rate cards.
 */
class CorporateActionPerformAnswerIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "perform-answer@example.com";
    private static final String PERFORM = "/api/v1/me/corporate-actions/perform";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("INFY", "RELIANCE");
    }

    @Test
    void perform_whenASplitIsRecordedAfterALaterSale_answersTheActionAndTheRebuiltKey() {
        // Given: 10 bought at ₹1,000 (1 Jan) and 6 sold at ₹520 (1 Mar), before the split is recorded
        trade("INFY", "BUY", 10, 1000, "2024-01-01");
        trade("INFY", "SELL", 6, 520, "2024-03-01");
        split("INFY", LocalDate.of(2024, 2, 1));

        // When
        JsonNode answer = perform("JANUARY", 2024);

        // Then: one action performed, one key rebuilt
        assertThat(answer.get("actions").size()).as(answer::toString).isEqualTo(1);
        JsonNode action = answer.get("actions").get(0);
        assertThat(action.get("type").asString()).isEqualTo("STOCK_SPLIT");
        assertThat(action.get("stockCode").asString()).isEqualTo("INFY");
        assertThat(action.get("recordDate").asString()).isEqualTo("2024-02-01");
        assertThat(action.get("brokerName").asString()).isEqualTo("ZERODHA");
        assertThat(action.get("outcome").asString()).isEqualTo("PERFORMED");
        assertThat(action.get("holdings").size()).isEqualTo(1);
        JsonNode holding = action.get("holdings").get(0);
        assertThat(holding.get("stockCode").asString()).isEqualTo("INFY");
        assertThat(holding.get("accountHolderId").asString()).isEqualTo(ownHolderId(EMAIL));
        assertThat(holding.get("status").asString()).isEqualTo("REBUILT");
        assertMoney(120.0, delivery(profitAndLoss()).get("profit").asDouble());
    }

    @Test
    void perform_whenTheApplyAlreadyMatchesTheReplay_answersTheKeyUnchanged() {
        // Given: 10 bought at ₹1,000 and a split the apply itself writes
        trade("INFY", "BUY", 10, 1000, "2024-01-01");
        split("INFY", LocalDate.of(2024, 2, 1));

        // When
        JsonNode answer = perform("JANUARY", 2024);

        // Then
        JsonNode action = answer.get("actions").get(0);
        assertThat(action.get("outcome").asString()).isEqualTo("PERFORMED");
        assertThat(action.get("holdings").get(0).get("status").asString()).isEqualTo("UNCHANGED");
    }

    @Test
    void perform_whenTheActionWasAlreadyPerformed_answersItSo() {
        // Given: an action performed once
        trade("INFY", "BUY", 10, 1000, "2024-01-01");
        split("INFY", LocalDate.of(2024, 2, 1));
        perform("JANUARY", 2024);

        // When the same quarter is performed again
        JsonNode answer = perform("JANUARY", 2024);

        // Then
        JsonNode action = answer.get("actions").get(0);
        assertThat(action.get("outcome").asString()).isEqualTo("ALREADY_PERFORMED");
        assertThat(action.get("reason").asString()).contains("already performed");
        assertThat(action.get("holdings").size()).isZero();
    }

    @Test
    void perform_whenATradeWaitsBeforeTheRecordDate_answersSkippedWithItsReason() {
        // Given: a bonus with an allotment date, and a buy of its stock dated before the record date still waiting
        CorporateActionEntity bonus = new CorporateActionEntity();
        bonus.setStockCode("RELIANCE");
        bonus.setStockName("Reliance Industries");
        bonus.setType(CorporateActionType.BONUS);
        bonus.setAssetType(AssetType.EQUITY);
        bonus.setRecordDate(LocalDate.of(2024, 1, 15));
        bonus.setExDate(LocalDate.of(2024, 1, 20));
        bonus.setAllotmentDate(LocalDate.of(2024, 1, 18));
        bonus.setRatio("1:1");
        bonus.setPriority(1);
        corporateActionRepository.save(bonus);
        TransactionEntity waiting = new TransactionEntity();
        waiting.setEmail(EMAIL);
        waiting.setAccountHolderId(ownHolderId(EMAIL));
        waiting.setStockCode("RELIANCE");
        waiting.setStockName("Reliance Industries");
        waiting.setBrokerName(BrokerName.ZERODHA);
        waiting.setAssetType(AssetType.EQUITY);
        waiting.setQuantity(50.0);
        waiting.setPrice(2600.0);
        waiting.setTransactionType(TransactionType.BUY);
        waiting.setTransactionDate(LocalDate.of(2024, 1, 10));
        savePendingTemporary(waiting);

        // When
        JsonNode answer = perform("JANUARY", 2024);

        // Then: skipped, with a reason the owner can act on, and no keys rebuilt
        JsonNode action = answer.get("actions").get(0);
        assertThat(action.get("outcome").asString()).isEqualTo("SKIPPED");
        assertThat(action.get("reason").asString()).contains("waiting");
        assertThat(action.get("holdings").size()).isZero();
        assertThat(appliedCorporateActionRepository.findAll()).isEmpty();
    }

    private CorporateActionEntity split(String stockCode, LocalDate recordDate) {
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode(stockCode);
        split.setStockName(stockCode);
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRecordDate(recordDate);
        split.setExDate(recordDate);
        split.setRatio("2:1");
        split.setPriority(1);
        return corporateActionRepository.save(split);
    }

    private void trade(String stockCode, String side, double quantity, double price, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", stockCode);
        body.put("stockName", stockCode);
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("accountHolderId", ownHolderId(EMAIL));
        body.put("transactionType", side);
        body.put("price", price);
        body.put("quantity", quantity);
        body.put("transactionDate", date);
        ResponseEntity<String> traded = call(HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", "USER", body);
        assertThat(traded.getStatusCode().value()).as(traded.getBody()).isEqualTo(200);
    }

    private JsonNode perform(String month, int year) {
        Map<String, Object> body = new HashMap<>();
        body.put("month", month);
        body.put("year", year);
        body.put("brokerName", "ZERODHA");
        ResponseEntity<String> answered = call(HttpMethod.PUT, PERFORM, "USER", body);
        assertThat(answered.getStatusCode().value()).as(answered.getBody()).isEqualTo(200);
        return JSON.readTree(answered.getBody());
    }

    private JsonNode profitAndLoss() {
        String path = "/api/v1/me/portfolio/profit-and-loss?financialYear=2023-2024&accountHolderId=" + ownHolderId(EMAIL);
        ResponseEntity<String> answered = call(HttpMethod.GET, path, "USER", null);
        assertThat(answered.getStatusCode().value()).as(answered.getBody()).isEqualTo(200);
        return JSON.readTree(answered.getBody());
    }

    private static JsonNode delivery(JsonNode pnl) {
        return pnl.get("realisedProfits").get("gainsByAssetAndSegment").get("EQUITY").get("DELIVERY");
    }

    private ResponseEntity<String> call(HttpMethod method, String path, String role, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(generateToken(EMAIL, role));
        RestTemplate client = new RestTemplate();
        client.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        return client.exchange(URI.create("http://localhost:" + RestAssured.port + path), method,
                new HttpEntity<>(body, headers), String.class);
    }
}
