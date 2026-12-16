package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.repository.SecurityMovementRepository;
import io.restassured.RestAssured;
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
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The security movement routes: a credit stored and its lot rebuilt into the holding (W-540h1). */
class SecurityMovementIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "movements@example.com";
    private static final String ROUTE = "/api/v1/me/portfolio/movements";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private SecurityMovementRepository securityMovementRepository;

    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("MEESHO", "INFY", "ESOPCO");
    }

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

    private ResponseEntity<String> trade(String email, String stockCode, String side, double quantity, double price, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", stockCode);
        body.put("stockName", stockCode);
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("price", price);
        body.put("quantity", quantity);
        body.put("transactionType", side);
        body.put("transactionDate", date);
        return call(email, HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", body);
    }

    private Map<String, Object> esopCredit(String stockCode, String movementDate, String allotmentDate) {
        Map<String, Object> body = ipoCredit();
        body.put("stockCode", stockCode);
        body.put("stockName", stockCode);
        body.put("isin", isinFor(stockCode));
        body.put("reasonCode", "ESOP_CREDIT");
        body.put("quantity", 10.0);
        body.put("movementDate", movementDate);
        body.put("allotmentOrTransferDate", allotmentDate);
        body.put("unitCost", 1500.0);
        return body;
    }

    @Test
    void record_whenEsopAllotmentDateIsAfterCreditDate_answers400NamingBothDates() {
        // Given — allotted after the credit date (W-574)
        Map<String, Object> body = esopCredit("INFY", "2025-02-02", "2025-02-03");

        // When
        ResponseEntity<String> refused = call(OWNER, HttpMethod.POST, ROUTE, body);

        // Then
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains("2025-02-03").contains("2025-02-02");
        assertThat(securityMovementRepository.findByEmail(OWNER)).isEmpty();
    }

    @Test
    void record_whenAnIpoCreditIsPostedTwice_refusesNamingTheStoredOneAndLeavesOneLot() {
        // Given
        ResponseEntity<String> first = call(OWNER, HttpMethod.POST, ROUTE, ipoCredit());
        assertThat(first.getStatusCode().value()).as(first.getBody()).isEqualTo(201);
        String storedId = JSON.readTree(first.getBody()).get("id").asString();

        // When
        ResponseEntity<String> second = call(OWNER, HttpMethod.POST, ROUTE, ipoCredit());

        // Then — refused naming the stored movement; one movement and one lot remain
        assertThat(second.getStatusCode().value()).isEqualTo(400);
        assertThat(second.getBody()).contains(storedId).contains("already recorded");
        assertThat(securityMovementRepository.findByEmail(OWNER)).hasSize(1);
        assertThat(json(call(OWNER, HttpMethod.GET, "/api/v1/me/portfolio/stocks/MEESHO", null)).size()).isEqualTo(1);
    }

    @Test
    void record_whenEsopCreditArrivedAfterSaleDate_saleTakesOwnLotAndRefusesWithNoOtherLot() {
        // Given — own lot bought 10 Jan; ESOP allotted 1 Jan but credited 2 Feb; sale on 15 Jan (W-574)
        assertThat(trade(OWNER, "INFY", "BUY", 10, 100, "2025-01-10").getStatusCode().value()).isEqualTo(200);
        ResponseEntity<String> posted = call(OWNER, HttpMethod.POST, ROUTE, esopCredit("INFY", "2025-02-02", "2025-01-01"));
        assertThat(posted.getStatusCode().value()).as(posted.getBody()).isEqualTo(201);

        // When
        ResponseEntity<String> sale = trade(OWNER, "INFY", "SELL", 4, 150, "2025-01-15");

        // Then — accepted against the own lot; the ESOP lot keeps its allotment date and is available from 2 Feb
        assertThat(sale.getStatusCode().value()).as(sale.getBody()).isEqualTo(200);
        List<AssetEntity> lots = portfolioRepository.findByEmailAndStockCodeOrderByTransactionDate(OWNER, "INFY");
        assertThat(lots).hasSize(2);
        assertThat(lots).anySatisfy(lot -> {
            assertThat(lot.getTransactionDate()).isEqualTo(LocalDate.of(2025, 1, 10));
            assertThat(lot.getQuantity()).isEqualTo(6.0);
        });
        assertThat(lots).anySatisfy(lot -> {
            assertThat(lot.getTransactionDate()).isEqualTo(LocalDate.of(2025, 1, 1));
            assertThat(lot.getAvailableFrom()).isEqualTo(LocalDate.of(2025, 2, 2));
            assertThat(lot.getQuantity()).isEqualTo(10.0);
        });
        // With no other lot a sale before the credit date is refused
        ResponseEntity<String> esopPosted = call(OWNER, HttpMethod.POST, ROUTE, esopCredit("ESOPCO", "2025-02-02", "2025-01-01"));
        assertThat(esopPosted.getStatusCode().value()).as(esopPosted.getBody()).isEqualTo(201);
        ResponseEntity<String> refused = trade(OWNER, "ESOPCO", "SELL", 1, 150, "2025-01-15");
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void voidMovement_whenOwnCredit_removesTheLotAndSecondVoidChangesNothing() {
        // Given
        ResponseEntity<String> posted = call(OWNER, HttpMethod.POST, ROUTE, ipoCredit());
        String id = JSON.readTree(posted.getBody()).get("id").asString();

        // When
        ResponseEntity<String> voided = call(OWNER, HttpMethod.POST, ROUTE + "/" + id + "/void", null);

        // Then — the lot is gone and a second void changes nothing
        assertThat(voided.getStatusCode().value()).as(voided.getBody()).isEqualTo(200);
        assertThat(JSON.readTree(voided.getBody()).get("voided").asBoolean()).isTrue();
        assertThat(json(call(OWNER, HttpMethod.GET, "/api/v1/me/portfolio/stocks/MEESHO", null)).size()).isZero();
        ResponseEntity<String> again = call(OWNER, HttpMethod.POST, ROUTE + "/" + id + "/void", null);
        assertThat(again.getStatusCode().value()).as(again.getBody()).isEqualTo(200);
        assertThat(JSON.readTree(again.getBody()).get("voided").asBoolean()).isTrue();
        assertThat(json(call(OWNER, HttpMethod.GET, "/api/v1/me/portfolio/stocks/MEESHO", null)).size()).isZero();
        assertThat(securityMovementRepository.findByEmail(OWNER)).singleElement()
                .satisfies(movement -> assertThat(movement.isVoided()).isTrue());
    }

    @Test
    void voidMovement_whenALaterSaleWouldNoLongerFit_refusesAndLeavesTheMovementAndLot() {
        // Given — credit 10 on 10 Dec, sale of 2 on 15 Dec
        Map<String, Object> credit = ipoCredit();
        credit.put("quantity", 10.0);
        credit.put("unitCost", 100.0);
        ResponseEntity<String> posted = call(OWNER, HttpMethod.POST, ROUTE, credit);
        String id = JSON.readTree(posted.getBody()).get("id").asString();
        assertThat(trade(OWNER, "MEESHO", "SELL", 2, 150, "2025-12-15").getStatusCode().value()).isEqualTo(200);

        // When
        ResponseEntity<String> refused = call(OWNER, HttpMethod.POST, ROUTE + "/" + id + "/void", null);

        // Then — refused, and the movement and remaining 8 units stay
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains("not voided");
        assertThat(securityMovementRepository.findById(id).orElseThrow().isVoided()).isFalse();
        List<AssetEntity> lots = portfolioRepository.findByEmailAndStockCodeOrderByTransactionDate(OWNER, "MEESHO");
        assertThat(lots).singleElement().satisfies(lot -> assertThat(lot.getQuantity()).isEqualTo(8.0));
    }

    @Test
    void voidMovement_whenAnotherUserNamesTheId_answersAsNotFound() {
        // Given
        String id = JSON.readTree(call(OWNER, HttpMethod.POST, ROUTE, ipoCredit()).getBody()).get("id").asString();

        // When
        ResponseEntity<String> refused = call("someone-else@example.com", HttpMethod.POST, ROUTE + "/" + id + "/void", null);

        // Then
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains("No security movement found with id: " + id);
        assertThat(securityMovementRepository.findById(id).orElseThrow().isVoided()).isFalse();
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
