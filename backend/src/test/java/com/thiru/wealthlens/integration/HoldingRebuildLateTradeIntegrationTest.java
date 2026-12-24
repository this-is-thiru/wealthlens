package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import io.restassured.RestAssured;
import java.net.URI;
import java.util.HashMap;
import java.util.List;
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
 * A trade dated before its key's last recorded trade rebuilds the key in the trade's own transaction (W-540d2c): the stored
 * lots and gains become the date-ordered replay instead of FIFO over what was left. No rate cards, so the figures carry no charge.
 */
class HoldingRebuildLateTradeIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "late-trade@example.com";
    private static final String YEAR = "2024-2025";
    private static final String REBUILD = "/api/v1/admin/portfolio/users/" + EMAIL + "/holding-rebuild";
    private static final String CORRECTIONS = "/api/v1/me/portfolio/holding-corrections";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("INFY");
    }

    @Test
    void trade_whenABackdatedBuyLandsBeforeALaterSale_rebuildsTheKeyInsteadOfFifoOverWhatWasLeft() {
        // Given: 4 @ 1,000 (1 Jan) and 6 @ 1,100 (1 May) were sold 10 @ 1,200 (1 Jun): gain 4×200 + 6×100 = 1,400
        trade("BUY", 4, 1000, "2024-01-01");
        trade("BUY", 6, 1100, "2024-05-01");
        trade("SELL", 10, 1200, "2024-06-01");
        assertMoney(1400.0, delivery(profitAndLoss()).get("profit").asDouble());

        // When: a backdated buy of 5 @ 900 (1 Mar) lands before the sale — its date is before the key's last (1 Jun)
        assertThat(recorded(trade("BUY", 5, 900, "2024-03-01"))).isEqualTo("Stock buy added to portfolio");

        // Then: date order takes lot 1 (4), the backdated lot (5) then 1 of lot 2 → 4×200 + 5×300 + 1×100 = 2,400
        assertMoney(2400.0, delivery(profitAndLoss()).get("profit").asDouble());
        List<AssetEntity> open = openLots();
        assertThat(open).hasSize(1);
        assertThat(open.get(0).getQuantity()).isEqualTo(5.0);
        assertMoney(1100.0, open.get(0).getPrice());
        assertThat(ok(call(HttpMethod.GET, REBUILD + "/differences", "SUPER_USER", null)).get("content")).isEmpty();

        // And one correction, the key, the date its replay covered from, and the before and after
        JsonNode content = corrections();
        assertThat(content.size()).as(content::toString).isEqualTo(1);
        JsonNode correction = content.get(0);
        assertThat(correction.get("stockCode").asString()).isEqualTo("INFY");
        assertThat(correction.get("fromDate").asString()).isEqualTo("2024-01-01");
        assertThat(correction.get("quantityBefore").asDouble()).isEqualTo(5.0);
        assertThat(correction.get("quantityAfter").asDouble()).isEqualTo(5.0);
        assertMoney(1400.0, correction.get("realisedGainBefore").get(YEAR).asDouble());
        assertMoney(2400.0, correction.get("realisedGainAfter").get(YEAR).asDouble());

        // An in-order trade after it rebuilds nothing; a repeat submission is a replay and writes none
        trade("BUY", 1, 2000, "2024-07-01");
        assertThat(corrections().size()).as("an in-order trade is not late").isEqualTo(1);
        assertThat(recorded(trade("BUY", 5, 900, "2024-03-01"))).contains("already recorded");
        assertThat(corrections().size()).isEqualTo(1);
    }

    @Test
    void trade_whenALateTradeLandsOnAFlowlessKey_recordsItButWritesNoCorrection() {
        // Given: a key whose buy was recorded before trades named their flow
        trade("BUY", 10, 1000, "2024-01-01");
        trade("SELL", 4, 1200, "2024-06-01");
        TransactionEntity buy = transactionRepository.findByEmail(EMAIL).stream()
                .filter(row -> row.getTransactionType() == TransactionType.BUY).findFirst().orElseThrow();
        buy.setTradeFlow(null);
        transactionRepository.save(onFile(buy));

        // When: a late buy — its rebuild is refused by the writer (Q-d2c1 a)
        trade("BUY", 5, 900, "2024-03-01");

        // Then: the trade stands as recorded, and no correction was written
        assertThat(corrections().size()).isZero();
        assertThat(transactionRepository.findByEmail(EMAIL)).hasSize(3);
    }

    private List<AssetEntity> openLots() {
        return portfolioRepository.findByEmail(EMAIL).stream().filter(lot -> lot.getQuantity() != 0).toList();
    }

    private ResponseEntity<String> trade(String side, double quantity, double price, String date) {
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
        return call(HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", "USER", body);
    }

    private JsonNode profitAndLoss() {
        String path = "/api/v1/me/portfolio/profit-and-loss?financialYear=" + YEAR
                + "&accountHolderId=" + ownHolderId(EMAIL);
        return ok(call(HttpMethod.GET, path, "USER", null));
    }

    private static JsonNode delivery(JsonNode pnl) {
        return pnl.get("realisedProfits").get("gainsByAssetAndSegment").get("EQUITY").get("DELIVERY");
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

    /** A trade answered as plain text, not JSON. */
    private static String recorded(ResponseEntity<String> response) {
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        return response.getBody();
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
