package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import java.net.URI;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Profit and loss per account holder (W-505a, D-1276): a sale folds into its holder's row, and the route answers one holder's.
 *
 * <p>No rate card is stored (the cleanup truncates them), so every trade is priced with no charge: a lot of 10 bought at ₹100 and
 * sold at ₹150 has purchase ₹1,000, sale ₹1,500 and profit ₹500; Ravi's 4 bought at ₹100 and sold at ₹120 have ₹400, ₹480, ₹80.
 * All in the year 2025-2026.
 */
class ProfitAndLossByHolderIntegrationTest extends AbstractIntegrationTest {

    /** The codes these tests trade, so each trade carries an ISIN (W-522). */
    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("INFY");
    }

    private static final String OWNER = "pnl-holders@example.com";
    private static final String YEAR = "2025-2026";
    private static final String TRADE = "/api/v1/me/portfolio/transaction/v2";
    private static final String PNL = "/api/v1/me/portfolio/profit-and-loss?financialYear=" + YEAR;

    private ResponseEntity<String> call(String email, String role, HttpMethod method, String path, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(email, role));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return exchange(URI.create(serverUrl + path), method, new HttpEntity<>(body, headers),
                String.class);
    }

    private static JsonNode json(ResponseEntity<String> response) {
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        return JsonMapper.builder().build().readTree(response.getBody());
    }

    private void trade(String side, String holderId, double quantity, double price, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("accountHolderId", holderId);
        body.put("transactionType", side);
        body.put("price", price);
        body.put("quantity", quantity);
        body.put("transactionDate", date);
        ResponseEntity<String> traded = call(OWNER, "USER", HttpMethod.POST, TRADE, body);
        assertThat(traded.getStatusCode().value()).as(traded.getBody()).isEqualTo(200);
    }

    /** The own holder's 10 and, on {@code ravisHolder}, Ravi's 4, each bought and sold. */
    private void tradeBoth(String ravisHolder) {
        trade("BUY", ownHolderId(OWNER), 10, 100, "2026-01-05");
        trade("SELL", ownHolderId(OWNER), 10, 150, "2026-01-20");
        trade("BUY", ravisHolder, 4, 100, "2026-01-06");
        trade("SELL", ravisHolder, 4, 120, "2026-01-21");
    }

    private static JsonNode delivery(JsonNode pnl) {
        return pnl.get("realisedProfits").get("gainsByAssetAndSegment").get("EQUITY").get("DELIVERY");
    }

    @Test
    void getProfitAndLoss_whenTwoHoldersSell_answersEachHoldersOwnFigures() {
        // Given
        String ravi = holderId(OWNER, "Ravi");
        tradeBoth(ravi);

        // When
        JsonNode own = json(call(OWNER, "USER", HttpMethod.GET, PNL, null));
        JsonNode ravis = json(call(OWNER, "USER", HttpMethod.GET, PNL + "&accountHolderId=" + ravi, null));

        // Then
        assertThat(own.get("accountHolder").asString()).isEqualTo("Self");
        assertMoney(1500.0, delivery(own).get("sellAmount").asDouble());
        assertMoney(500.0, delivery(own).get("profit").asDouble());
        assertThat(ravis.get("accountHolderId").asString()).isEqualTo(ravi);
        assertMoney(480.0, delivery(ravis).get("sellAmount").asDouble());
        assertMoney(80.0, delivery(ravis).get("profit").asDouble());
        assertThat(own.has("outSourcedRealisedProfits")).isFalse();
    }

    /** Own ₹500 and Ravi's ₹80 are ₹580; sold for 1,500 + 480 and bought for 1,000 + 400 (W-728). */
    @Test
    void getEveryHoldersProfitAndLoss_whenTwoHoldersSell_addsTheirFigures() {
        // Given
        tradeBoth(holderId(OWNER, "Ravi"));

        // When
        JsonNode both = json(call(OWNER, "USER", HttpMethod.GET, "/api/v1/me/portfolio/profit-and-loss/every-holder?financialYear=" + YEAR, null));

        // Then
        assertThat(both.get("financialYear").asString()).isEqualTo(YEAR);
        assertThat(both.get("accountHolderId").isNull()).isTrue();
        assertMoney(1980.0, delivery(both).get("sellAmount").asDouble());
        assertMoney(1400.0, delivery(both).get("purchaseAmount").asDouble());
        assertMoney(580.0, delivery(both).get("profit").asDouble());
        assertMoney(580.0, delivery(both).get("monthlyReport").get("JANUARY").get("profit").asDouble());
        assertThat(both.get("costEvidence").get(0).asString()).isEqualTo("COMPLETE");

        // And the stored years are as they were
        assertMoney(500.0, delivery(json(call(OWNER, "USER", HttpMethod.GET, PNL, null))).get("profit").asDouble());
    }

    @Test
    void getProfitAndLossYears_whenOnlyOneHolderSoldInAYear_listsItForThemAndForEveryone() {
        // Given
        String ravi = holderId(OWNER, "Ravi");
        trade("BUY", ownHolderId(OWNER), 5, 100, "2024-05-01");
        trade("SELL", ownHolderId(OWNER), 5, 110, "2024-06-03");
        tradeBoth(ravi);
        String years = "/api/v1/me/portfolio/profit-and-loss/years";

        // When / Then
        assertThat(texts(call(OWNER, "USER", HttpMethod.GET, years, null))).containsExactly("2025-2026", "2024-2025");
        assertThat(texts(call(OWNER, "USER", HttpMethod.GET, years + "?accountHolderId=" + ravi, null))).containsExactly("2025-2026");
        assertThat(texts(call("pnl-nobody@example.com", "USER", HttpMethod.GET, years, null))).isEmpty();
        assertThat(call(OWNER, "USER", HttpMethod.GET, years + "?accountHolderId=no-such-holder", null).getStatusCode().value()).isEqualTo(400);
    }

    private static List<String> texts(ResponseEntity<String> response) {
        return json(response).valueStream().map(JsonNode::asString).toList();
    }
}
