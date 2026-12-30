package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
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
        return post(ROUTE, body);
    }

    private ResponseEntity<String> post(String path, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(OWNER));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return exchange(URI.create(serverUrl + path), HttpMethod.POST,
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

    @BeforeEach
    void registerTheTradedIsin() {
        registerIsins("ACME");
    }

    private Map<String, Object> outsideGift(double quantity) {
        Map<String, Object> request = body(MovementDirection.CREDIT, "GIFT", quantity);
        request.put("movementDate", "2025-04-01");
        request.put("unitCost", 100.0);
        request.put("previousOwnerAcquisitionDate", "2020-01-15");
        return request;
    }

    @Test
    void record_whenAGiftFromOutsideCoversAWaitingSale_recordsTheSaleAndNamesIt() {
        // Given
        String holder = ownHolderId(OWNER);
        String sale = waitingSale(OWNER, holder, BrokerName.ZERODHA, isinFor("ACME"), 4);

        // When
        ResponseEntity<String> response = post(outsideGift(10));

        // Then
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(201);
        JsonNode released = JSON.readTree(response.getBody()).get("released");
        assertThat(released.size()).isEqualTo(1);
        assertThat(released.get(0).get("id").asString()).isEqualTo(sale);
        assertThat(released.get(0).get("status").asString()).isEqualTo("RECORDED");
        assertThat(pendingTradeRepository.findById(sale).orElseThrow().getStatus()).isEqualTo(PendingTradeStatus.RECORDED);
        assertThat(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(OWNER, BrokerName.ZERODHA, holder))
                .extracting(AssetEntity::getQuantity).containsExactly(6.0);
    }

    @Test
    void record_whenAGiftBetweenTwoPeopleCoversTheReceiversSale_leavesTheGiversSaleWaiting() {
        // Given
        String giver = ownHolderId(OWNER);
        String receiver = holderId(OWNER, "Receiver");
        trade("BUY", 10, 100, "2025-01-01");
        String giversSale = waitingSale(OWNER, giver, BrokerName.ZERODHA, isinFor("ACME"), 20);
        String receiversSale = waitingSale(OWNER, receiver, BrokerName.ZERODHA, isinFor("ACME"), 4);
        Map<String, Object> gift = body(MovementDirection.DEBIT, "GIFT", 5);
        gift.put("accountHolderId", giver);
        gift.put("counterpartyHolderId", receiver);

        // When
        ResponseEntity<String> response = post(gift);

        // Then
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(201);
        JsonNode released = JSON.readTree(response.getBody()).get("released");
        assertThat(released.size()).isEqualTo(1);
        assertThat(released.get(0).get("id").asString()).isEqualTo(receiversSale);
        assertThat(released.get(0).get("status").asString()).isEqualTo("RECORDED");
        assertThat(pendingTradeRepository.findById(receiversSale).orElseThrow().getStatus()).isEqualTo(PendingTradeStatus.RECORDED);
        assertThat(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(OWNER, BrokerName.ZERODHA, receiver))
                .extracting(AssetEntity::getQuantity).containsExactly(1.0);
        var waiting = pendingTradeRepository.findById(giversSale).orElseThrow();
        assertThat(waiting.getStatus()).isEqualTo(PendingTradeStatus.PENDING);
        assertThat(waiting.getHeldQuantity()).isNull();
        assertThat(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(OWNER, BrokerName.ZERODHA, giver))
                .extracting(AssetEntity::getQuantity).containsExactly(5.0);
    }

    @Test
    void record_whenTheSharesAreStillTooFew_answersNoReleasedSale() {
        // Given
        String sale = waitingSale(OWNER, ownHolderId(OWNER), BrokerName.ZERODHA, isinFor("ACME"), 4);

        // When
        ResponseEntity<String> response = post(outsideGift(3));

        // Then
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(201);
        JsonNode released = JSON.readTree(response.getBody()).get("released");
        assertThat(released.isArray()).isTrue();
        assertThat(released.size()).isZero();
        var waiting = pendingTradeRepository.findById(sale).orElseThrow();
        assertThat(waiting.getStatus()).isEqualTo(PendingTradeStatus.PENDING);
        assertThat(waiting.getHeldQuantity()).isEqualTo(3.0);
    }

    @Test
    void previewRecord_whenAGiftWouldCoverAWaitingSale_leavesItWaiting() {
        // Given
        String sale = waitingSale(OWNER, ownHolderId(OWNER), BrokerName.ZERODHA, isinFor("ACME"), 4);

        // When
        ResponseEntity<String> response = post(ROUTE + "/preview", outsideGift(10));

        // Then
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        assertThat(pendingTradeRepository.findById(sale).orElseThrow().getStatus()).isEqualTo(PendingTradeStatus.PENDING);
        assertThat(securityMovementRepository.findByEmail(OWNER)).isEmpty();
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
        trade("BUY", 10.0, 100.0, "2025-01-01");
        AssetEntity saved = portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(OWNER, BrokerName.ZERODHA,
                giverId).getFirst();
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
        assertThat(movement.get("accountHolderName").asString()).isEqualTo("Self");
        assertThat(movement.get("counterpartyHolderName").asString()).isEqualTo("Receiver");
        AssetEntity giverLot = portfolioRepository.findById(saved.getId()).orElseThrow();
        assertThat(giverLot.getQuantity()).isEqualTo(6.0);
        assertMoney(0.05, giverLot.getBrokerCharges());
        List<AssetEntity> receiverLots = portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(
                OWNER, BrokerName.ZERODHA, receiverId);
        assertThat(receiverLots).singleElement().satisfies(lot -> {
            assertThat(lot.getQuantity()).isEqualTo(4.0);
            assertThat(lot.getPrice()).isEqualTo(100.0);
            assertThat(lot.getTransactionDate()).isEqualTo(LocalDate.of(2025, 1, 1));
            assertMoney(0.04, lot.getBrokerCharges());
        });
        assertMoney(0.09, giverLot.getBrokerCharges() + receiverLots.getFirst().getBrokerCharges());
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
    void voidGift_whenBetweenTrackedHolders_voidsBothRowsAndRestoresTheGiverLot() {
        // Given — giver holds 10 ACME, gives 4 to the receiver
        String giverId = ownHolderId(OWNER);
        String receiverId = holderId(OWNER, "Receiver");
        trade("BUY", 10.0, 100.0, "2025-01-01");
        Map<String, Object> request = body(MovementDirection.DEBIT, "GIFT", 4.0);
        request.put("accountHolderId", giverId);
        request.put("counterpartyHolderId", receiverId);
        ResponseEntity<String> recorded = post(request);
        assertThat(recorded.getStatusCode().value()).as(recorded.getBody()).isEqualTo(201);
        String debitId = JSON.readTree(recorded.getBody()).get("id").asString();

        // When
        ResponseEntity<String> voided = post(ROUTE + "/" + debitId + "/void", null);

        // Then — both halves are voided and the giver has the whole lot back
        assertThat(voided.getStatusCode().value()).as(voided.getBody()).isEqualTo(200);
        assertThat(JSON.readTree(voided.getBody()).get("counterpartyHolderName").asString()).isEqualTo("Receiver");
        List<SecurityMovementEntity> rows = securityMovementRepository.findByEmail(OWNER);
        assertThat(rows).hasSize(2).allSatisfy(row -> assertThat(row.isVoided()).isTrue());
        List<AssetEntity> giverLots = portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(
                OWNER, BrokerName.ZERODHA, giverId);
        assertThat(giverLots).singleElement().satisfies(lot -> {
            assertThat(lot.getQuantity()).isEqualTo(10.0);
            assertMoney(0.09, lot.getBrokerCharges());
        });
        assertThat(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(OWNER, BrokerName.ZERODHA, receiverId))
                .isEmpty();
    }

    @Test
    void amend_whenTheBuyFallsBelowTheGiftedQuantity_refusesNamingTheGift() {
        // Given — giver bought 10 ACME and gave 4 to the receiver
        String giverId = ownHolderId(OWNER);
        String receiverId = holderId(OWNER, "Receiver");
        trade("BUY", 10.0, 100.0, "2025-01-01");
        String buyId = transactionRepository.findByEmail(OWNER).stream()
                .filter(row -> row.getTransactionType() == TransactionType.BUY).findFirst().orElseThrow().getId();
        Map<String, Object> request = body(MovementDirection.DEBIT, "GIFT", 4.0);
        request.put("accountHolderId", giverId);
        request.put("counterpartyHolderId", receiverId);
        ResponseEntity<String> recorded = post(request);
        assertThat(recorded.getStatusCode().value()).as(recorded.getBody()).isEqualTo(201);
        String debitId = JSON.readTree(recorded.getBody()).get("id").asString();

        // When — the buy is amended to 3, less than the 4 that left
        Map<String, Object> amendment = new HashMap<>();
        amendment.put("kind", "AMEND");
        amendment.put("reason", "W-576 test correction");
        amendment.put("quantity", 3.0);
        ResponseEntity<String> amended = post("/api/v1/me/portfolio/transactions/" + buyId + "/amendments", amendment);

        // Then — refused naming the gift; nothing changed
        assertThat(amended.getStatusCode().value()).isEqualTo(400);
        assertThat(amended.getBody()).contains(debitId);
        assertThat(JSON.readTree(amended.getBody()).get("refusal").get("reason").asString()).isEqualTo("SHARES_GIVEN_OR_MOVED");
        assertThat(transactionRepository.findById(buyId).orElseThrow().getQuantity()).isEqualTo(10.0);
        assertThat(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(OWNER, BrokerName.ZERODHA, giverId))
                .singleElement().satisfies(lot -> assertThat(lot.getQuantity()).isEqualTo(6.0));
        assertThat(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(OWNER, BrokerName.ZERODHA, receiverId))
                .singleElement().satisfies(lot -> assertThat(lot.getQuantity()).isEqualTo(4.0));
    }

    private void trade(String side, double quantity, double price, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", "ACME");
        body.put("stockName", "Acme Ltd");
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("accountHolderId", ownHolderId(OWNER));
        body.put("transactionType", side);
        body.put("price", price);
        body.put("quantity", quantity);
        body.put("transactionDate", date);
        body.put("brokerCharges", side.equals("BUY") ? 0.09 : 0.0);
        ResponseEntity<String> response = post("/api/v1/me/portfolio/transaction/v2", body);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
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
