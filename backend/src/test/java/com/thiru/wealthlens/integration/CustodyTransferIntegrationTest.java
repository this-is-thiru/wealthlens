package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import io.restassured.RestAssured;
import java.net.URI;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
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

/** The custody transfer routes: move lots between two brokers of one holder and undo while untouched (W-525a). */
class CustodyTransferIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "custody-transfer@example.com";
    private static final String ROUTE = "/api/v1/me/portfolio/custody-transfers";
    private static final JsonMapper JSON = JsonMapper.builder().build();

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
        return client.exchange(URI.create("http://localhost:" + RestAssured.port + path), method,
                new HttpEntity<>(body, headers), String.class);
    }

    private AssetEntity sourceLot(double quantity) {
        AssetEntity lot = new AssetEntity();
        lot.setEmail(OWNER);
        lot.setAccountHolderId(ownHolderId(OWNER));
        lot.setStockCode("ACME");
        lot.setStockName("Acme Ltd");
        lot.setIsin("INE000A01011");
        lot.setAssetType(AssetType.EQUITY);
        lot.setExchangeName("NSE");
        lot.setBrokerName(BrokerName.ZERODHA);
        lot.setTransactionType(TransactionType.BUY);
        lot.setTransactionDate(LocalDate.of(2025, 1, 1));
        lot.setQuantity(quantity);
        lot.setPrice(100.0);
        lot.setBrokerCharges(quantity * 10.0);
        lot.setMiscCharges(quantity * 2.0);
        return saveAsset(lot);
    }

    private Map<String, Object> request(double quantity) {
        Map<String, Object> body = new HashMap<>();
        body.put("fromBroker", "ZERODHA");
        body.put("toBroker", "UPSTOX");
        body.put("assetType", "EQUITY");
        body.put("stockCode", "ACME");
        body.put("stockName", "Acme Ltd");
        body.put("isin", "INE000A01011");
        body.put("quantity", quantity);
        body.put("transferDate", "2025-02-01");
        body.put("dpCharge", 15.0);
        body.put("notes", "broker move");
        return body;
    }

    @Test
    void record_whenPartialTransferPosted_answers201MovesLotsAndUndoRestoresThem() {
        // Given
        AssetEntity source = sourceLot(10.0);
        String holderId = source.getAccountHolderId();

        // When
        ResponseEntity<String> response = call(OWNER, HttpMethod.POST, ROUTE, request(4.0));

        // Then — 201 and the source keeps 6 while the destination has 4 with pro-rata charges
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(201);
        JsonNode transfer = JSON.readTree(response.getBody());
        String transferId = transfer.get("id").asString();
        assertThat(transfer.get("fromBroker").asString()).isEqualTo("ZERODHA");
        assertThat(transfer.get("toBroker").asString()).isEqualTo("UPSTOX");
        assertThat(transfer.get("dpCharge").asDouble()).isEqualTo(15.0);
        JsonNode link = transfer.get("lots").get(0);
        String destinationId = link.get("destinationLotId").asString();
        assertThat(link.get("movedQuantity").asDouble()).isEqualTo(4.0);
        assertThat(link.get("allocatedBrokerCharges").asDouble()).isEqualTo(40.0);
        assertThat(link.get("allocatedMiscCharges").asDouble()).isEqualTo(8.0);
        AssetEntity reduced = portfolioRepository.findById(source.getId()).orElseThrow();
        assertThat(reduced.getQuantity()).isEqualTo(6.0);
        assertThat(reduced.getBrokerCharges()).isEqualTo(60.0);
        assertThat(reduced.getMiscCharges()).isEqualTo(12.0);
        AssetEntity destination = portfolioRepository.findById(destinationId).orElseThrow();
        assertThat(destination.getBrokerName()).isEqualTo(BrokerName.UPSTOX);
        assertThat(destination.getQuantity()).isEqualTo(4.0);
        assertThat(destination.getTransactionDate()).isEqualTo(LocalDate.of(2025, 1, 1));
        assertThat(destination.getPrice()).isEqualTo(100.0);
        assertThat(destination.getBrokerCharges()).isEqualTo(40.0);
        assertThat(destination.getMiscCharges()).isEqualTo(8.0);

        // And the list route shows it; undo restores the source and removes the destination
        JsonNode listed = JSON.readTree(call(OWNER, HttpMethod.GET, ROUTE + "?stockCode=ACME", null).getBody());
        assertThat(listed.size()).isEqualTo(1);
        assertThat(listed.get(0).get("id").asString()).isEqualTo(transferId);
        ResponseEntity<String> undone = call(OWNER, HttpMethod.DELETE, ROUTE + "/" + transferId, null);
        assertThat(undone.getStatusCode().value()).as(undone.getBody()).isEqualTo(200);
        assertThat(JSON.readTree(undone.getBody()).get("voided").asBoolean()).isTrue();
        AssetEntity restored = portfolioRepository.findById(source.getId()).orElseThrow();
        assertThat(restored.getQuantity()).isEqualTo(10.0);
        assertThat(restored.getBrokerCharges()).isEqualTo(100.0);
        assertThat(restored.getMiscCharges()).isEqualTo(20.0);
        assertThat(portfolioRepository.findById(destinationId)).isEmpty();
        assertThat(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(OWNER, BrokerName.UPSTOX, holderId)).isEmpty();
        JsonNode afterUndo = JSON.readTree(call(OWNER, HttpMethod.GET, ROUTE, null).getBody());
        assertThat(afterUndo.size()).isZero();
        JsonNode withVoided = JSON.readTree(call(OWNER, HttpMethod.GET, ROUTE + "?includeVoided=true", null).getBody());
        assertThat(withVoided.size()).isEqualTo(1);
        assertThat(withVoided.get(0).get("voided").asBoolean()).isTrue();
    }

    @Test
    void record_whenWholeLotMovedAndUndone_deletesAndRecreatesTheSourceLot() {
        // Given
        AssetEntity source = sourceLot(5.0);
        String sourceId = source.getId();

        // When
        ResponseEntity<String> created = call(OWNER, HttpMethod.POST, ROUTE, request(5.0));

        // Then — source is gone, destination holds the lot
        assertThat(created.getStatusCode().value()).as(created.getBody()).isEqualTo(201);
        JsonNode transfer = JSON.readTree(created.getBody());
        String destinationId = transfer.get("lots").get(0).get("destinationLotId").asString();
        assertThat(portfolioRepository.findById(sourceId)).isEmpty();
        assertThat(portfolioRepository.findById(destinationId)).isPresent();

        // When undone, the source returns with its original id and facts
        ResponseEntity<String> undone = call(OWNER, HttpMethod.DELETE, ROUTE + "/" + transfer.get("id").asString(), null);
        assertThat(undone.getStatusCode().value()).as(undone.getBody()).isEqualTo(200);
        AssetEntity restored = portfolioRepository.findById(sourceId).orElseThrow();
        assertThat(restored.getBrokerName()).isEqualTo(BrokerName.ZERODHA);
        assertThat(restored.getQuantity()).isEqualTo(5.0);
        assertThat(restored.getBrokerCharges()).isEqualTo(50.0);
        assertThat(restored.getTransactionDate()).isEqualTo(LocalDate.of(2025, 1, 1));
        assertThat(portfolioRepository.findById(destinationId)).isEmpty();
    }

    @Test
    void record_whenBrokersAreTheSameOrQuantityExceedsHeld_answers400() {
        // Given
        sourceLot(2.0);
        Map<String, Object> sameBroker = request(1.0);
        sameBroker.put("toBroker", "ZERODHA");

        // When / Then
        ResponseEntity<String> refusedBrokers = call(OWNER, HttpMethod.POST, ROUTE, sameBroker);
        assertThat(refusedBrokers.getStatusCode().value()).isEqualTo(400);
        assertThat(refusedBrokers.getBody()).contains("two different brokers");
        ResponseEntity<String> refusedQuantity = call(OWNER, HttpMethod.POST, ROUTE, request(3.0));
        assertThat(refusedQuantity.getStatusCode().value()).isEqualTo(400);
        assertThat(refusedQuantity.getBody()).contains("2 held").contains("3 requested");
    }
}
