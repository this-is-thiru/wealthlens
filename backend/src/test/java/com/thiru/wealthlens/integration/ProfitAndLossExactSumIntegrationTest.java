package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertCanonical;
import static org.assertj.core.api.Assertions.assertThat;

import io.restassured.RestAssured;
import java.net.URI;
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
 * W-509: the live fold sums each period exactly and rounds once. Three units, each bought at
 * ₹100.000 and sold at ₹100.004 on its own day, write three outcome rows whose sell amounts are
 * 100.004 each. Folded with {@code TMoney.add} the running total rounds to ₹300.00 after every sale;
 * their exact sum, 300.012, rounded once, is ₹300.01. Each sale's profit ₹0.004 is already canonical
 * per row, so the year's profit stays ₹0.00.
 */
class ProfitAndLossExactSumIntegrationTest extends AbstractIntegrationTest {

    /** The code these tests trade, so each trade carries an ISIN (W-522). */
    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("INFY");
    }

    private static final String OWNER = "pnl-exact@example.com";
    private static final String YEAR = "2025-2026";
    private static final String TRADE = "/api/v1/me/portfolio/transaction/v2";
    private static final String PNL = "/api/v1/me/portfolio/profit-and-loss?financialYear=";

    private ResponseEntity<String> call(String email, String role, HttpMethod method, String path, Object body) {
        RestTemplate client = new RestTemplate();
        client.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(email, role));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return client.exchange(URI.create("http://localhost:" + RestAssured.port + path), method, new HttpEntity<>(body, headers),
                String.class);
    }

    private static JsonNode json(ResponseEntity<String> response) {
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        return JsonMapper.builder().build().readTree(response.getBody());
    }

    private void trade(String holderId, String side, double quantity, double price, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("accountHolderId", holderId);
        body.put("transactionType", side);
        body.put("price", price);
        body.put("quantity", quantity);
        body.put("transactionDate", date);
        ResponseEntity<String> traded = call(OWNER, "USER", HttpMethod.POST, TRADE, body);
        assertThat(traded.getStatusCode().value()).as(traded.getBody()).isEqualTo(200);
    }

    private static JsonNode delivery(JsonNode pnl) {
        return pnl.get("realisedProfits").get("gainsByAssetAndSegment").get("EQUITY").get("DELIVERY");
    }

    @Test
    void recordSale_whenSalesCarryFractionsOfAPaisa_sumsThePeriodExactly() {
        // Given -- three units, each bought at ₹100.000 and sold at ₹100.004 on its own day
        String holder = ownHolderId(OWNER);
        trade(holder, "BUY", 1, 100.000, "2026-01-05");
        trade(holder, "SELL", 1, 100.004, "2026-01-06");
        trade(holder, "BUY", 1, 100.000, "2026-01-08");
        trade(holder, "SELL", 1, 100.004, "2026-01-09");
        trade(holder, "BUY", 1, 100.000, "2026-01-12");
        trade(holder, "SELL", 1, 100.004, "2026-01-13");

        // When
        JsonNode pnl = json(call(OWNER, "USER", HttpMethod.GET, PNL + YEAR, null));

        // Then -- 3 × 100.004 = 300.012 rounded once; each sale's profit 0.004 is canonical 0.00
        JsonNode year = delivery(pnl);
        assertCanonical("year sell amount", 300.01, year.get("sellAmount").asDouble());
        assertCanonical("year profit", 0.00, year.get("profit").asDouble());
        assertCanonical("January sell amount", 300.01,
                year.get("monthlyReport").get("JANUARY").get("sellAmount").asDouble());
    }

    @Test
    void recordSale_whenOtherHoldersAndYearEdgesHaveSales_sumsOnlyTheHoldersYear() {
        // Given — W-604 p3 (D-1480): holder 2 sells in FY 2023-24; holder 1 sells on the day before, both endpoints, and day after
        String holder1 = ownHolderId(OWNER);
        String holder2 = holderId(OWNER, "Spouse");
        trade(holder1, "BUY", 40, 100, "2023-03-01");
        trade(holder2, "BUY", 10, 100, "2023-03-01");
        trade(holder2, "SELL", 10, 150, "2023-06-01");
        trade(holder1, "SELL", 10, 110, "2023-03-31");
        trade(holder1, "SELL", 10, 120, "2023-04-01");
        trade(holder1, "SELL", 10, 130, "2024-03-31");
        trade(holder1, "SELL", 10, 140, "2024-04-01");

        // When
        JsonNode pnl = json(call(OWNER, "USER", HttpMethod.GET, PNL + "2023-2024&accountHolderId=" + holder1, null));

        // Then — 10 × 120 + 10 × 130 = 2,500.00; 2023-03-31, 2024-04-01 and holder 2's 1,500 are excluded
        assertCanonical("year sell amount", 2500.00, delivery(pnl).get("sellAmount").asDouble());
    }
}
