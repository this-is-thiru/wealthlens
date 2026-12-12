package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.service.CorporateActionService;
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
import org.springframework.beans.factory.annotation.Autowired;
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
 * What a rebuild keeps and what a holder reads (W-540d2b): one correction per changed key, the *Late split* figures, the route,
 * and none for a rebuild that changes nothing or is refused. No rate cards, so the hand-worked figures carry no charge.
 */
class HoldingCorrectionIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "holding-correction@example.com";
    private static final String YEAR = "2023-2024";
    private static final String REBUILD = "/api/v1/admin/portfolio/users/" + EMAIL + "/holding-rebuild";
    private static final String CORRECTIONS = "/api/v1/me/portfolio/holding-corrections";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private CorporateActionService corporateActionService;

    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("INFY");
    }

    @Test
    void rebuild_whenALateSplitChangesAKey_writesOneCorrectionTheRouteReads() {
        // Given: the approved Late split, stored before its action was performed
        trade("BUY", 10, 1000, "2024-01-01");
        trade("SELL", 6, 520, "2024-03-01");
        performSplit();

        // When
        assertThat(ok(rebuild()).get("status").asString()).isEqualTo("REBUILT");

        // Then: one correction, the key, the date its replay covered from, and the before and after
        JsonNode content = corrections();
        assertThat(content.size()).as(content::toString).isEqualTo(1);
        JsonNode correction = content.get(0);
        assertThat(correction.get("stockCode").asString()).isEqualTo("INFY");
        assertThat(correction.get("brokerName").asString()).isEqualTo("ZERODHA");
        assertThat(correction.get("accountHolderId").asString()).isEqualTo(ownHolderId(EMAIL));
        assertThat(correction.get("fromDate").asString()).isEqualTo("2024-01-01");
        assertThat(correction.get("quantityBefore").asDouble()).isEqualTo(8.0);
        assertThat(correction.get("quantityAfter").asDouble()).isEqualTo(14.0);
        assertMoney(-2880.0, correction.get("realisedGainBefore").get(YEAR).asDouble());
        assertMoney(120.0, correction.get("realisedGainAfter").get(YEAR).asDouble());
        assertThat(correction.get("createdAt").asString()).endsWith("Z");

        // And a second rebuild changes nothing and writes nothing
        assertThat(ok(rebuild()).get("status").asString()).isEqualTo("UNCHANGED");
        assertThat(corrections().size()).isEqualTo(1);
    }

    @Test
    void rebuild_whenTheReplayAgreesAndNothingChanges_writesNoCorrection() {
        // Given: two buys and a sale the trade path made, so a rebuild finds no difference
        trade("BUY", 10, 1000, "2024-01-01");
        trade("SELL", 4, 1100, "2024-02-01");

        // When
        assertThat(ok(rebuild()).get("status").asString()).isEqualTo("UNCHANGED");

        // Then
        assertThat(corrections().size()).isZero();
    }

    @Test
    void rebuild_whenTheKeyHoldsAFlowlessTrade_refusesAndWritesNoCorrection() {
        // Given
        trade("BUY", 10, 1000, "2024-01-01");
        trade("SELL", 6, 520, "2024-03-01");
        TransactionEntity buy = transactionRepository.findByEmail(EMAIL).stream()
                .filter(row -> row.getTransactionType() == TransactionType.BUY).findFirst().orElseThrow();
        buy.setTradeFlow(null);
        transactionRepository.save(buy);

        // When
        JsonNode result = ok(rebuild());

        // Then
        assertThat(result.get("status").asString()).isEqualTo("REFUSED_V1_FLOW");
        assertThat(corrections().size()).isZero();
    }

    private void performSplit() {
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode("INFY");
        split.setStockName("INFY");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRecordDate(LocalDate.of(2024, 2, 1));
        split.setExDate(LocalDate.of(2024, 2, 1));
        split.setRatio("2:1");
        split.setPriority(1);
        corporateActionRepository.save(split);
        corporateActionService.performPendingCorporateAction(EMAIL, split, BrokerName.ZERODHA);
    }

    private void trade(String side, double quantity, double price, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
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

    private ResponseEntity<String> rebuild() {
        Map<String, Object> body = Map.of("stockCode", "INFY", "brokerName", "ZERODHA",
                "accountHolderId", ownHolderId(EMAIL));
        return call(HttpMethod.POST, REBUILD, "SUPER_USER", body);
    }

    private JsonNode corrections() {
        ResponseEntity<String> page = call(HttpMethod.GET, CORRECTIONS, "USER", null);
        assertThat(page.getStatusCode().value()).as(page.getBody()).isEqualTo(200);
        return ok(page).get("content");
    }

    private static JsonNode ok(ResponseEntity<String> response) {
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        return JSON.readTree(response.getBody());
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
