package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import java.net.URI;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The custody transfer routes: move lots between two brokers of one holder and undo while untouched (W-525a). */
class CustodyTransferIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "custody-transfer@example.com";
    private static final String ROUTE = "/api/v1/me/portfolio/custody-transfers";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ResponseEntity<String> call(String email, HttpMethod method, String path, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(email));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return exchange(URI.create(serverUrl + path), method,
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
    void record_whenACustodyTransferCoversAWaitingSale_recordsTheSaleAndNamesIt() {
        // Given
        AssetEntity source = sourceLot(10);
        String holder = source.getAccountHolderId();
        putOnFile(List.of(Map.of("kind", "ISIN", "value", source.getIsin(), "stockCode", "ACME")));
        String sale = waitingSale(OWNER, holder, BrokerName.UPSTOX, source.getIsin(), 4);

        // When
        ResponseEntity<String> response = call(OWNER, HttpMethod.POST, ROUTE, request(10));

        // Then
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(201);
        JsonNode released = JSON.readTree(response.getBody()).get("released");
        assertThat(released.size()).isEqualTo(1);
        assertThat(released.get(0).get("id").asString()).isEqualTo(sale);
        assertThat(released.get(0).get("status").asString()).isEqualTo("RECORDED");
        assertThat(pendingTradeRepository.findById(sale).orElseThrow().getStatus()).isEqualTo(PendingTradeStatus.RECORDED);
        assertThat(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(OWNER, BrokerName.UPSTOX, holder))
                .extracting(AssetEntity::getQuantity).containsExactly(6.0);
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
        assertThat(transfer.get("accountHolderName").asString()).isEqualTo("Self");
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
        assertThat(listed.get(0).get("accountHolderName").asString()).isEqualTo("Self");
        ResponseEntity<String> undone = call(OWNER, HttpMethod.DELETE, ROUTE + "/" + transferId, null);
        assertThat(undone.getStatusCode().value()).as(undone.getBody()).isEqualTo(200);
        assertThat(JSON.readTree(undone.getBody()).get("voided").asBoolean()).isTrue();
        assertThat(JSON.readTree(undone.getBody()).get("accountHolderName").asString()).isEqualTo("Self");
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
    void preview_whenATransferWouldMoveShares_saysBothBrokersAndKeepsNothing() {
        // Given — 10 held at Zerodha
        AssetEntity source = sourceLot(10.0);
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.instruments SET name = 'Acme Limited' WHERE stock_code = 'ACME'");

        // When
        JsonNode effect = JSON.readTree(call(OWNER, HttpMethod.POST, ROUTE + "/preview", request(4.0)).getBody());

        // Then — 4 would go to Upstox, and no year's gain changes
        assertThat(effect.get("holdings").size()).isEqualTo(2);
        for (JsonNode held : effect.get("holdings")) {
            boolean sender = "ZERODHA".equals(held.get("brokerName").asString());
            assertThat(held.get("quantityBefore").asDouble()).isEqualTo(sender ? 10.0 : 0.0);
            assertThat(held.get("quantityAfter").asDouble()).isEqualTo(sender ? 6.0 : 4.0);
            assertThat(held.get("stockName").asString()).isEqualTo("Acme Limited");
            assertThat(held.get("instrumentKind").asString()).isEqualTo("COMPANY_SHARE");
            assertThat(held.get("accountHolderName").asString()).isEqualTo("Self");
        }
        assertThat(effect.get("years").size()).isZero();
        assertThat(portfolioRepository.findByEmail(OWNER)).singleElement()
                .satisfies(lot -> assertThat(lot.getId()).isEqualTo(source.getId()))
                .satisfies(lot -> assertThat(lot.getQuantity()).isEqualTo(10.0));
        assertThat(JSON.readTree(call(OWNER, HttpMethod.GET, ROUTE + "?includeVoided=true", null).getBody()).size()).isZero();
    }

    @Test
    void voidTransfer_whenAReasonIsGiven_keepsItAndRefusesASecondUndo() {
        // Given
        sourceLot(10.0);
        String id = JSON.readTree(call(OWNER, HttpMethod.POST, ROUTE, request(4.0)).getBody()).get("id").asString();

        // When
        JsonNode effect = JSON.readTree(call(OWNER, HttpMethod.POST, ROUTE + "/" + id + "/void/preview", null).getBody());
        ResponseEntity<String> undone = call(OWNER, HttpMethod.POST, ROUTE + "/" + id + "/void", Map.of("reason", "never moved"));

        // Then
        assertThat(effect.get("holdings").size()).isEqualTo(2);
        assertThat(undone.getStatusCode().value()).as(undone.getBody()).isEqualTo(200);
        JsonNode listed = JSON.readTree(call(OWNER, HttpMethod.GET, ROUTE + "?includeVoided=true", null).getBody()).get(0);
        assertThat(listed.get("voided").asBoolean()).isTrue();
        assertThat(listed.get("voidReason").asString()).isEqualTo("never moved");
        assertThat(listed.hasNonNull("voidedAt")).isTrue();
        assertRefused(call(OWNER, HttpMethod.POST, ROUTE + "/" + id + "/void", null), "ALREADY_VOIDED");
    }

    @Test
    void record_whenItCannotBeDone_givesTheReasonAsAFact() {
        // Given
        sourceLot(10.0);
        Map<String, Object> tomorrowsWorld = request(4.0);
        tomorrowsWorld.put("transferDate", "2999-01-01");

        // When / Then
        assertRefused(call(OWNER, HttpMethod.POST, ROUTE, tomorrowsWorld), "DATED_IN_THE_FUTURE");
        assertRefused(call(OWNER, HttpMethod.POST, ROUTE, request(11.0)), "NOT_ENOUGH_SHARES");
    }

    private static void assertRefused(ResponseEntity<String> answer, String reason) {
        assertThat(answer.getStatusCode().value()).isEqualTo(400);
        assertThat(JSON.readTree(answer.getBody()).get("refusal").get("reason").asString()).isEqualTo(reason);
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
