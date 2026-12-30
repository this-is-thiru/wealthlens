package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import java.net.URI;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The quarterly perform's answer (W-540d3b): what it considered, what it performed and the keys it rebuilt, what it skipped and
 * why. The route is `PUT /api/v1/me/corporate-actions/perform`; the request body is unchanged. No rate cards.
 */
class CorporateActionPerformAnswerIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "perform-answer@example.com";
    private static final String PERFORM = "/api/v1/me/corporate-actions/perform";
    private static final String ACTIONS = "/api/v1/me/corporate-actions";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("INFY", "RELIANCE");
    }

    @Test
    void perform_whenASplitIsRecordedAfterALaterSale_answersTheActionAndTheRebuiltKey() {
        // Given: 10 bought at ₹1,000 (1 Jan) and 6 sold at ₹520 (1 Mar), before the split is recorded
        trade("INFY", "BUY", 10, 1000, "2024-01-01");
        trade("INFY", "SELL", 6, 520, "2024-03-01");
        split("INFY", LocalDate.of(2024, 2, 1));
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.instruments SET name = 'Infosys Limited' WHERE stock_code = 'INFY'");

        // When
        JsonNode answer = perform("JANUARY", 2024);

        // Then: one action performed, one key rebuilt
        assertThat(answer.get("actions").size()).as(answer::toString).isEqualTo(1);
        JsonNode action = answer.get("actions").get(0);
        assertThat(action.get("type").asString()).isEqualTo("STOCK_SPLIT");
        assertThat(action.get("stockCode").asString()).isEqualTo("INFY");
        assertThat(action.get("recordDate").asString()).isEqualTo("2024-02-01");
        assertThat(action.get("brokerName").asString()).isEqualTo("ZERODHA");
        assertThat(action.get("outcome").asString()).isEqualTo("PERFORMED");
        assertThat(action.get("holdings").size()).isEqualTo(1);
        JsonNode holding = action.get("holdings").get(0);
        assertThat(holding.get("stockCode").asString()).isEqualTo("INFY");
        assertThat(holding.get("accountHolderId").asString()).isEqualTo(ownHolderId(EMAIL));
        assertThat(holding.get("status").asString()).isEqualTo("REBUILT");
        assertThat(action.get("stockName").asString()).isEqualTo("Infosys Limited");
        assertThat(holding.get("stockName").asString()).isEqualTo("Infosys Limited");
        assertThat(holding.get("accountHolderName").asString()).isEqualTo("Self");
        assertMoney(120.0, delivery(profitAndLoss()).get("profit").asDouble());
    }

    @Test
    void perform_whenTheApplyAlreadyMatchesTheReplay_answersTheKeyUnchanged() {
        // Given: 10 bought at ₹1,000 and a split the apply itself writes
        trade("INFY", "BUY", 10, 1000, "2024-01-01");
        split("INFY", LocalDate.of(2024, 2, 1));

        // When
        JsonNode answer = perform("JANUARY", 2024);

        // Then
        JsonNode action = answer.get("actions").get(0);
        assertThat(action.get("outcome").asString()).isEqualTo("PERFORMED");
        assertThat(action.get("holdings").get(0).get("status").asString()).isEqualTo("UNCHANGED");
    }

    @Test
    void perform_whenTheActionWasAlreadyPerformed_answersItSo() {
        // Given: an action performed once
        trade("INFY", "BUY", 10, 1000, "2024-01-01");
        split("INFY", LocalDate.of(2024, 2, 1));
        perform("JANUARY", 2024);

        // When the same quarter is performed again
        JsonNode answer = perform("JANUARY", 2024);

        // Then
        JsonNode action = answer.get("actions").get(0);
        assertThat(action.get("outcome").asString()).isEqualTo("ALREADY_PERFORMED");
        assertThat(action.get("reason").asString()).contains("already performed");
        assertThat(action.get("holdings").size()).isZero();
    }

    @Test
    void held_whenASplitIsPerformed_movesItFromStillToApplyToApplied() {
        // Given: Infosys held before its split; Reliance split too, but never held
        trade("INFY", "BUY", 10, 1000, "2024-01-01");
        String splitId = split("INFY", LocalDate.of(2024, 2, 1)).getId();
        split("RELIANCE", LocalDate.of(2024, 2, 1));

        // When
        JsonNode before = get("/api/v1/me/corporate-actions/held?applied=false").get("content");
        perform("JANUARY", 2024);
        JsonNode stillToApply = get("/api/v1/me/corporate-actions/held?applied=false").get("content");
        JsonNode applied = get("/api/v1/me/corporate-actions/held?applied=true").get("content");

        // Then
        assertThat(before.size()).as(before::toString).isEqualTo(1);
        assertThat(before.get(0).get("action").get("id").asString()).isEqualTo(splitId);
        assertThat(before.get(0).get("brokerName").asString()).isEqualTo("ZERODHA");
        assertThat(before.get(0).hasNonNull("appliedAt")).isFalse();
        assertThat(stillToApply.size()).as(stillToApply::toString).isZero();
        assertThat(applied.size()).as(applied::toString).isEqualTo(1);
        assertThat(applied.get(0).get("action").get("id").asString()).isEqualTo(splitId);
        assertThat(applied.get(0).get("appliedAt").asString()).endsWith("Z");
    }

    @Test
    void performOne_whenTwoSplitsAreInTheQuarter_appliesTheChosenOneAlone() {
        // Given: 10 of each bought before its split
        trade("INFY", "BUY", 10, 1000, "2024-01-01");
        trade("RELIANCE", "BUY", 10, 1000, "2024-01-01");
        String chosen = split("INFY", LocalDate.of(2024, 2, 1)).getId();
        String other = split("RELIANCE", LocalDate.of(2024, 2, 1)).getId();
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.instruments SET name = 'Infosys Limited' WHERE stock_code = 'INFY'");

        // When
        ResponseEntity<String> answered = call(HttpMethod.PUT, ACTIONS + "/" + chosen + "/perform?brokerName=ZERODHA", "USER", null);

        // Then
        assertThat(answered.getStatusCode().value()).as(answered.getBody()).isEqualTo(200);
        JsonNode action = JSON.readTree(answered.getBody());
        assertThat(action.get("corporateActionId").asString()).isEqualTo(chosen);
        assertThat(action.path("skipReason").isString()).isFalse();
        assertThat(action.get("stockName").asString()).isEqualTo("Infosys Limited");
        assertThat(action.get("holdings").get(0).get("accountHolderName").asString()).isEqualTo("Self");
        assertThat(action.get("outcome").asString()).isEqualTo("PERFORMED");
        assertThat(action.get("holdings").size()).isEqualTo(1);
        assertThat(portfolioRepository.findByEmail(EMAIL)).extracting(AssetEntity::getStockCode, AssetEntity::getQuantity)
                .containsExactlyInAnyOrder(tuple("INFY", 20.0), tuple("RELIANCE", 10.0));
        JsonNode stillToApply = get(ACTIONS + "/held?applied=false").get("content");
        assertThat(stillToApply.size()).isEqualTo(1);
        assertThat(stillToApply.get(0).get("action").get("id").asString()).isEqualTo(other);
    }

    @Test
    void performOne_whenItsExDateIsAhead_skipsItAndChangesNothing() {
        // Given
        trade("INFY", "BUY", 10, 1000, "2024-01-01");
        String ahead = split("INFY", LocalDate.of(2099, 2, 1)).getId();

        // When
        JsonNode action = JSON.readTree(call(HttpMethod.PUT, ACTIONS + "/" + ahead + "/perform?brokerName=ZERODHA", "USER", null).getBody());

        // Then
        assertThat(action.get("outcome").asString()).isEqualTo("SKIPPED");
        assertThat(action.get("reason").asString()).isEqualTo("action ex-date has not arrived");
        assertThat(action.get("skipReason").asString()).isEqualTo("NOT_YET_DUE");
        assertThat(portfolioRepository.findByEmail(EMAIL)).extracting(AssetEntity::getQuantity).containsExactly(10.0);
    }

    @Test
    void performOne_whenItIsADividend_isRefused() {
        // Given
        CorporateActionEntity dividend = split("INFY", LocalDate.of(2024, 2, 1));
        dividend.setType(CorporateActionType.DIVIDEND);
        corporateActionRepository.save(dividend);

        // When
        ResponseEntity<String> answered = call(HttpMethod.PUT, ACTIONS + "/" + dividend.getId() + "/perform?brokerName=ZERODHA", "USER", null);

        // Then
        assertThat(answered.getStatusCode().value()).isEqualTo(400);
        assertThat(answered.getBody()).contains("A DIVIDEND is not applied to a holding");
    }

    @Test
    void performOne_whenTheEventCannotBeApplied_givesTheReasonAndTheEvent() {
        // Given
        trade("INFY", "BUY", 10, 1000, "2024-01-01");
        CorporateActionEntity event = split("INFY", LocalDate.of(2024, 2, 1));
        String mine = ACTIONS + "/" + event.getId() + "/perform?brokerName=ZERODHA";
        String everyones = "/api/v1/admin/corporate-actions/" + event.getId() + "/perform";

        // When / Then
        assertRefused(call(HttpMethod.PUT, everyones, "SUPER_USER", null), "APPLIED_BY_EACH_USER", event);
        event.setRatio("two for one");
        corporateActionRepository.save(event);
        assertRefused(call(HttpMethod.PUT, mine, "USER", null), "RATIO_NOT_READ", event);
        event.setRatio("1:1");
        event.setType(CorporateActionType.BONUS);
        corporateActionRepository.save(event);
        assertRefused(call(HttpMethod.PUT, mine, "USER", null), "ALLOTMENT_DATE_MISSING", event);
        event.setType(CorporateActionType.RIGHTS_ISSUANCE);
        corporateActionRepository.save(event);
        assertRefused(call(HttpMethod.PUT, mine, "USER", null), "RECORDED_ONLY", event);
        assertRefused(call(HttpMethod.PUT, everyones, "SUPER_USER", null), "RECORDED_ONLY", event);
    }

    @Test
    void perform_whenTheRequestDoesNotSayWhatToApply_givesTheReasonAndNoEvent() {
        // Given
        Map<String, Object> noBroker = Map.of("month", "JANUARY", "year", 2024);
        Map<String, Object> noQuarter = Map.of("month", "FEBRUARY", "year", 2024, "brokerName", "ZERODHA");

        // When / Then
        assertThat(refusal(call(HttpMethod.PUT, PERFORM, "USER", noBroker)).get("reason").asString()).isEqualTo("BROKER_MISSING");
        JsonNode month = refusal(call(HttpMethod.PUT, PERFORM, "USER", noQuarter));
        assertThat(month.get("reason").asString()).isEqualTo("NOT_A_QUARTERS_START");
        assertThat(month.hasNonNull("event")).isFalse();
    }

    private static void assertRefused(ResponseEntity<String> answered, String reason, CorporateActionEntity event) {
        JsonNode refusal = refusal(answered);
        assertThat(refusal.get("reason").asString()).isEqualTo(reason);
        assertThat(refusal.get("event").get("id").asString()).isEqualTo(event.getId());
        assertThat(refusal.get("event").get("type").asString()).isEqualTo(event.getType().name());
        assertThat(refusal.get("event").get("stockCode").asString()).isEqualTo("INFY");
    }

    private static JsonNode refusal(ResponseEntity<String> answered) {
        assertThat(answered.getStatusCode().value()).as(answered.getBody()).isEqualTo(400);
        return JSON.readTree(answered.getBody()).get("refusal");
    }

    @Test
    void corporateActions_whenSearched_answersThoseMatchingEveryPartAlone() {
        // Given
        String inFebruary = split("INFY", LocalDate.of(2024, 2, 1)).getId();
        String inMarch = split("INFY", LocalDate.of(2024, 3, 1)).getId();
        split("RELIANCE", LocalDate.of(2024, 2, 1));

        // When / Then
        assertThat(idsOf("search=inf")).containsExactly(inMarch, inFebruary);
        assertThat(idsOf("search=inf&from=2024-01-15&to=2024-02-01")).containsExactly(inFebruary);
        assertThat(idsOf("search=inf%20reliance")).isEmpty();
        assertThat(idsOf("type=BONUS")).isEmpty();
        assertThat(idsOf("type=STOCK_SPLIT")).hasSize(3);
        assertThat(idsOf("type=STOCK_SPLIT&ids=" + inFebruary)).containsExactly(inFebruary);
        assertThat(call(HttpMethod.GET, ACTIONS + "?from=2024-01-15", "USER", null).getStatusCode().value()).isEqualTo(400);
    }

    /** W-739: ex-date 5 March 2099 is ahead of any day this runs on, though the record date is in the quarter asked for. */
    @Test
    void perform_whenASplitsExDateIsAhead_skipsItAndAppliesTheOthers() {
        // Given
        trade("INFY", "BUY", 10, 1000, "2024-01-01");
        trade("RELIANCE", "BUY", 3, 1000, "2024-01-01");
        CorporateActionEntity ahead = split("INFY", LocalDate.of(2024, 2, 1));
        ahead.setExDate(LocalDate.of(2099, 3, 5));
        corporateActionRepository.save(ahead);
        split("RELIANCE", LocalDate.of(2024, 2, 1));

        // When
        JsonNode actions = perform("JANUARY", 2024).get("actions");

        // Then — 10 INFY stay 10; 3 RELIANCE split two for one are 6
        Map<String, String> outcomes = new HashMap<>();
        actions.forEach(action -> outcomes.put(action.get("stockCode").asString(), action.get("outcome").asString()));
        assertThat(outcomes).isEqualTo(Map.of("INFY", "SKIPPED", "RELIANCE", "PERFORMED"));
        actions.valueStream().filter(action -> "INFY".equals(action.get("stockCode").asString()))
                .forEach(action -> assertThat(action.get("reason").asString()).isEqualTo("action ex-date has not arrived"));
        assertThat(portfolioRepository.findByEmail(EMAIL)).extracting(AssetEntity::getStockCode, AssetEntity::getQuantity)
                .containsExactlyInAnyOrder(tuple("INFY", 10.0), tuple("RELIANCE", 6.0));
    }

    private List<String> idsOf(String query) {
        List<String> ids = new ArrayList<>();
        get(ACTIONS + "?" + query).get("content").forEach(action -> ids.add(action.get("id").asString()));
        return ids;
    }

    private JsonNode get(String path) {
        ResponseEntity<String> answered = call(HttpMethod.GET, path, "USER", null);
        assertThat(answered.getStatusCode().value()).as(answered.getBody()).isEqualTo(200);
        return JSON.readTree(answered.getBody());
    }

    private CorporateActionEntity split(String stockCode, LocalDate recordDate) {
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode(stockCode);
        split.setStockName(stockCode);
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRecordDate(recordDate);
        split.setExDate(recordDate);
        split.setRatio("2:1");
        split.setPriority(1);
        return corporateActionRepository.save(split);
    }

    private void trade(String stockCode, String side, double quantity, double price, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", stockCode);
        body.put("stockName", stockCode);
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("accountHolderId", ownHolderId(EMAIL));
        body.put("transactionType", side);
        body.put("price", price);
        body.put("quantity", quantity);
        body.put("transactionDate", date);
        ResponseEntity<String> traded = call(HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", "USER", body);
        assertThat(traded.getStatusCode().value()).as(traded.getBody()).isEqualTo(200);
    }

    private JsonNode perform(String month, int year) {
        Map<String, Object> body = new HashMap<>();
        body.put("month", month);
        body.put("year", year);
        body.put("brokerName", "ZERODHA");
        ResponseEntity<String> answered = call(HttpMethod.PUT, PERFORM, "USER", body);
        assertThat(answered.getStatusCode().value()).as(answered.getBody()).isEqualTo(200);
        return JSON.readTree(answered.getBody());
    }

    private JsonNode profitAndLoss() {
        String path = "/api/v1/me/portfolio/profit-and-loss?financialYear=2023-2024&accountHolderId=" + ownHolderId(EMAIL);
        ResponseEntity<String> answered = call(HttpMethod.GET, path, "USER", null);
        assertThat(answered.getStatusCode().value()).as(answered.getBody()).isEqualTo(200);
        return JSON.readTree(answered.getBody());
    }

    private static JsonNode delivery(JsonNode pnl) {
        return pnl.get("realisedProfits").get("gainsByAssetAndSegment").get("EQUITY").get("DELIVERY");
    }

    private ResponseEntity<String> call(HttpMethod method, String path, String role, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(generateToken(EMAIL, role));
        return exchange(URI.create(serverUrl + path), method,
                new HttpEntity<>(body, headers), String.class);
    }
}
