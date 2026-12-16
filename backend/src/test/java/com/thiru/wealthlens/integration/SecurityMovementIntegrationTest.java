package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.repository.SecurityMovementRepository;
import io.restassured.RestAssured;
import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

/** The security movement routes: a credit stored and its lot rebuilt into the holding (W-540h1). */
class SecurityMovementIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "movements@example.com";
    private static final String ROUTE = "/api/v1/me/portfolio/movements";

    @Autowired
    private SecurityMovementRepository securityMovementRepository;

    private ResponseEntity<String> call(String email, HttpMethod method, String path, Object body) {
        RestTemplate client = new RestTemplate();
        client.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(email));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return client.exchange(URI.create("http://localhost:" + RestAssured.port + path), method, new HttpEntity<>(body, headers),
                String.class);
    }

    private static JsonNode json(ResponseEntity<String> response) {
        assertThat(response.getStatusCode().is2xxSuccessful()).as(response.getBody()).isTrue();
        return JsonMapper.builder().build().readTree(response.getBody());
    }

    private Map<String, Object> ipoCredit() {
        Map<String, Object> body = new HashMap<>();
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("stockCode", "MEESHO");
        body.put("stockName", "Meesho");
        body.put("isin", isinFor("MEESHO"));
        body.put("direction", "CREDIT");
        body.put("reasonCode", "IPO_CREDIT");
        body.put("quantity", 135.0);
        body.put("movementDate", "2025-12-10");
        body.put("unitCost", 167.55);
        return body;
    }

    @Test
    void record_whenAnIpoCreditIsPosted_answers201AndTheLotAppearsInTheHolding() {
        // When
        ResponseEntity<String> response = call(OWNER, HttpMethod.POST, ROUTE, ipoCredit());

        // Then — 201 with the movement as recorded
        assertThat(response.getStatusCode().value()).isEqualTo(201);
        JsonNode movement = JsonMapper.builder().build().readTree(response.getBody());
        assertThat(movement.get("reasonCode").asString()).isEqualTo("IPO_CREDIT");
        assertThat(movement.get("quantity").asDouble()).isEqualTo(135.0);
        assertThat(movement.get("movementDate").asString()).isEqualTo("2025-12-10");

        // And the lot it makes is in the holding, from the credit date and the stated cost
        JsonNode lots = json(call(OWNER, HttpMethod.GET, "/api/v1/me/portfolio/stocks/MEESHO", null));
        assertThat(lots.size()).isEqualTo(1);
        assertThat(lots.get(0).get("quantity").asDouble()).isEqualTo(135.0);
        assertThat(lots.get(0).get("price").asDouble()).isEqualTo(167.55);
        assertThat(lots.get(0).get("transactionDate").asString()).isEqualTo("2025-12-10");
    }

    @Test
    void movements_whenOneIsRecorded_listsIt() {
        // Given
        call(OWNER, HttpMethod.POST, ROUTE, ipoCredit());

        // When
        JsonNode listed = json(call(OWNER, HttpMethod.GET, ROUTE + "?stockCode=MEESHO&reasonCode=IPO_CREDIT", null));

        // Then
        assertThat(listed.size()).isEqualTo(1);
        assertThat(listed.get(0).get("stockCode").asString()).isEqualTo("MEESHO");
    }

    @Test
    void record_whenTheMovementIsOutward_answers400NamingTheTransferRoute() {
        // Given
        Map<String, Object> body = ipoCredit();
        body.put("direction", "DEBIT");

        // When
        ResponseEntity<String> refused = call(OWNER, HttpMethod.POST, ROUTE, body);

        // Then
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains("GIFT or FAMILY_TRANSFER")
                .contains("POST /api/v1/me/portfolio/custody-transfers");
        assertThat(securityMovementRepository.findByEmail(OWNER)).isEmpty();
    }

    @Test
    void record_whenTheQuantityIsZero_answers400AndStoresNothing() {
        // Given
        Map<String, Object> body = ipoCredit();
        body.put("quantity", 0.0);

        // When
        ResponseEntity<String> refused = call(OWNER, HttpMethod.POST, ROUTE, body);

        // Then
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains("A movement's quantity must be above zero");
        assertThat(securityMovementRepository.findByEmail(OWNER)).isEmpty();
    }

    @Test
    void record_whenAnEsopCreditStatesItsUnitCost_storesTheLotAtThatCost() {
        // Given
        Map<String, Object> body = ipoCredit();
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
        body.put("isin", isinFor("INFY"));
        body.put("reasonCode", "ESOP_CREDIT");
        body.put("allotmentOrTransferDate", "2025-06-10");
        body.put("unitCost", 1500.0);

        // When
        ResponseEntity<String> response = call(OWNER, HttpMethod.POST, ROUTE, body);

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(201);
        List<SecurityMovementEntity> stored = securityMovementRepository.findByEmail(OWNER);
        assertThat(stored).extracting(SecurityMovementEntity::getStockCode).containsExactly("INFY");
        assertThat(stored.getFirst().getUnitCost()).isEqualTo(1500.0);
    }
}
