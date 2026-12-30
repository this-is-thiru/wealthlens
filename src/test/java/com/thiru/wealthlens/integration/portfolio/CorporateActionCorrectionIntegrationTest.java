package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionPerformDto;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionRefusalReason;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionLegRepository;
import com.thiru.wealthlens.portfolio.event.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.entity.helper.AuditColumns;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * An administrator corrects or deletes a recorded corporate action (W-655, W-656): freely while nothing rests on it, and never so that a
 * holding, a trade or an ISIN on file is left resting on a fact that changed.
 */
class CorporateActionCorrectionIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "ca-correct-admin@example.com";
    private static final String USER = "ca-correct-user@example.com";
    private static final String ROUTE = "/api/v1/admin/corporate-actions";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private CorporateActionService corporateActionService;

    @Autowired
    private CorporateActionLegRepository corporateActionLegRepository;

    @Autowired
    private InstrumentAliasService instrumentAliasService;

    @Test
    void correctCorporateAction_whenNothingRestsOnIt_replacesItsFactsAndLegs() {
        // Given
        String id = recorded(bonus("ACME", "1:1", "2024-06-03"));

        // When
        Map<String, Object> correction = bonus("ACME", "2:1", "2024-06-05");
        correction.put("allotmentDate", "2024-06-07");
        HttpResponse<String> corrected = send("PUT", ROUTE + "/" + id, correction);

        // Then
        assertThat(corrected.statusCode()).as(corrected.body()).isEqualTo(200);
        CorporateActionEntity stored = corporateActionRepository.findById(id).orElseThrow();
        assertThat(stored.getRatio()).isEqualTo("2:1");
        assertThat(stored.getRecordDate()).isEqualTo(LocalDate.of(2024, 6, 5));
        assertThat(stored.getAuditMetadata().getCreatedAt()).isNotNull();
        assertThat(corporateActionLegRepository.findByCorporateActionIdOrderByLegIndexAsc(id)).singleElement()
                .satisfies(leg -> {
                    assertThat(leg.getRatio()).isEqualTo("2:1");
                    assertThat(leg.getCreditedOn()).isEqualTo(LocalDate.of(2024, 6, 7));
                });
        assertThat(corporateActionRepository.count()).isEqualTo(1);
    }

    /** The row is every user's: written by each trade, it said it had been corrected and made trades of one stock wait on each other. */
    @Test
    void buy_whenItsStockHasABonusOnFile_leavesTheActionsRowAsItWas() {
        // Given
        registerIsins("ACME");
        String id = recorded(bonus("ACME", "1:1", "2024-06-03"));
        AuditColumns before = corporateActionRepository.findById(id).orElseThrow().getAuditMetadata();

        // When
        buy("ACME");

        // Then
        assertThat(corporateActionRepository.findById(id).orElseThrow().getAuditMetadata()).isEqualTo(before);
    }

    @Test
    void correctCorporateAction_whenDemergerChanges_replacesTheStocksItAllots() {
        // Given
        String id = recorded(demerger("80:20", "CHILD"));

        // When
        HttpResponse<String> corrected = send("PUT", ROUTE + "/" + id, demerger("75.5:24.5", "NEWCHILD"));

        // Then
        assertThat(corrected.statusCode()).as(corrected.body()).isEqualTo(200);
        CorporateActionEntity stored = corporateActionRepository.findById(id).orElseThrow();
        assertThat(stored.getDemergerDetail().getDemergerPriceRatio()).isEqualTo("75.5:24.5");
        assertThat(stored.getDemergerDetail().getDemergerStocks()).singleElement()
                .satisfies(stock -> assertThat(stock.getStockCode()).isEqualTo("NEWCHILD"));
        assertThat(corporateActionLegRepository.findByCorporateActionIdOrderByLegIndexAsc(id))
                .extracting(CorporateActionLegEntity::getTargetStockCode).containsExactly("PARENT", "NEWCHILD");
    }

    @Test
    void correctCorporateAction_whenStockTypeOrACheckOfAddingFails_refusesAndChangesNothing() {
        // Given
        String id = recorded(bonus("ACME", "1:1", "2024-06-03"));
        String september = recorded(bonus("ACME", "1:2", "2024-09-02"));
        Map<String, Object> split = bonus("ACME", "2:1", "2024-06-03");
        split.put("type", "STOCK_SPLIT");

        // When / Then
        refusal(send("PUT", ROUTE + "/" + id, bonus("OTHER", "1:1", "2024-06-03")), "keeps its stock and type",
                CorporateActionRefusalReason.ANOTHER_STOCK_OR_TYPE);
        refusal(send("PUT", ROUTE + "/" + id, split), "keeps its stock and type", CorporateActionRefusalReason.ANOTHER_STOCK_OR_TYPE);
        assertRefused(send("PUT", ROUTE + "/" + id, bonus("ACME", "1.5:1", "2024-06-03")), "A bonus ratio");
        assertThat(texts(refusal(send("PUT", ROUTE + "/" + id, bonus("ACME", "1:1", "2024-09-02")), "already present",
                CorporateActionRefusalReason.ALREADY_RECORDED).get("otherActionIds"))).containsExactly(september);
        refusal(send("PUT", ROUTE + "/not-there", bonus("ACME", "1:1", "2024-06-03")), "No corporate action found",
                CorporateActionRefusalReason.NOT_ON_FILE);
        assertThat(corporateActionRepository.findById(id).orElseThrow().getRecordDate()).isEqualTo(LocalDate.of(2024, 6, 3));
    }

    @Test
    void correctCorporateAction_whenPerformed_changesTheDescriptionAndRefusesTheRatio() {
        // Given
        String id = performedSplit();
        ObjectNode asAnswered = answered(id);
        asAnswered.put("description", "Split of each share into two");
        asAnswered.put("stockName", "Acme Limited");
        asAnswered.put("announcementDate", "2024-04-20");
        Map<String, Object> otherRatio = split("ACME");
        otherRatio.put("ratio", "5:1");

        // When
        HttpResponse<String> described = send("PUT", ROUTE + "/" + id, asAnswered);
        HttpResponse<String> refused = send("PUT", ROUTE + "/" + id, otherRatio);

        // Then
        assertThat(described.statusCode()).as(described.body()).isEqualTo(200);
        assertThat(texts(refusal(refused, "this changes ratio, legs", CorporateActionRefusalReason.ALREADY_USED).get("fields")))
                .containsExactly("ratio", "legs");
        CorporateActionEntity stored = corporateActionRepository.findById(id).orElseThrow();
        assertThat(stored.getDescription()).isEqualTo("Split of each share into two");
        assertThat(stored.getStockName()).isEqualTo("Acme Limited");
        assertThat(stored.getAnnouncementDate()).isEqualTo(LocalDate.of(2024, 4, 20));
        assertThat(stored.getRatio()).isEqualTo("2:1");
    }

    @Test
    void correctCorporateAction_whenItPutAnIsinOnFile_keepsThatIsinAndDay() {
        // Given
        registerIsin("ACME", "INE000A01011");
        Map<String, Object> split = split("ACME");
        split.put("toIsin", "INE000A01029");
        String id = recorded(split);
        Map<String, Object> laterDay = new HashMap<>(split);
        laterDay.put("exDate", "2024-06-10");
        Map<String, Object> described = new HashMap<>(split);
        described.put("description", "Split");

        // When / Then
        assertThat(refusal(send("PUT", ROUTE + "/" + id, laterDay), "INE000A01029 for ACME from 2024-06-03",
                CorporateActionRefusalReason.ISIN_PUT_ON_FILE).at("/isins/0/isin").asString()).isEqualTo("INE000A01029");
        assertThat(send("PUT", ROUTE + "/" + id, described).statusCode()).isEqualTo(200);
        assertThat(instrumentAliasService.isinOn("ACME", LocalDate.of(2024, 6, 3))).contains("INE000A01029");
    }

    @Test
    void correctCorporateAction_whenItAddsTheNewIsin_putsItOnFile() {
        // Given
        registerIsin("ACME", "INE000A01011");
        String id = recorded(split("ACME"));
        Map<String, Object> withIsin = split("ACME");
        withIsin.put("toIsin", "INE000A01029");

        // When
        HttpResponse<String> corrected = send("PUT", ROUTE + "/" + id, withIsin);

        // Then
        assertThat(corrected.statusCode()).as(corrected.body()).isEqualTo(200);
        assertThat(instrumentAliasService.isinOn("ACME", LocalDate.of(2024, 6, 2))).contains("INE000A01011");
        assertThat(instrumentAliasService.isinOn("ACME", LocalDate.of(2024, 6, 3))).contains("INE000A01029");
    }

    @Test
    void deleteCorporateActions_whenPerformed_refusesAndKeepsIt() {
        // Given
        String id = performedSplit();

        // When / Then
        refusal(send("DELETE", ROUTE + "/" + id, null), "cannot be deleted", CorporateActionRefusalReason.ALREADY_USED);
        assertThat(corporateActionRepository.existsById(id)).isTrue();
    }

    @Test
    void deleteCorporateActions_whenARenameWasPerformed_refusesWithAndWithoutHolders() {
        // Given — one rename moved a trade, the other only its code
        registerIsins("HELDOLD");
        buy("HELDOLD");
        putOnFile("BAREOLD", AssetType.EQUITY);
        String held = recorded(rename("HELDOLD", "HELDNEW"));
        String bare = recorded(rename("BAREOLD", "BARENEW"));
        assertThat(send("PUT", ROUTE + "/" + held + "/perform", null).statusCode()).isEqualTo(200);
        assertThat(send("PUT", ROUTE + "/" + bare + "/perform", null).statusCode()).isEqualTo(200);

        // When / Then
        assertRefused(send("DELETE", ROUTE + "/" + held, null), "cannot be deleted");
        assertRefused(send("DELETE", ROUTE + "/" + bare, null), "cannot be deleted");
    }

    @Test
    void deleteCorporateActions_whenOnlyALotCarriesItsCopy_refuses() {
        // Given — a lot recorded before trades were, so no trade carries the copy
        String id = recorded(bonus("ACME", "1:1", "2024-06-03"));
        AssetEntity lot = new AssetEntity();
        lot.setEmail(USER);
        lot.setAccountHolderId(ownHolderId(USER));
        lot.setStockCode("ACME");
        lot.setStockName("Acme Ltd");
        lot.setAssetType(AssetType.EQUITY);
        lot.setBrokerName(BrokerName.ZERODHA);
        lot.setTransactionType(TransactionType.BUY);
        lot.setQuantity(10.0);
        lot.setPrice(100.0);
        lot.setTransactionDate(LocalDate.of(2024, 1, 10));
        lot.getCorporateActions().add(corporateActionRepository.findById(id).orElseThrow());
        saveAsset(lot);

        // When / Then
        assertRefused(send("DELETE", ROUTE + "/" + id, null), "cannot be deleted");
    }

    @Test
    void deleteCorporateActions_whenItPutAnIsinOnFileOrIsUnknown_refuses() {
        // Given
        registerIsin("ACME", "INE000A01011");
        Map<String, Object> split = split("ACME");
        split.put("toIsin", "INE000A01029");
        String id = recorded(split);

        // When / Then
        JsonNode isin = refusal(send("DELETE", ROUTE + "/" + id, null), "INE000A01029 for ACME from 2024-06-03",
                CorporateActionRefusalReason.ISIN_PUT_ON_FILE).at("/isins/0");
        assertThat(isin.get("stockCode").asString()).isEqualTo("ACME");
        assertThat(isin.get("isin").asString()).isEqualTo("INE000A01029");
        assertThat(isin.get("from").asString()).isEqualTo("2024-06-03");
        refusal(send("DELETE", ROUTE + "/not-there", null), "No corporate action found", CorporateActionRefusalReason.NOT_ON_FILE);
    }

    @Test
    void deleteCorporateActions_whenNothingRestsOnIt_removesItWithItsLegsAndStocks() {
        // Given
        String id = recorded(demerger("80:20", "CHILD"));
        String rename = recorded(rename("BAREOLD", "BARENEW"));

        // When / Then
        assertThat(send("DELETE", ROUTE + "/" + id, null).statusCode()).isEqualTo(200);
        assertThat(send("DELETE", ROUTE + "/" + rename, null).statusCode()).isEqualTo(200);
        assertThat(corporateActionRepository.count()).isZero();
        assertThat(corporateActionLegRepository.count()).isZero();
    }

    @Test
    void updateCorporateActionPriority_whenPerformed_refusesAndKeepsTheOrder() {
        // Given
        String id = performedSplit();

        // When / Then
        refusal(send("PATCH", ROUTE + "/" + id, Map.of("priority", 7)), "its priority cannot be changed",
                CorporateActionRefusalReason.ALREADY_USED);
        refusal(send("PATCH", ROUTE + "/" + id, Map.of("priority", 0)), "priority is same", CorporateActionRefusalReason.ORDER_UNCHANGED);
        refusal(send("PATCH", ROUTE + "/not-there", Map.of("priority", 7)), "No corporate actions found",
                CorporateActionRefusalReason.NOT_ON_FILE);
        assertThat(corporateActionRepository.findById(id).orElseThrow().getPriority()).isZero();
    }

    @Test
    void updateCorporateActionPriority_whenAnotherActionOfTheDayHasIt_refusesUntilItIsFree() {
        // Given — a bonus and a split of one day, and a bonus of another day with the number asked for
        String bonus = recorded(bonus("ACME", "1:1", "2024-06-03"));
        Map<String, Object> second = split("ACME");
        second.put("priority", 1);
        String split = recorded(second);
        Map<String, Object> otherDay = bonus("ACME", "1:2", "2024-09-02");
        otherDay.put("priority", 2);
        recorded(otherDay);

        // When / Then
        assertThat(texts(refusal(send("PATCH", ROUTE + "/" + bonus, Map.of("priority", 1)), split,
                CorporateActionRefusalReason.ORDER_TAKEN).get("otherActionIds"))).containsExactly(split);
        assertThat(corporateActionRepository.findById(bonus).orElseThrow().getPriority()).isZero();
        assertThat(send("PATCH", ROUTE + "/" + split, Map.of("priority", 2)).statusCode()).isEqualTo(200);
        assertThat(send("PATCH", ROUTE + "/" + bonus, Map.of("priority", 1)).statusCode()).isEqualTo(200);
    }

    @Test
    void use_whenPerformedOrNot_saysWhetherAnythingRestsOnIt() {
        // Given
        String performed = performedSplit();
        String untouched = recorded(bonus("ACME", "1:1", "2024-09-02"));

        // When / Then
        assertThat(useOf(performed).get("used").asBoolean()).isTrue();
        assertThat(useOf(untouched).get("used").asBoolean()).isFalse();
        assertThat(useOf(untouched).get("isinsPutOnFile").size()).isZero();
        assertRefused(send("GET", ROUTE + "/not-there/use", null), "No corporate action found");
        assertThat(send("GET", ROUTE + "/" + performed + "/use", null, generateToken(USER)).statusCode()).isEqualTo(403);
    }

    @Test
    void use_whenItPutAnIsinOnFile_namesTheIsinItsStockAndDay() {
        // Given
        registerIsin("ACME", "INE000A01011");
        Map<String, Object> split = split("ACME");
        split.put("toIsin", "INE000A01029");

        // When
        ObjectNode use = useOf(recorded(split));

        // Then
        assertThat(use.get("used").asBoolean()).isFalse();
        assertThat(use.get("isinsPutOnFile")).singleElement().satisfies(isin -> {
            assertThat(isin.get("stockCode").asString()).isEqualTo("ACME");
            assertThat(isin.get("isin").asString()).isEqualTo("INE000A01029");
            assertThat(isin.get("from").asString()).isEqualTo("2024-06-03");
        });
    }

    private ObjectNode useOf(String id) {
        HttpResponse<String> answer = send("GET", ROUTE + "/" + id + "/use", null);
        assertThat(answer.statusCode()).as(answer.body()).isEqualTo(200);
        return (ObjectNode) JSON.readTree(answer.body());
    }

    private String performedSplit() {
        registerIsins("ACME");
        buy("ACME");
        String id = recorded(split("ACME"));
        corporateActionService.performPendingCorporateActions(USER, new CorporateActionPerformDto("APRIL", 2024, BrokerName.ZERODHA), false);
        assertThat(portfolioRepository.findByEmail(USER)).singleElement().extracting(AssetEntity::getQuantity).isEqualTo(20.0);
        return id;
    }

    /** Records the action through the route and answers its id. */
    private String recorded(Map<String, Object> body) {
        HttpResponse<String> added = send("POST", ROUTE, body);
        assertThat(added.statusCode()).as(added.body()).isEqualTo(200);
        return corporateActionRepository.findByStockCodeAndRecordDateAndOrderByPriorityAsc(
                        (String) body.get("stockCode"), LocalDate.parse((String) body.get("recordDate"))).stream()
                .filter(action -> action.getType() == CorporateActionType.valueOf((String) body.get("type")))
                .findFirst().orElseThrow().getId();
    }

    private ObjectNode answered(String id) {
        HttpResponse<String> answer = send("GET", "/api/v1/me/corporate-actions/" + id, null);
        assertThat(answer.statusCode()).as(answer.body()).isEqualTo(200);
        return (ObjectNode) JSON.readTree(answer.body());
    }

    private static void assertRefused(HttpResponse<String> response, String reason) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
        assertThat(JSON.readTree(response.body()).get("detail").asString()).contains(reason);
    }

    /** The refusal's facts, once its sentence is checked (W-849). */
    private static JsonNode refusal(HttpResponse<String> response, String sentence, CorporateActionRefusalReason reason) {
        assertRefused(response, sentence);
        JsonNode refusal = JSON.readTree(response.body()).get("refusal");
        assertThat(refusal.get("reason").asString()).isEqualTo(reason.name());
        return refusal;
    }

    private static List<String> texts(JsonNode list) {
        return list.valueStream().map(JsonNode::asString).toList();
    }

    private static Map<String, Object> bonus(String stockCode, String ratio, String recordDate) {
        Map<String, Object> body = action(stockCode, "BONUS", recordDate);
        body.put("ratio", ratio);
        return body;
    }

    private static Map<String, Object> split(String stockCode) {
        Map<String, Object> body = action(stockCode, "STOCK_SPLIT", "2024-06-03");
        body.put("ratio", "2:1");
        return body;
    }

    private static Map<String, Object> rename(String stockCode, String toStockCode) {
        Map<String, Object> body = action(stockCode, "NAME_OR_SYMBOL_CHANGE", "2024-06-03");
        body.put("toStockCode", toStockCode);
        body.put("toStockName", toStockCode);
        return body;
    }

    private static Map<String, Object> demerger(String priceRatio, String allotted) {
        Map<String, Object> body = action("PARENT", "DEMERGER", "2024-06-03");
        body.put("demergerDetail", Map.of("demergerRatio", "1:1", "demergerPriceRatio", priceRatio, "mainStockCode", "PARENT",
                "mainStockName", "Parent Ltd", "demergerStocks", List.of(Map.of("stockCode", allotted, "stockName", allotted))));
        return body;
    }

    private static Map<String, Object> action(String stockCode, String type, String recordDate) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", stockCode);
        body.put("stockName", stockCode + " Ltd");
        body.put("type", type);
        body.put("assetType", "EQUITY");
        body.put("recordDate", recordDate);
        body.put("exDate", recordDate);
        return body;
    }

    private void buy(String stockCode) {
        Map<String, Object> trade = new HashMap<>();
        trade.put("stockCode", stockCode);
        trade.put("stockName", stockCode + " Ltd");
        trade.put("exchangeName", "NSE");
        trade.put("brokerName", "ZERODHA");
        trade.put("accountHolderId", ownHolderId(USER));
        trade.put("assetType", "EQUITY");
        trade.put("transactionType", "BUY");
        trade.put("quantity", 10);
        trade.put("price", 100);
        trade.put("transactionDate", "2024-01-10");
        HttpResponse<String> bought = send("POST", "/api/v1/me/portfolio/transaction/v2", trade, generateToken(USER));
        assertThat(bought.statusCode()).as(bought.body()).isEqualTo(200);
    }

    private void registerIsin(String stockCode, String isin) {
        Map<String, Object> alias = new HashMap<>();
        alias.put("kind", "ISIN");
        alias.put("brokerName", null);
        alias.put("value", isin);
        alias.put("stockCode", stockCode);
        putOnFile(List.of(alias));
    }

    private HttpResponse<String> send(String method, String path, Object body) {
        return send(method, path, body, generateToken(ADMIN, "SUPER_USER"));
    }

    private static HttpResponse<String> send(String method, String path, Object body, String token) {
        HttpRequest.BodyPublisher content = body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body));
        HttpRequest request = HttpRequest.newBuilder(URI.create(serverUrl + path))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json").method(method, content).build();
        try {
            return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException | InterruptedException failure) {
            throw new IllegalStateException(failure);
        }
    }

    @Test
    void record_whenAskedForTheAction_answersItWithItsIdAndTheSameAfterACorrection() {
        // When
        HttpResponse<String> added = send("POST", ROUTE + "/entries", bonus("ACME", "1:1", "2024-06-03"));

        // Then
        assertThat(added.statusCode()).as(added.body()).isEqualTo(201);
        JsonNode action = JSON.readTree(added.body());
        String id = action.get("id").asString();
        assertThat(action.get("ratio").asString()).isEqualTo("1:1");
        assertThat(action.get("legs").size()).isEqualTo(1);
        assertThat(action).isEqualTo(answered(id));

        // When
        HttpResponse<String> corrected = send("PUT", ROUTE + "/entries/" + id, bonus("ACME", "2:1", "2024-06-05"));

        // Then
        assertThat(corrected.statusCode()).as(corrected.body()).isEqualTo(200);
        JsonNode now = JSON.readTree(corrected.body());
        assertThat(now.get("id").asString()).isEqualTo(id);
        assertThat(now.get("ratio").asString()).isEqualTo("2:1");
        assertThat(now.at("/legs/0/ratio").asString()).isEqualTo("2:1");
        assertThat(now).isEqualTo(answered(id));
        assertThat(corporateActionRepository.count()).isEqualTo(1);
    }
}
