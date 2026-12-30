package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import java.net.URI;
import java.util.HashMap;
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
 * What a rebuild keeps and what a holder reads (W-540d2b): one correction per changed key, the *Late split* figures, the route,
 * and none for a rebuild that changes nothing or is refused. No rate cards, so the hand-worked figures carry no charge.
 */
class HoldingCorrectionIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "holding-correction@example.com";
    private static final String YEAR = "2023-2024";
    private static final String REBUILD = "/api/v1/admin/portfolio/users/" + EMAIL + "/holding-rebuild";
    private static final String CORRECTIONS = "/api/v1/me/portfolio/holding-corrections";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @BeforeEach
    void registerTheTradedIsins() {
        haveAccounts(EMAIL);
        registerIsins("INFY");
    }

    @Test
    void rebuild_whenAStoredSaleWasAltered_writesOneCorrectionTheRouteReads() {
        // Given: 10 bought at ₹1,000, 4 sold at ₹1,200, and the stored row's gain altered to ₹801
        // (the late-split case is the perform's own, W-540d3a, covered by LateActionRebuildIntegrationTest)
        trade("BUY", 10, 1000, "2024-01-01");
        trade("SELL", 4, 1200, "2024-03-01");
        TradeOutcomeEntity altered = tradeOutcomeRepository.findByEmail(EMAIL).getFirst();
        altered.setNetProfit(altered.getNetProfit() + 1);
        tradeOutcomeRepository.save(onFile(altered));

        // When
        assertThat(ok(rebuild()).get("status").asString()).isEqualTo("REBUILT");

        // Then: one correction, the key, the date its replay covered from, and the before and after
        JsonNode content = corrections();
        assertThat(content.size()).as(content::toString).isEqualTo(1);
        JsonNode correction = content.get(0);
        assertThat(correction.get("stockCode").asString()).isEqualTo("INFY");
        assertThat(correction.get("brokerName").asString()).isEqualTo("ZERODHA");
        assertThat(correction.get("accountHolderId").asString()).isEqualTo(ownHolderId(EMAIL));
        assertThat(correction.get("fromDate").asString()).isEqualTo("2024-01-01");
        assertThat(correction.get("quantityBefore").asDouble()).isEqualTo(6.0);
        assertThat(correction.get("quantityAfter").asDouble()).isEqualTo(6.0);
        assertMoney(801.0, correction.get("realisedGainBefore").get(YEAR).asDouble());
        assertMoney(800.0, correction.get("realisedGainAfter").get(YEAR).asDouble());
        assertThat(correction.get("createdAt").asString()).endsWith("Z");

        // And a second rebuild changes nothing and writes nothing
        assertThat(ok(rebuild()).get("status").asString()).isEqualTo("UNCHANGED");
        assertThat(corrections().size()).isEqualTo(1);
    }

    @Test
    void corrections_whenNarrowed_keepsThoseThatMatchEveryPartGiven() {
        // Given: one correction of the own holder's INFY at Zerodha
        trade("BUY", 10, 1000, "2024-01-01");
        trade("SELL", 4, 1200, "2024-03-01");
        TradeOutcomeEntity altered = tradeOutcomeRepository.findByEmail(EMAIL).getFirst();
        altered.setNetProfit(altered.getNetProfit() + 1);
        tradeOutcomeRepository.save(onFile(altered));
        assertThat(ok(rebuild()).get("status").asString()).isEqualTo("REBUILT");
        String own = ownHolderId(EMAIL);

        // When / Then
        assertThat(corrections("?stockCode=INFY&brokerName=ZERODHA&accountHolderId=" + own).size()).isEqualTo(1);
        assertThat(corrections("?stockCode=&accountHolderId=").size()).isEqualTo(1);
        assertThat(corrections("?stockCode=TCS").size()).isZero();
        assertThat(corrections("?brokerName=UPSTOX").size()).isZero();
        assertThat(corrections("?accountHolderId=" + holderId(EMAIL, "Ravi")).size()).isZero();
    }

    /** The app's day is India's: 30 December runs from 18:30 UTC on the 29th to 18:30 UTC on the 30th. */
    @Test
    void corrections_whenDaysAreGiven_keepsThoseMadeOnThemInIndiaAndNamesTheStock() {
        // Given: one correction, made in the first minute of 30 December in India
        trade("BUY", 10, 1000, "2024-01-01");
        trade("SELL", 4, 1200, "2024-03-01");
        TradeOutcomeEntity altered = tradeOutcomeRepository.findByEmail(EMAIL).getFirst();
        altered.setNetProfit(altered.getNetProfit() + 1);
        tradeOutcomeRepository.save(onFile(altered));
        assertThat(ok(rebuild()).get("status").asString()).isEqualTo("REBUILT");
        JdbcTemplate database = new JdbcTemplate(postgresDataSource);
        database.update("UPDATE portfolio.instruments SET name = 'Infosys Limited' WHERE stock_code = 'INFY'");
        madeAt(database, "2026-12-29 18:30:00");

        // When / Then
        JsonNode onTheDay = corrections("?from=2026-12-30&to=2026-12-30");
        assertThat(onTheDay.size()).isEqualTo(1);
        assertThat(onTheDay.get(0).get("stockName").asString()).isEqualTo("Infosys Limited");
        assertThat(onTheDay.get(0).get("instrumentKind").asString()).isEqualTo("COMPANY_SHARE");
        assertThat(corrections("?from=2026-12-28&to=2026-12-29").size()).isZero();
        assertThat(corrections("?stockCode=TCS&from=2026-12-30&to=2026-12-30").size()).isZero();
        madeAt(database, "2026-12-30 18:30:00");
        assertThat(corrections("?from=2026-12-30&to=2026-12-30").size()).isZero();
        ResponseEntity<String> oneEnd = call(HttpMethod.GET, CORRECTIONS + "?from=2026-12-30", "USER", null);
        assertThat(oneEnd.getStatusCode().value()).isEqualTo(400);
        assertThat(JSON.readTree(oneEnd.getBody()).at("/refusal/reason").asString()).isEqualTo("DAY_MISSING");
    }

    private static void madeAt(JdbcTemplate database, String utc) {
        database.update("UPDATE portfolio.holding_corrections SET created_at = CAST(? AS timestamp) WHERE email = ?", utc, EMAIL);
    }

    @Test
    void rebuild_whenTheReplayAgreesAndNothingChanges_writesNoCorrection() {
        // Given: two buys and a sale the trade path made, so a rebuild finds no difference
        trade("BUY", 10, 1000, "2024-01-01");
        trade("SELL", 4, 1100, "2024-02-01");

        // When
        assertThat(ok(rebuild()).get("status").asString()).isEqualTo("UNCHANGED");

        // Then
        assertThat(corrections().size()).isZero();
    }

    @Test
    void rebuild_whenTheKeyHoldsAFlowlessTrade_refusesAndWritesNoCorrection() {
        // Given
        trade("BUY", 10, 1000, "2024-01-01");
        trade("SELL", 6, 520, "2024-03-01");
        TransactionEntity buy = transactionRepository.findByEmail(EMAIL).stream()
                .filter(row -> row.getTransactionType() == TransactionType.BUY).findFirst().orElseThrow();
        buy.setTradeFlow(null);
        transactionRepository.save(onFile(buy));

        // When
        JsonNode result = ok(rebuild());

        // Then
        assertThat(result.get("status").asString()).isEqualTo("REFUSED_V1_FLOW");
        assertThat(corrections().size()).isZero();
    }

    private void trade(String side, double quantity, double price, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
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

    private ResponseEntity<String> rebuild() {
        Map<String, Object> body = Map.of("stockCode", "INFY", "brokerName", "ZERODHA",
                "accountHolderId", ownHolderId(EMAIL));
        return call(HttpMethod.POST, REBUILD, "SUPER_USER", body);
    }

    private JsonNode corrections() {
        return corrections("");
    }

    private JsonNode corrections(String narrowedTo) {
        ResponseEntity<String> page = call(HttpMethod.GET, CORRECTIONS + narrowedTo, "USER", null);
        assertThat(page.getStatusCode().value()).as(page.getBody()).isEqualTo(200);
        return ok(page).get("content");
    }

    private static JsonNode ok(ResponseEntity<String> response) {
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        return JSON.readTree(response.getBody());
    }

    private ResponseEntity<String> call(HttpMethod method, String path, String role, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(generateToken(EMAIL, role));
        return exchange(URI.create(serverUrl + path), method,
                new HttpEntity<>(body, headers), String.class);
    }
}
