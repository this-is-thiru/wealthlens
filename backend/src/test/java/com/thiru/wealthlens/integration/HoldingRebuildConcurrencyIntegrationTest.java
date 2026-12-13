package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import io.restassured.RestAssured;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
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

/**
 * The admin rebuild takes the holding's lock like a trade does (W-540m): run together on the same key, they leave one outcome and
 * lose no lot.
 */
class HoldingRebuildConcurrencyIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "rebuild-concurrency@example.com";
    private static final String REBUILD = "/api/v1/admin/portfolio/users/" + EMAIL + "/holding-rebuild";

    @BeforeEach
    void registerTheTradedIsin() {
        registerIsins("INFY");
    }

    @Test
    void rebuildAndTrade_whenRunTogether_leaveOneOutcome() throws Exception {
        // Given — 10 bought on 2024-01-10
        assertThat(trade("BUY", 10, 1000, "2024-01-10").getStatusCode().value()).isEqualTo(200);

        // When — an admin rebuild of the key and a sale of 4 run together
        CompletableFuture<Integer> rebuilt = CompletableFuture.supplyAsync(() -> rebuild().getStatusCode().value());
        CompletableFuture<Integer> sold = CompletableFuture.supplyAsync(
                () -> trade("SELL", 4, 1100, "2024-02-01").getStatusCode().value());

        // Then — the sale is recorded, and 10 − 4 = 6 are held: no lot lost to the race (either order gives the same)
        assertThat(sold.get(30, TimeUnit.SECONDS)).isEqualTo(200);
        assertThat(rebuilt.get(30, TimeUnit.SECONDS)).isEqualTo(200);
        assertThat(tradeOutcomeRepository.findByEmail(EMAIL)).hasSize(1);
        assertThat(portfolioRepository.findByEmail(EMAIL).stream().filter(lot -> lot.getQuantity() != 0)
                .mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(6.0);
    }

    private ResponseEntity<String> rebuild() {
        Map<String, Object> body = Map.of("stockCode", "INFY", "brokerName", "ZERODHA", "accountHolderId", ownHolderId(EMAIL));
        return call(HttpMethod.POST, REBUILD, "SUPER_USER", body);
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
