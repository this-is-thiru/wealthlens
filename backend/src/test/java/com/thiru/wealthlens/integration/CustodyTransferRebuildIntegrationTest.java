package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.corporate.repository.CorporateActionLegRepository;
import com.thiru.wealthlens.corporate.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import io.restassured.RestAssured;
import java.math.BigDecimal;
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

/**
 * Custody transfers survive every rebuild and corporate action through the real routes (W-575): the differences listing is
 * empty after each step, and a transfer that would misstate units or a late trade is refused naming what blocked it.
 */
class CustodyTransferRebuildIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "custody-rebuild@example.com";
    private static final String TRANSFERS = "/api/v1/me/portfolio/custody-transfers";
    private static final String DIFFERENCES = "/api/v1/admin/portfolio/users/" + OWNER + "/holding-rebuild/differences";
    private static final String REBUILD = "/api/v1/admin/portfolio/users/" + OWNER + "/holding-rebuild";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private CorporateActionService corporateActionService;

    @Autowired
    private CorporateActionLegRepository corporateActionLegRepository;

    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("ACME", "NEWCO", "ESOPCO");
    }

    @Test
    void routes_whenBuyTransferSplitSellLateTradeRebuildAndUndoRun_leaveNoDifferences() {
        trade("ZERODHA", "BUY", 10, 100, "2025-01-01");
        assertNoDifferences();
        recordTransfer("ZERODHA", "UPSTOX", 4, "2025-02-01");
        assertNoDifferences();
        performSplit("2:1", LocalDate.of(2025, 3, 1), BrokerName.ZERODHA, BrokerName.UPSTOX);
        assertMoney(12.0, held("ZERODHA"));
        assertMoney(8.0, held("UPSTOX"));
        assertNoDifferences();
        trade("UPSTOX", "SELL", 4, 150, "2025-03-10");
        trade("ZERODHA", "SELL", 6, 150, "2025-03-10");
        assertNoDifferences();
        trade("UPSTOX", "BUY", 2, 120, "2025-02-20");
        assertNoDifferences();
        assertThat(rebuild("ZERODHA").get("status").asString()).isIn("UNCHANGED", "REBUILT");
        assertNoDifferences();
        JsonNode second = recordTransfer("ZERODHA", "UPSTOX", 2, "2025-04-01");
        assertNoDifferences();
        ResponseEntity<String> undone = call(HttpMethod.DELETE, TRANSFERS + "/" + second.get("id").asString(), "USER", null);
        assertThat(undone.getStatusCode().value()).as(undone.getBody()).isEqualTo(200);
        assertNoDifferences();
    }

    @Test
    void transfer_whenDatedBeforeAPerformedSplit_answers400NamingTheSplit() {
        trade("ZERODHA", "BUY", 10, 100, "2025-01-01");
        performSplit("2:1", LocalDate.of(2025, 3, 1), BrokerName.ZERODHA);

        ResponseEntity<String> refused = transferResponse("ZERODHA", "UPSTOX", 4, "2025-02-01");

        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains("STOCK_SPLIT");
        assertNoDifferences();
    }

    @Test
    void undo_whenASplitWasPerformedAtTheSender_answers400NamingTheSplit() {
        trade("ZERODHA", "BUY", 10, 100, "2025-01-01");
        JsonNode transfer = recordTransfer("ZERODHA", "UPSTOX", 4, "2025-02-01");
        performSplit("2:1", LocalDate.of(2025, 3, 1), BrokerName.ZERODHA);

        ResponseEntity<String> refused = call(HttpMethod.DELETE, TRANSFERS + "/" + transfer.get("id").asString(), "USER", null);

        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains("STOCK_SPLIT").contains("cannot be undone");
    }

    @Test
    void amendOrVoid_whenItWouldLeaveLessThanTheMovedQuantity_answers400NamingTheTransferAndChangesNothing() {
        trade("ZERODHA", "BUY", 10, 100, "2025-01-01");
        JsonNode transfer = recordTransfer("ZERODHA", "UPSTOX", 6, "2025-02-01");
        String transferId = transfer.get("id").asString();
        String buyId = buyId();

        ResponseEntity<String> amended = amend(buyId, "AMEND", 5.0);
        ResponseEntity<String> voided = amend(buyId, "VOID", null);

        assertThat(amended.getStatusCode().value()).isEqualTo(400);
        assertThat(amended.getBody()).contains(transferId);
        assertThat(voided.getStatusCode().value()).isEqualTo(400);
        assertThat(voided.getBody()).contains(transferId);
        assertThat(transactionRepository.findById(buyId).orElseThrow().getQuantity()).isEqualTo(10.0);
        assertThat(transactionRepository.findById(buyId).orElseThrow().getVoidedAt()).isNull();
        assertMoney(4.0, held("ZERODHA"));
        assertMoney(6.0, held("UPSTOX"));
        assertNoDifferences();
    }

    @Test
    void transfer_whenWholeEsopLotMovedAndUndone_restoresItsCreditDateAndRefusesSaleBeforeIt() {
        Map<String, Object> esop = new HashMap<>();
        esop.put("brokerName", "ZERODHA");
        esop.put("assetType", "EQUITY");
        esop.put("stockCode", "ESOPCO");
        esop.put("stockName", "Esop Co");
        esop.put("isin", isinFor("ESOPCO"));
        esop.put("direction", "CREDIT");
        esop.put("reasonCode", "ESOP_CREDIT");
        esop.put("quantity", 10.0);
        esop.put("movementDate", "2025-02-02");
        esop.put("allotmentOrTransferDate", "2025-01-01");
        esop.put("unitCost", 100.0);
        ResponseEntity<String> credited = call(HttpMethod.POST, "/api/v1/me/portfolio/movements", "USER", esop);
        assertThat(credited.getStatusCode().value()).as(credited.getBody()).isEqualTo(201);
        JsonNode transfer = recordTransfer("ZERODHA", "UPSTOX", "ESOPCO", 10.0, "2025-03-01");
        ResponseEntity<String> undone = call(HttpMethod.DELETE, TRANSFERS + "/" + transfer.get("id").asString(), "USER", null);
        assertThat(undone.getStatusCode().value()).as(undone.getBody()).isEqualTo(200);

        assertNoDifferences();
        AssetEntity restored = openLots("ZERODHA").stream()
                .filter(lot -> "ESOPCO".equals(lot.getStockCode())).findFirst().orElseThrow();
        assertThat(restored.getAvailableFrom()).isEqualTo(LocalDate.of(2025, 2, 2));
        ResponseEntity<String> refused = tradeResponse("ZERODHA", "SELL", 10, 100, "2025-01-15", "ESOPCO");
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void transfer_whenPartSoldThenPartMoved_keepsTheSaleChargeAndNoDifferences() {
        trade("ZERODHA", "BUY", 10, 100, "2025-01-01");
        trade("ZERODHA", "SELL", 4, 100, "2025-01-15");
        recordTransfer("ZERODHA", "UPSTOX", 3, "2025-02-01");

        assertNoDifferences();
        var sale = tradeOutcomeRepository.findByEmail(OWNER).stream()
                .filter(row -> LocalDate.of(2025, 1, 15).equals(row.getSellDate())).findFirst().orElseThrow();
        assertMoney(0.04, sale.getBuyBrokerCharges());
        AssetEntity source = openLots("ZERODHA").getFirst();
        AssetEntity moved = openLots("UPSTOX").getFirst();
        double remainingOnSource = source.getBrokerCharges() - source.getAllocatedBuyCharges();
        assertMoney(0.09, sale.getBuyBrokerCharges() + remainingOnSource + moved.getBrokerCharges());
        assertMoney(0.03, moved.getBrokerCharges());
    }

    @Test
    void transfer_whenPartSoldThenAllRestMovedAndUndone_restoresTheLotWithAllItsChargesAndNoDifferences() {
        trade("ZERODHA", "BUY", 10, 100, "2025-01-01");
        trade("ZERODHA", "SELL", 4, 100, "2025-01-15");
        JsonNode transfer = recordTransfer("ZERODHA", "UPSTOX", 6, "2025-02-01");
        assertNoDifferences();
        assertThat(openLots("ZERODHA")).isEmpty();
        assertMoney(0.05, openLots("UPSTOX").getFirst().getBrokerCharges());

        ResponseEntity<String> undone = call(HttpMethod.DELETE, TRANSFERS + "/" + transfer.get("id").asString(), "USER", null);
        assertThat(undone.getStatusCode().value()).as(undone.getBody()).isEqualTo(200);

        assertNoDifferences();
        AssetEntity restored = openLots("ZERODHA").getFirst();
        assertMoney(6.0, restored.getQuantity());
        assertMoney(0.09, restored.getBrokerCharges());
        assertMoney(0.04, restored.getAllocatedBuyCharges());
        assertThat(openLots("UPSTOX")).isEmpty();
    }

    @Test
    void sell_whenBeforeASplitAndTransferAfterIt_acceptsBothAndLeavesTwoAtTheSender() {
        trade("ZERODHA", "BUY", 10, 100, "2025-01-01");
        trade("ZERODHA", "SELL", 5, 150, "2025-01-15");
        performSplit("2:1", LocalDate.of(2025, 2, 1), BrokerName.ZERODHA, BrokerName.UPSTOX);
        recordTransfer("ZERODHA", "UPSTOX", 8, "2025-02-10");

        assertMoney(2.0, held("ZERODHA"));
        assertMoney(8.0, held("UPSTOX"));
        assertNoDifferences();
    }

    @Test
    void trade_whenTransferAndSaleFallOnTheSameDay_sellsTheOtherLotAndMatchesTheReplay() {
        trade("ZERODHA", "BUY", 10, 100, "2025-01-01");
        trade("ZERODHA", "BUY", 10, 300, "2025-01-02");
        recordTransfer("ZERODHA", "UPSTOX", 10, "2025-02-01");
        trade("ZERODHA", "SELL", 10, 150, "2025-02-01");

        List<TransactionEntity> sales = transactionRepository.findByEmail(OWNER).stream()
                .filter(row -> row.getTransactionType() == TransactionType.SELL).toList();
        assertThat(sales).hasSize(1);
        assertThat(tradeOutcomeRepository.findByEmail(OWNER)).anySatisfy(row -> {
            assertThat(row.getSourceSellTransactionId()).isEqualTo(sales.getFirst().getId());
            assertMoney(300.0, row.getOriginalBuyPrice());
        });
        assertNoDifferences();
    }

    @Test
    void transfer_whenReceivedFourBesideOwnFiveWithSplitAndLaterTrade_holdsEighteenBeforeTheTradeAndNothingIsLost() {
        trade("ZERODHA", "BUY", 4, 100, "2025-01-01");
        trade("UPSTOX", "BUY", 5, 100, "2025-01-01");
        recordTransfer("ZERODHA", "UPSTOX", 4, "2025-02-01");
        assertMoney(9.0, held("UPSTOX"));

        performSplit("2:1", LocalDate.of(2025, 3, 1), BrokerName.UPSTOX);
        assertMoney(18.0, held("UPSTOX"));
        assertNoDifferences();
        trade("UPSTOX", "SELL", 1, 150, "2025-03-10");
        assertMoney(17.0, held("UPSTOX"));
        assertNoDifferences();
    }

    @Test
    void sell_whenMergedStockIsDatedBeforeTheMerger_refusesLiveAndTheRebuildStillAgrees() {
        trade("ZERODHA", "BUY", 100, 100, "2020-01-01");
        performMerger(LocalDate.of(2025, 3, 1));
        AssetEntity converted = openLots("ZERODHA").getFirst();
        assertThat(converted.getStockCode()).isEqualTo("NEWCO");
        assertThat(converted.getAvailableFrom()).isEqualTo(LocalDate.of(2025, 3, 1));
        assertNoDifferences();

        ResponseEntity<String> refused = tradeResponse("ZERODHA", "SELL", 10, 150, "2025-02-01");

        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertNoDifferences();
    }

    /** W-625c: by date the sale takes the units bought at 100, not the receiver's own at 300. */
    @Test
    void transfer_whenRecordedAfterALaterSaleAtTheReceiver_givesTheSaleTheOlderUnitsAndUndoTakesThemBack() {
        trade("ZERODHA", "BUY", 10, 100, "2025-01-01");
        trade("UPSTOX", "BUY", 10, 300, "2025-01-15");
        trade("UPSTOX", "SELL", 10, 400, "2025-03-10");
        assertSoldUnitsBoughtAt(300);

        JsonNode transfer = recordTransfer("ZERODHA", "UPSTOX", 10, "2025-02-01");
        assertSoldUnitsBoughtAt(100);
        assertMoney(0.0, held("ZERODHA"));
        assertThat(openLots("UPSTOX")).singleElement().satisfies(lot -> assertMoney(300.0, lot.getPrice()));
        assertNoDifferences();

        ResponseEntity<String> undone = undo(transfer);
        assertThat(undone.getStatusCode().value()).as(undone.getBody()).isEqualTo(200);
        assertSoldUnitsBoughtAt(300);
        assertMoney(10.0, held("ZERODHA"));
        assertMoney(0.0, held("UPSTOX"));
        assertNoDifferences();
    }

    @Test
    void transfer_whenTheReceiverSoldOnTheSameDay_matchesTheReplay() {
        trade("ZERODHA", "BUY", 10, 100, "2025-01-01");
        trade("UPSTOX", "BUY", 10, 300, "2025-01-15");
        trade("UPSTOX", "SELL", 10, 400, "2025-02-01");

        recordTransfer("ZERODHA", "UPSTOX", 10, "2025-02-01");

        assertNoDifferences();
    }

    @Test
    void undo_whenTheSenderSoldOtherUnitsSince_givesThatSaleTheReturnedUnits() {
        trade("ZERODHA", "BUY", 10, 100, "2025-01-01");
        trade("ZERODHA", "BUY", 10, 300, "2025-01-02");
        JsonNode transfer = recordTransfer("ZERODHA", "UPSTOX", 10, "2025-02-01");
        trade("ZERODHA", "SELL", 10, 400, "2025-03-10");
        assertSoldUnitsBoughtAt(300);

        ResponseEntity<String> undone = undo(transfer);

        assertThat(undone.getStatusCode().value()).as(undone.getBody()).isEqualTo(200);
        assertSoldUnitsBoughtAt(100);
        assertNoDifferences();
    }

    @Test
    void undo_whenItWouldLeaveASaleShort_answers400AndChangesNothing() {
        trade("ZERODHA", "BUY", 10, 100, "2025-01-01");
        JsonNode transfer = recordTransfer("ZERODHA", "UPSTOX", 10, "2025-02-01");
        trade("UPSTOX", "SELL", 10, 400, "2025-03-10");

        ResponseEntity<String> refused = undo(transfer);

        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains("not undone");
        assertSoldUnitsBoughtAt(100);
        assertMoney(0.0, held("ZERODHA"));
        assertNoDifferences();
    }

    @Test
    void transfer_whenTheReceiversHistoryCannotBeRebuilt_answers400AndMovesNothing() {
        trade("ZERODHA", "BUY", 10, 100, "2025-01-01");
        trade("UPSTOX", "BUY", 10, 300, "2025-01-15");
        trade("UPSTOX", "SELL", 10, 400, "2025-03-10");
        List<TransactionEntity> flowless = transactionRepository.findByEmail(OWNER);
        flowless.forEach(row -> row.setTradeFlow(null));
        transactionRepository.saveAll(flowless);

        ResponseEntity<String> refused = transferResponse("ZERODHA", "UPSTOX", 10, "2025-02-01");

        assertThat(refused.getStatusCode().value()).as(refused.getBody()).isEqualTo(400);
        assertThat(refused.getBody()).contains("not recorded").contains("UPSTOX");
        assertMoney(10.0, held("ZERODHA"));
        assertMoney(0.0, held("UPSTOX"));
        assertSoldUnitsBoughtAt(300);
    }

    private ResponseEntity<String> undo(JsonNode transfer) {
        return call(HttpMethod.DELETE, TRANSFERS + "/" + transfer.get("id").asString(), "USER", null);
    }

    private void assertSoldUnitsBoughtAt(double price) {
        assertThat(tradeOutcomeRepository.findByEmail(OWNER)).singleElement()
                .satisfies(row -> assertMoney(price, row.getOriginalBuyPrice()));
    }

    private void trade(String broker, String side, double quantity, double price, String date) {
        ResponseEntity<String> response = tradeResponse(broker, side, quantity, price, date, "ACME");
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
    }

    private ResponseEntity<String> tradeResponse(String broker, String side, double quantity, double price, String date) {
        return tradeResponse(broker, side, quantity, price, date, "ACME");
    }

    private ResponseEntity<String> tradeResponse(String broker, String side, double quantity, double price, String date,
                                                 String stockCode) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", stockCode);
        body.put("stockName", stockCode.equals("ACME") ? "Acme Ltd" : stockCode);
        body.put("exchangeName", "NSE");
        body.put("brokerName", broker);
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("accountHolderId", ownHolderId(OWNER));
        body.put("transactionType", side);
        body.put("price", price);
        body.put("quantity", quantity);
        body.put("transactionDate", date);
        body.put("brokerCharges", side.equals("BUY") ? 0.09 : 0.0);
        return call(HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", "USER", body);
    }

    private ResponseEntity<String> transferResponse(String from, String to, double quantity, String date) {
        return transferResponse(from, to, "ACME", quantity, date);
    }

    private ResponseEntity<String> transferResponse(String from, String to, String stockCode, double quantity,
                                                    String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("fromBroker", from);
        body.put("toBroker", to);
        body.put("assetType", "EQUITY");
        body.put("stockCode", stockCode);
        body.put("stockName", stockCode.equals("ACME") ? "Acme Ltd" : stockCode);
        body.put("isin", isinFor(stockCode));
        body.put("quantity", quantity);
        body.put("transferDate", date);
        body.put("dpCharge", 0.0);
        return call(HttpMethod.POST, TRANSFERS, "USER", body);
    }

    private JsonNode recordTransfer(String from, String to, double quantity, String date) {
        return recordTransfer(from, to, "ACME", quantity, date);
    }

    private JsonNode recordTransfer(String from, String to, String stockCode, double quantity, String date) {
        ResponseEntity<String> response = transferResponse(from, to, stockCode, quantity, date);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(201);
        return JSON.readTree(response.getBody());
    }

    private void performSplit(String ratio, LocalDate date, BrokerName... brokers) {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setStockCode("ACME");
        action.setStockName("Acme Ltd");
        action.setType(CorporateActionType.STOCK_SPLIT);
        action.setAssetType(AssetType.EQUITY);
        action.setRecordDate(date);
        action.setExDate(date);
        action.setRatio(ratio);
        action.setPriority(1);
        CorporateActionEntity saved = corporateActionRepository.save(action);
        for (BrokerName broker : brokers) {
            corporateActionService.performPendingCorporateAction(OWNER, saved, broker);
        }
    }

    private void performMerger(LocalDate date) {
        CorporateActionEntity merger = new CorporateActionEntity();
        merger.setStockCode("ACME");
        merger.setStockName("Acme Ltd");
        merger.setType(CorporateActionType.MERGER);
        merger.setAssetType(AssetType.EQUITY);
        merger.setRecordDate(date);
        merger.setExDate(date);
        merger.setPriority(1);
        CorporateActionEntity saved = corporateActionRepository.save(merger);
        CorporateActionLegEntity leg = new CorporateActionLegEntity();
        leg.setCorporateActionId(saved.getId());
        leg.setLegIndex(0);
        leg.setKind(CorporateActionLegKind.TO_INSTRUMENT);
        leg.setTargetStockCode("NEWCO");
        leg.setTargetStockName("New Co");
        leg.setRatio("1:1");
        leg.setCostSharePercent(BigDecimal.valueOf(100));
        corporateActionLegRepository.save(leg);
        corporateActionService.performPendingCorporateAction(OWNER, saved, BrokerName.ZERODHA);
    }

    private ResponseEntity<String> amend(String transactionId, String kind, Double quantity) {
        Map<String, Object> body = new HashMap<>();
        body.put("kind", kind);
        body.put("reason", "W-575 test correction");
        if (quantity != null) {
            body.put("quantity", quantity);
        }
        return call(HttpMethod.POST, "/api/v1/me/portfolio/transactions/" + transactionId + "/amendments", "USER", body);
    }

    private JsonNode rebuild(String broker) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", broker.equals("ZERODHA") ? "ACME" : "NEWCO");
        body.put("brokerName", broker);
        body.put("accountHolderId", ownHolderId(OWNER));
        ResponseEntity<String> response = call(HttpMethod.POST, REBUILD, "SUPER_USER", body);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        return JSON.readTree(response.getBody());
    }

    private String buyId() {
        return transactionRepository.findByEmail(OWNER).stream()
                .filter(row -> row.getTransactionType() == TransactionType.BUY).findFirst().orElseThrow().getId();
    }

    private double held(String broker) {
        return openLots(broker).stream().mapToDouble(AssetEntity::getQuantity).sum();
    }

    private List<AssetEntity> openLots(String broker) {
        return portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(OWNER, BrokerName.valueOf(broker),
                        ownHolderId(OWNER)).stream()
                .filter(lot -> lot.getQuantity() != null && lot.getQuantity() != 0).toList();
    }

    private void assertNoDifferences() {
        ResponseEntity<String> response = call(HttpMethod.GET, DIFFERENCES, "SUPER_USER", null);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        JsonNode content = JSON.readTree(response.getBody()).get("content");
        assertThat(content.size()).as(content::toString).isZero();
    }

    private ResponseEntity<String> call(HttpMethod method, String path, String role, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(generateToken(OWNER, role));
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
