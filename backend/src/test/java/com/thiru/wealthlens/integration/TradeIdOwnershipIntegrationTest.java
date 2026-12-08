package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import io.restassured.RestAssured;
import java.net.URI;
import java.util.LinkedHashMap;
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

/**
 * The id a trade is stored under is the server's (W-385a, D-911): a body naming {@code tempTransactionId} once became the saved
 * row's id, so a buy naming another user's transaction replaced it.
 */
class TradeIdOwnershipIntegrationTest extends AbstractIntegrationTest {

    /** The codes these tests trade, so each trade carries an ISIN (W-522). */
    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("RELIANCE", "TCS");
    }

    private static final String OWNER = "trade-owner@example.com";
    private static final String OTHER = "trade-other@example.com";

    @Test
    void addTransactionV2_whenTheBodyNamesAnotherUsersTransactionId_recordsANewTradeAndLeavesTheirsAlone() {
        // Given
        assertThat(postV2(OWNER, buy("RELIANCE")).getStatusCode().value()).isEqualTo(200);
        TransactionEntity owned = transactionRepository.findByEmail(OWNER).get(0);
        Map<String, Object> naming = buy("TCS");
        naming.put("tempTransactionId", owned.getId());

        // When
        ResponseEntity<String> response = postV2(OTHER, naming);

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        List<TransactionEntity> ownersTrades = transactionRepository.findByEmail(OWNER);
        List<TransactionEntity> othersTrades = transactionRepository.findByEmail(OTHER);
        assertThat(ownersTrades).extracting(TransactionEntity::getId).containsExactly(owned.getId());
        assertThat(ownersTrades.get(0).getStockCode()).isEqualTo("RELIANCE");
        assertThat(othersTrades).hasSize(1);
        assertThat(othersTrades.get(0).getId()).isNotEqualTo(owned.getId());
        assertThat(othersTrades.get(0).getSourceTempTransactionId()).isNull();
    }

    private static Map<String, Object> buy(String stockCode) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("stockCode", stockCode);
        body.put("stockName", stockCode);
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("price", 100.0);
        body.put("quantity", 10.0);
        body.put("transactionType", "BUY");
        body.put("transactionDate", "2025-06-10");
        body.put("brokerCharges", 0.0);
        body.put("miscCharges", 0.0);
        body.put("timezoneId", "Asia/Kolkata");
        return body;
    }

    private ResponseEntity<String> postV2(String email, Map<String, Object> body) {
        RestTemplate rest = new RestTemplate();
        rest.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(email));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return rest.exchange(URI.create("http://localhost:" + RestAssured.port + "/api/v1/me/portfolio/transaction/v2"),
                HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
    }
}
