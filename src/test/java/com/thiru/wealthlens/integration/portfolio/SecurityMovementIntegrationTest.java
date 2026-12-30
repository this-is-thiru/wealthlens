package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.user.UserMail;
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

/** The security movement routes: a credit stored and its lot rebuilt into the holding (W-540h1). */
class SecurityMovementIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "movements@example.com";
    private static final String ROUTE = "/api/v1/me/portfolio/movements";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private SecurityMovementRepository securityMovementRepository;

    @Autowired
    private HoldingRebuild holdingRebuild;

    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("MEESHO", "INFY", "ESOPCO");
    }

    private ResponseEntity<String> call(String email, HttpMethod method, String path, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(email));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return exchange(URI.create(serverUrl + path), method, new HttpEntity<>(body, headers),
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

    private Map<String, Object> opening(String movementDate) {
        Map<String, Object> body = ipoCredit();
        body.put("reasonCode", "OPENING_POSITION");
        body.put("quantity", 10.0);
        body.put("movementDate", movementDate);
        body.remove("unitCost");
        body.put("totalCost", 1000.0);
        body.put("acquisitionDate", "2025-01-01");
        body.put("acquisitionDateBound", "ON_OR_BEFORE");
        body.put("acquisitionMode", "GIFT");
        body.put("openingSource", "HAND");
        return body;
    }

    @Test
    void addTransaction_whenBuyPredatesOpening_refusesDoubleCount() {
        json(call(OWNER, HttpMethod.POST, ROUTE, opening("2025-12-10")));

        ResponseEntity<String> response = trade(OWNER, "MEESHO", "BUY", 10, 300, "2025-12-09");

        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(400);
        assertThat(response.getBody()).contains("2025-12-10", "void it, or upload the broker file");
        JsonNode refusal = JSON.readTree(response.getBody()).get("refusal");
        assertThat(refusal.get("reason").asString()).isEqualTo("COUNTED_IN_OPENING");
        assertThat(refusal.get("field").asString()).isEqualTo("transactionDate");
        assertThat(refusal.get("openingDate").asString()).isEqualTo("2025-12-10");
        assertThat(portfolioRepository.findByEmailAndStockCodeOrderByTransactionDate(OWNER, "MEESHO"))
                .extracting(AssetEntity::getQuantity).containsExactly(10.0);
    }

    @Test
    void record_whenAnOpeningPrecedesALaterBuyAndSale_keepsItsFactsAndSuppliesTheSale() {
        // Given — 10 shares at a stated total of ₹1,000 and no performed action
        JsonNode posted = json(call(OWNER, HttpMethod.POST, ROUTE, opening("2025-12-10")));
        String id = posted.get("id").asString();
        assertThat(posted.get("warnings").size()).isZero();
        assertThat(posted.path("depositoryCode").isNull() || posted.path("depositoryCode").isMissingNode()).isTrue();
        assertThat(trade(OWNER, "MEESHO", "BUY", 10, 300, "2025-12-11").getStatusCode().value()).isEqualTo(200);

        // When
        ResponseEntity<String> sold = trade(OWNER, "MEESHO", "SELL", 4, 150, "2025-12-12");
        JsonNode listed = json(call(OWNER, HttpMethod.GET, ROUTE + "?reasonCode=OPENING_POSITION", null));

        // Then — FIFO takes 4 from the ₹1,000 / 10 = ₹100 lot, leaving 6 available from 10 Dec
        assertThat(sold.getStatusCode().value()).as(sold.getBody()).isEqualTo(200);
        assertThat(listed.size()).isEqualTo(1);
        assertThat(listed.get(0).get("acquisitionDate").asString()).isEqualTo("2025-01-01");
        assertThat(listed.get(0).get("acquisitionDateBound").asString()).isEqualTo("ON_OR_BEFORE");
        assertThat(listed.get(0).get("acquisitionMode").asString()).isEqualTo("GIFT");
        assertThat(listed.get(0).get("openingSource").asString()).isEqualTo("HAND");
        assertThat(tradeOutcomeRepository.findByEmail(OWNER)).singleElement().satisfies(row -> {
            assertThat(row.getSourceBuyLotId()).isEqualTo(id);
            assertThat(row.getBuyDate()).isEqualTo(LocalDate.of(2025, 1, 1));
            assertThat(row.getAcquisitionMode()).isEqualTo(AcquisitionMode.GIFT);
        });
        AssetEntity remaining = portfolioRepository.findById(id).orElseThrow();
        assertMoney(100, remaining.getPrice());
        assertThat(remaining.getQuantity()).isEqualTo(6.0);
        assertThat(remaining.getAvailableFrom()).isEqualTo(LocalDate.of(2025, 12, 10));
    }

    @Test
    void record_whenAnOpeningPredatesARecordedSale_rebuildsTheSaleFromTheOpening() {
        // Given — a buy of 10 at ₹300 and a sale of 4, originally matched to the buy
        assertThat(trade(OWNER, "MEESHO", "BUY", 10, 300, "2025-12-11").getStatusCode().value()).isEqualTo(200);
        assertThat(trade(OWNER, "MEESHO", "SELL", 4, 150, "2025-12-12").getStatusCode().value()).isEqualTo(200);
        assertThat(tradeOutcomeRepository.findByEmail(OWNER)).singleElement()
                .satisfies(row -> assertThat(row.getBuyDate()).isEqualTo(LocalDate.of(2025, 12, 11)));

        // When — an opening of 10 at ₹100 becomes available before either trade
        String openingId = json(call(OWNER, HttpMethod.POST, ROUTE, opening("2025-12-10"))).get("id").asString();

        // Then — the sale uses 4 opening shares, so 6 opening shares and 10 later shares remain
        assertThat(tradeOutcomeRepository.findByEmail(OWNER)).singleElement().satisfies(row -> {
            assertThat(row.getSourceBuyLotId()).isEqualTo(openingId);
            assertThat(row.getBuyDate()).isEqualTo(LocalDate.of(2025, 1, 1));
            assertMoney(400.0, row.getTotalBuyValue());
        });
        assertThat(portfolioRepository.findByEmailAndStockCodeOrderByTransactionDate(OWNER, "MEESHO"))
                .extracting(AssetEntity::getQuantity).containsExactly(6.0, 10.0);
    }

    @Test
    void addTransactionV2_whenAHandSaleHasNoAvailableLots_refusesIt() {
        // Given — the holding is empty.
        // When
        ResponseEntity<String> response = trade(OWNER, "MEESHO", "SELL", 4, 150, "2025-12-12");

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).contains("Not enough DELIVERY holdings of MEESHO to sell: 0 held, 4 sold");
        assertThat(pendingTradeRepository.findAll()).isEmpty();
        assertThat(transactionRepository.findByEmail(OWNER)).isEmpty();
    }

    @Test
    void record_whenTwoOpeningLotsShareTheMovementDate_sellsByAcquisitionDate() {
        // Given — 10 newer shares entered first, then 10 older shares on the same movement date
        Map<String, Object> newer = opening("2025-12-10");
        newer.put("acquisitionDate", "2025-07-01");
        String newerId = json(call(OWNER, HttpMethod.POST, ROUTE, newer)).get("id").asString();
        String olderId = json(call(OWNER, HttpMethod.POST, ROUTE, opening("2025-12-10"))).get("id").asString();
        assertThat(securityMovementRepository.findByEmail(OWNER)).hasSize(2);

        // When
        ResponseEntity<String> sold = trade(OWNER, "MEESHO", "SELL", 14, 150, "2025-12-12");

        // Then — 10 older shares and 4 newer shares sold, leaving 6 newer shares
        assertThat(sold.getStatusCode().value()).as(sold.getBody()).isEqualTo(200);
        assertThat(tradeOutcomeRepository.findByEmail(OWNER)).satisfiesExactlyInAnyOrder(
                row -> {
                    assertThat(row.getSourceBuyLotId()).isEqualTo(olderId);
                    assertThat(row.getBuyDate()).isEqualTo(LocalDate.of(2025, 1, 1));
                    assertThat(row.getSellQuantity()).isEqualTo(10.0);
                },
                row -> {
                    assertThat(row.getSourceBuyLotId()).isEqualTo(newerId);
                    assertThat(row.getBuyDate()).isEqualTo(LocalDate.of(2025, 7, 1));
                    assertThat(row.getSellQuantity()).isEqualTo(4.0);
                });
        assertThat(portfolioRepository.findById(newerId).orElseThrow().getQuantity()).isEqualTo(6.0);
    }

    @Test
    void record_whenAnEarlierMovementAndATradeOnTheOpeningDateExist_refusesNamingTheMovement() {
        // Given — 10 Dec movement precedes the 11 Dec trade
        String first = json(call(OWNER, HttpMethod.POST, ROUTE, ipoCredit())).get("id").asString();
        assertThat(trade(OWNER, "MEESHO", "BUY", 10, 300, "2025-12-11").getStatusCode().value()).isEqualTo(200);

        // When
        ResponseEntity<String> refused = call(OWNER, HttpMethod.POST, ROUTE, opening("2025-12-11"));

        // Then
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains("movement " + first, "2025-12-10");
        assertThat(securityMovementRepository.findByEmail(OWNER)).hasSize(1);
    }

    @Test
    void record_whenATradeIsOnTheOpeningDate_refusesNamingTheTrade() {
        // Given
        assertThat(trade(OWNER, "MEESHO", "BUY", 10, 300, "2025-12-10").getStatusCode().value()).isEqualTo(200);
        String id = transactionRepository.findByEmail(OWNER).getFirst().getId();

        // When
        ResponseEntity<String> refused = call(OWNER, HttpMethod.POST, ROUTE, opening("2025-12-10"));

        // Then
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains("trade " + id, "2025-12-10");
        assertThat(securityMovementRepository.findByEmail(OWNER)).isEmpty();
    }

    @Test
    void record_whenEarlierEntriesWereVoided_acceptsTheOpening() {
        // Given — an earlier credit and buy, both voided
        JsonNode credit = json(call(OWNER, HttpMethod.POST, ROUTE, ipoCredit()));
        String movementId = credit.get("id").asString();
        assertThat(call(OWNER, HttpMethod.POST, ROUTE + "/" + movementId + "/void", null)
                .getStatusCode().value()).isEqualTo(200);
        assertThat(trade(OWNER, "MEESHO", "BUY", 10, 300, "2025-12-11").getStatusCode().value()).isEqualTo(200);
        String buyId = transactionRepository.findByEmail(OWNER).getFirst().getId();
        assertThat(call(OWNER, HttpMethod.POST, "/api/v1/me/portfolio/transactions/" + buyId + "/amendments",
                Map.of("kind", "VOID", "reason", "Incorrect buy entry")).getStatusCode().value()).isEqualTo(200);

        // When
        ResponseEntity<String> response = call(OWNER, HttpMethod.POST, ROUTE, opening("2025-12-12"));

        // Then — only the opening remains, with its stated 10 shares
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(201);
        assertThat(portfolioRepository.findByEmailAndStockCodeOrderByTransactionDate(OWNER, "MEESHO"))
                .singleElement().satisfies(lot -> assertThat(lot.getQuantity()).isEqualTo(10.0));
    }

    @Test
    void record_whenAnAppliedSplitFallsOnTheOpeningDate_warnsAndKeepsTheStatedQuantity() {
        // Given — the 2:1 split on 10 Dec is already reflected in the stated 10 shares
        LocalDate date = LocalDate.of(2025, 12, 10);
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode("MEESHO");
        split.setStockName("Meesho");
        split.setAssetType(AssetType.EQUITY);
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setRatio("2:1");
        split.setRecordDate(date);
        split.setExDate(date);
        saveAppliedAction(OWNER, corporateActionRepository.save(split), BrokerName.ZERODHA);

        // When
        JsonNode posted = json(call(OWNER, HttpMethod.POST, ROUTE, opening(date.toString())));

        // Then
        assertThat(posted.get("warnings").size()).isEqualTo(1);
        assertThat(posted.get("warnings").get(0).asString()).isEqualTo("Is 10 the holding after the stock split of 2025-12-10?");
        assertThat(posted.get("quantity").asDouble()).isEqualTo(10.0);
        assertThat(portfolioRepository.findById(posted.get("id").asString()).orElseThrow().getQuantity()).isEqualTo(10.0);
    }

    @Test
    void rebuild_whenAnOpeningWasVoided_leavesTheOpeningLotGone() {
        // Given
        JsonNode posted = json(call(OWNER, HttpMethod.POST, ROUTE, opening("2025-12-10")));
        String id = posted.get("id").asString();
        assertThat(portfolioRepository.findById(id)).isPresent();
        JsonNode voided = json(call(OWNER, HttpMethod.POST, ROUTE + "/" + id + "/void", null));

        // When
        HoldingKey key = new HoldingKey(OWNER, "MEESHO", BrokerName.ZERODHA, posted.get("accountHolderId").asString());
        var rebuilt = holdingRebuild.rebuild(UserMail.from(OWNER), key);

        // Then
        assertThat(voided.get("voided").asBoolean()).isTrue();
        assertThat(rebuilt.status()).isEqualTo(HoldingRebuildStatus.UNCHANGED);
        assertThat(portfolioRepository.findById(id)).isEmpty();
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
        assertThat(portfolioRepository.findByEmailAndStockCodeOrderByTransactionDate(OWNER, "MEESHO")).isEmpty();
        ResponseEntity<String> again = call(OWNER, HttpMethod.POST, ROUTE + "/" + id + "/void", null);
        assertThat(again.getStatusCode().value()).as(again.getBody()).isEqualTo(200);
        assertThat(JSON.readTree(again.getBody()).get("voided").asBoolean()).isTrue();
        assertThat(portfolioRepository.findByEmailAndStockCodeOrderByTransactionDate(OWNER, "MEESHO")).isEmpty();
        assertThat(securityMovementRepository.findByEmail(OWNER)).singleElement()
                .satisfies(movement -> assertThat(movement.isVoided()).isTrue());
    }

    @Test
    void voidMovement_whenAReasonIsGiven_keepsItAndTheDayOfTheFirstVoid() {
        // Given
        String id = json(call(OWNER, HttpMethod.POST, ROUTE, ipoCredit())).get("id").asString();

        // When
        JsonNode voided = json(call(OWNER, HttpMethod.POST, ROUTE + "/" + id + "/void", Map.of("reason", " entered twice ")));
        call(OWNER, HttpMethod.POST, ROUTE + "/" + id + "/void", Map.of("reason", "another"));

        // Then — the list still shows it, with the first reason and day
        assertThat(voided.get("voidReason").asString()).isEqualTo("entered twice");
        assertThat(voided.get("voidedAt").asString()).endsWith("Z");
        JsonNode listed = json(call(OWNER, HttpMethod.GET, ROUTE, null)).get(0);
        assertThat(listed.get("voidReason").asString()).isEqualTo("entered twice");
        assertThat(listed.hasNonNull("voidedAt")).isTrue();
    }

    @Test
    void record_whenTheDateIsAfterToday_refusesAndStoresNothing() {
        // Given
        Map<String, Object> credit = ipoCredit();
        credit.put("movementDate", "2999-01-01");

        // When
        ResponseEntity<String> refused = call(OWNER, HttpMethod.POST, ROUTE, credit);

        // Then
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(JSON.readTree(refused.getBody()).get("refusal").get("reason").asString()).isEqualTo("DATED_IN_THE_FUTURE");
        assertThat(securityMovementRepository.findByEmail(OWNER)).isEmpty();
    }

    @Test
    void preview_whenAMovementWouldBeRecordedThenVoided_saysTheSharesAndKeepsNothing() {
        // When — 135 shares would arrive
        JsonNode arriving = json(call(OWNER, HttpMethod.POST, ROUTE + "/preview", ipoCredit()));

        // Then
        JsonNode held = arriving.get("holdings").get(0);
        assertThat(held.get("stockCode").asString()).isEqualTo("MEESHO");
        assertMoney(0.0, held.get("quantityBefore").asDouble());
        assertMoney(135.0, held.get("quantityAfter").asDouble());
        assertThat(arriving.get("years").size()).isZero();
        assertThat(securityMovementRepository.findByEmail(OWNER)).isEmpty();
        assertThat(portfolioRepository.findByEmail(OWNER)).isEmpty();

        // When it is recorded, voiding it would take them away
        String id = json(call(OWNER, HttpMethod.POST, ROUTE, ipoCredit())).get("id").asString();
        JsonNode leaving = json(call(OWNER, HttpMethod.POST, ROUTE + "/" + id + "/void/preview", null));

        // Then
        assertMoney(135.0, leaving.get("holdings").get(0).get("quantityBefore").asDouble());
        assertMoney(0.0, leaving.get("holdings").get(0).get("quantityAfter").asDouble());
        assertThat(securityMovementRepository.findById(id).orElseThrow().isVoided()).isFalse();
    }

    @Test
    void preview_whenAnEarlierCreditWouldChangeASale_saysTheYearsGain() {
        // Given — 10 credited at 100 on 10 Dec 2025, 4 sold at 150 on 15 Dec: a gain of (150 − 100) × 4 = 200
        Map<String, Object> credit = ipoCredit();
        credit.put("quantity", 10.0);
        credit.put("unitCost", 100.0);
        json(call(OWNER, HttpMethod.POST, ROUTE, credit));
        assertThat(trade(OWNER, "MEESHO", "SELL", 4, 150, "2025-12-15").getStatusCode().value()).isEqualTo(200);

        // When — 4 more, credited a day earlier at 120, would be the ones sold: (150 − 120) × 4 = 120
        credit.put("quantity", 4.0);
        credit.put("unitCost", 120.0);
        credit.put("movementDate", "2025-12-09");
        JsonNode effect = json(call(OWNER, HttpMethod.POST, ROUTE + "/preview", credit));

        // Then — the change is 80 less, whatever the sale's own charges are
        JsonNode year = effect.get("years").get(0);
        assertThat(year.get("financialYear").asString()).isEqualTo("2025-2026");
        assertMoney(80.0, year.get("realisedGainBefore").asDouble() - year.get("realisedGainAfter").asDouble());
        assertMoney(6.0, effect.get("holdings").get(0).get("quantityBefore").asDouble());
        assertMoney(10.0, effect.get("holdings").get(0).get("quantityAfter").asDouble());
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
        JsonNode refusal = JSON.readTree(refused.getBody()).get("refusal");
        assertThat(refusal.get("reason").asString()).isEqualTo("SALE_SHORT_OF_SHARES");
        assertThat(refusal.get("shortSales").get(0).get("date").asString()).isEqualTo("2025-12-15");
        assertMoney(2.0, refusal.get("shortSales").get(0).get("soldQuantity").asDouble());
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

    @Test
    void record_whenAnUnknownCostOpeningIsSold_excludesProfitAndListsUnknownCostSaleInPnl() {
        // Given — W-586c figure 1: opening INFY 150 on 2020-04-01, costUnknown, ON_OR_BEFORE 2019-03-31
        Map<String, Object> body = opening("2020-04-01");
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
        body.put("isin", isinFor("INFY"));
        body.put("quantity", 150.0);
        body.remove("totalCost");
        body.put("costUnknown", true);
        body.put("acquisitionDate", "2019-03-31");
        body.put("acquisitionDateBound", "ON_OR_BEFORE");
        body.put("acquisitionMode", "PURCHASE");
        JsonNode posted = json(call(OWNER, HttpMethod.POST, ROUTE, body));
        assertThat(posted.path("unitCost").isNull() || posted.path("unitCost").isMissingNode()).isTrue();

        // When — sell 150 on 2021-06-10 at ₹1,500 and fetch P&L for 2021-2022
        assertThat(trade(OWNER, "INFY", "SELL", 150, 1500, "2021-06-10").getStatusCode().value()).isEqualTo(200);
        JsonNode pnl = json(call(OWNER, HttpMethod.GET, "/api/v1/me/portfolio/profit-and-loss?financialYear=2021-2022", null));

        // Then — profit excludes it; unknownCostSales lists the row; costEvidence is [UNKNOWN_COST]
        assertThat(pnl.get("costEvidence").size()).isEqualTo(1);
        assertThat(pnl.get("costEvidence").get(0).asString()).isEqualTo("UNKNOWN_COST");
        assertThat(pnl.get("unknownCostSales").size()).isEqualTo(1);
        JsonNode unknownSale = pnl.get("unknownCostSales").get(0);
        assertThat(unknownSale.get("stockCode").asString()).isEqualTo("INFY");
        assertThat(unknownSale.get("sellDate").asString()).isEqualTo("2021-06-10");
        assertThat(unknownSale.get("stockName").asString()).isEqualTo(transactionRepository.findByEmail(OWNER).getFirst().getStockName());
        assertThat(unknownSale.get("brokerName").asString()).isEqualTo("ZERODHA");
        assertThat(unknownSale.get("accountHolderId").asString()).isEqualTo(ownHolderId(OWNER));
        assertMoney(150.0, unknownSale.get("quantity").asDouble());
        assertMoney(225000.0, unknownSale.get("saleValue").asDouble());
        JsonNode delivery = pnl.get("realisedProfits").get("gainsByAssetAndSegment").get("EQUITY").get("DELIVERY");
        assertMoney(0.0, delivery.get("profit").asDouble());
        assertThat(delivery.get("costEvidence").get(0).asString()).isEqualTo("UNKNOWN_COST");
        assertThat(delivery.get("unknownCostSales").size()).isEqualTo(1);
    }
}
