package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.repository.SecurityMovementRepository;
import io.restassured.RestAssured;
import java.net.URI;
import java.time.LocalDate;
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

/** The gift movement route: external gifts and tracked-holder gifts with previous-owner facts (W-526). */
class GiftMovementIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "gift-movement@example.com";
    private static final String ROUTE = "/api/v1/me/portfolio/movements";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private SecurityMovementRepository securityMovementRepository;

    private ResponseEntity<String> post(Map<String, Object> body) {
        RestTemplate client = new RestTemplate();
        client.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(OWNER));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return client.exchange(URI.create("http://localhost:" + RestAssured.port + ROUTE), HttpMethod.POST,
                new HttpEntity<>(body, headers), String.class);
    }

    private Map<String, Object> body(MovementDirection direction, String reason, double quantity) {
        Map<String, Object> body = new HashMap<>();
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("stockCode", "ACME");
        body.put("stockName", "Acme Ltd");
        body.put("isin", isinFor("ACME"));
        body.put("direction", direction.name());
        body.put("reasonCode", reason);
        body.put("quantity", quantity);
        body.put("movementDate", "2025-02-01");
        return body;
    }

    @Test
    void record_whenExternalGiftCreditPosted_answers201WithPreviousOwnerLot() {
        // Given
        Map<String, Object> request = body(MovementDirection.CREDIT, "GIFT", 10.0);
        request.put("unitCost", 250.0);
        request.put("previousOwnerAcquisitionDate", "2020-01-15");

        // When
        ResponseEntity<String> response = post(request);

        // Then — 201 with the gift facts, and the lot carries the previous owner's acquisition date and cost
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(201);
        JsonNode movement = JSON.readTree(response.getBody());
        assertThat(movement.get("reasonCode").asString()).isEqualTo("GIFT");
        assertThat(movement.get("previousOwnerAcquisitionDate").asString()).isEqualTo("2020-01-15");
        List<AssetEntity> lots = portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(
                OWNER, BrokerName.ZERODHA, ownHolderId(OWNER));
        assertThat(lots).singleElement().satisfies(lot -> {
            assertThat(lot.getQuantity()).isEqualTo(10.0);
            assertThat(lot.getPrice()).isEqualTo(250.0);
            assertThat(lot.getTransactionDate()).isEqualTo(LocalDate.of(2020, 1, 15));
        });
    }

    @Test
    void record_whenTrackedGiverDebitsLots_answers201AndMovesLotsToReceiver() {
        // Given — giver (own holder) owns 10 ACME; receiver is another holder of the same login
        String giverId = ownHolderId(OWNER);
        String receiverId = holderId(OWNER, "Receiver");
        AssetEntity source = new AssetEntity();
        source.setEmail(OWNER);
        source.setAccountHolderId(giverId);
        source.setStockCode("ACME");
        source.setStockName("Acme Ltd");
        source.setIsin(isinFor("ACME"));
        source.setAssetType(AssetType.EQUITY);
        source.setBrokerName(BrokerName.ZERODHA);
        source.setTransactionType(TransactionType.BUY);
        source.setTransactionDate(LocalDate.of(2025, 1, 1));
        source.setQuantity(10.0);
        source.setPrice(100.0);
        AssetEntity saved = saveAsset(source);
        Map<String, Object> request = body(MovementDirection.DEBIT, "GIFT", 4.0);
        request.put("accountHolderId", giverId);
        request.put("counterpartyHolderId", receiverId);

        // When
        ResponseEntity<String> response = post(request);

        // Then — 201; giver keeps 6, receiver gets 4 at the prior owner's cost and date, and both rows are stored
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(201);
        JsonNode movement = JSON.readTree(response.getBody());
        assertThat(movement.get("direction").asString()).isEqualTo("DEBIT");
        assertThat(movement.get("counterpartyHolderId").asString()).isEqualTo(receiverId);
        assertThat(portfolioRepository.findById(saved.getId()).orElseThrow().getQuantity()).isEqualTo(6.0);
        List<AssetEntity> receiverLots = portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(
                OWNER, BrokerName.ZERODHA, receiverId);
        assertThat(receiverLots).singleElement().satisfies(lot -> {
            assertThat(lot.getQuantity()).isEqualTo(4.0);
            assertThat(lot.getPrice()).isEqualTo(100.0);
            assertThat(lot.getTransactionDate()).isEqualTo(LocalDate.of(2025, 1, 1));
        });
        List<SecurityMovementEntity> rows = securityMovementRepository.findByEmail(OWNER);
        assertThat(rows).extracting(SecurityMovementEntity::getDirection)
                .containsExactlyInAnyOrder(MovementDirection.DEBIT, MovementDirection.CREDIT);
        assertThat(rows).filteredOn(row -> row.getDirection() == MovementDirection.CREDIT).singleElement().satisfies(row -> {
            assertThat(row.getAccountHolderId()).isEqualTo(receiverId);
            assertThat(row.getCounterpartyHolderId()).isEqualTo(giverId);
            assertThat(row.getReasonCode()).isEqualTo(MovementReasonCode.GIFT);
            assertThat(row.getPreviousOwnerAcquisitionDate()).isEqualTo(LocalDate.of(2025, 1, 1));
            assertThat(row.getUnitCost()).isEqualTo(100.0);
        });
    }

    @Test
    void record_whenGiftToSameHolderOrMissingPreviousDate_answers400() {
        // Given — same holder on both sides
        String ownId = ownHolderId(OWNER);
        Map<String, Object> sameHolder = body(MovementDirection.DEBIT, "GIFT", 1.0);
        sameHolder.put("accountHolderId", ownId);
        sameHolder.put("counterpartyHolderId", ownId);

        // When / Then
        ResponseEntity<String> sameResponse = post(sameHolder);
        assertThat(sameResponse.getStatusCode().value()).isEqualTo(400);
        assertThat(sameResponse.getBody()).contains("custody-transfers");
        Map<String, Object> missingDate = body(MovementDirection.CREDIT, "GIFT", 1.0);
        missingDate.put("unitCost", 100.0);
        ResponseEntity<String> missingResponse = post(missingDate);
        assertThat(missingResponse.getStatusCode().value()).isEqualTo(400);
        assertThat(missingResponse.getBody()).contains("previous owner's acquisition date");
    }
}
