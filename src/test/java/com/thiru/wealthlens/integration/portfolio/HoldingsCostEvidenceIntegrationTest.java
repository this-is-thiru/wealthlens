package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import java.net.URI;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Holdings routes expose per-lot cost and date-bound evidence and price from known-cost lots only (W-598, D-1486). */
class HoldingsCostEvidenceIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "holdings-evidence@example.com";
    private static final String STOCKS = "/api/v1/me/portfolio/stocks";
    private static final String TRADE_V2 = "/api/v1/me/portfolio/transaction/v2";
    private static final String MOVEMENTS = "/api/v1/me/portfolio/movements";
    private static final String METRICS = "/api/v1/me/portfolio/analytics/performance-metrics";
    private static final String SUMMARY = "/api/v1/me/portfolio/analytics/portfolio-summary";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @BeforeEach
    void registerInfyIsin() {
        registerIsins("INFY");
    }

    @Test
    void getAllStocks_whenABoughtLotAndAnUnknownCostOpeningAreHeld_pricesTheKnownLotOnly() {
        // Given — 10 INFY bought at ₹100 on 2024-01-10 and 10 INFY opened at unknown cost on or before 2023-03-31
        recordUnknownCostOpening(10, "2023-04-01", "2023-03-31");
        buy("2024-01-10", 10, 100.0);

        // When
        JsonNode holdings = getStocks();

        // Then — quantity 20, priced from the known-cost lot only: price ₹100.00, totalValue ₹1,000.00
        assertThat(holdings.size()).isEqualTo(1);
        JsonNode holding = holdings.get(0);
        assertThat(holding.get("quantity").asDouble()).isEqualTo(20.0);
        assertThat(holding.get("totalQuantity").asDouble()).isEqualTo(20.0);
        assertMoney(100.0, holding.get("price").asDouble());
        assertMoney(1000.0, holding.get("totalValue").asDouble());

        JsonNode evidence = holding.get("lotEvidence");
        assertThat(evidence.size()).isEqualTo(2);
        assertEvidence(evidence.get(0), "2023-03-31", "UNKNOWN_COST", "ON_OR_BEFORE", 10.0);
        assertEvidence(evidence.get(1), "2024-01-10", "COMPLETE", "EXACT", 10.0);
    }

    @Test
    void getAllStocks_whenOnlyAnUnknownCostOpeningIsHeld_showsNoPrice() {
        // Given — only an unknown-cost opening of 10 INFY on or before 2023-03-31
        recordUnknownCostOpening(10, "2023-04-01", "2023-03-31");

        // When
        JsonNode holdings = getStocks();

        // Then — quantity 10, price and totalValue are null, one lotEvidence entry
        assertThat(holdings.size()).isEqualTo(1);
        JsonNode holding = holdings.get(0);
        assertThat(holding.get("quantity").asDouble()).isEqualTo(10.0);
        assertThat(holding.get("totalQuantity").asDouble()).isEqualTo(10.0);
        assertThat(holding.get("price").isNull()).isTrue();
        assertThat(holding.get("totalValue").isNull()).isTrue();

        JsonNode evidence = holding.get("lotEvidence");
        assertThat(evidence.size()).isEqualTo(1);
        assertEvidence(evidence.get(0), "2023-03-31", "UNKNOWN_COST", "ON_OR_BEFORE", 10.0);
    }

    @Test
    void getAllStocks_whenTwoBoughtLotsAreHeld_pricesAsBefore() {
        // Given — 10 INFY bought at ₹100 on 2024-01-10 and 10 bought at ₹120 on 2024-02-12
        buy("2024-01-10", 10, 100.0);
        buy("2024-02-12", 10, 120.0);

        // When
        JsonNode holdings = getStocks();

        // Then — average price ₹110.00, totalValue ₹2,200.00, two COMPLETE / EXACT entries
        assertThat(holdings.size()).isEqualTo(1);
        JsonNode holding = holdings.get(0);
        assertThat(holding.get("quantity").asDouble()).isEqualTo(20.0);
        assertThat(holding.get("totalQuantity").asDouble()).isEqualTo(20.0);
        assertMoney(110.0, holding.get("price").asDouble());
        assertMoney(2200.0, holding.get("totalValue").asDouble());

        JsonNode evidence = holding.get("lotEvidence");
        assertThat(evidence.size()).isEqualTo(2);
        assertEvidence(evidence.get(0), "2024-01-10", "COMPLETE", "EXACT", 10.0);
        assertEvidence(evidence.get(1), "2024-02-12", "COMPLETE", "EXACT", 10.0);
    }

    @Test
    void stateOpeningCost_whenSomeSharesAreSold_worksTheHoldingAndTheSaleOutAgain() {
        // Given — 10 opened at an unknown cost, 4 of them sold at ₹150 = ₹600
        recordUnknownCostOpening(10, "2023-04-01", "2023-03-31");
        trade("SELL", "2024-02-01", 4, 150.0);
        assertThat(get(METRICS).get("stocksWithoutProfit").get(0).asString()).isEqualTo("INFY");
        String opening = get(MOVEMENTS).get(0).get("id").asString();

        // When — all ten cost ₹1,000
        putCost(opening, Map.of("totalCost", 1000)).expectStatus().isEqualTo(200).expectBody().jsonPath("$.totalCost").isEqualTo(1000.0);

        // Then — ₹100 a share: 6 left cost ₹600, and the 4 sold for ₹600 cost ₹400, a profit of ₹200
        JsonNode holding = getStocks().get(0);
        assertThat(holding.get("quantity").asDouble()).isEqualTo(6.0);
        assertMoney(600.0, holding.get("totalValue").asDouble());
        assertEvidence(holding.get("lotEvidence").get(0), "2023-03-31", "STATED_OPENING", "ON_OR_BEFORE", 6.0);
        JsonNode metrics = get(METRICS);
        assertThat(metrics.get("stocksWithoutProfit").size()).isZero();
        assertThat(metrics.get("winCount").asInt()).isEqualTo(1);
        assertMoney(200.0, metrics.get("averageProfitPerWin").asDouble());
        assertMoney(200.0, get(SUMMARY).get("totalRealizedProfit").asDouble());

        // When — the cost was mistyped: it was ₹1,200, so ₹120 a share and a profit of 600 - 480
        putCost(opening, Map.of("totalCost", 1200)).expectStatus().isEqualTo(200);
        putCost(opening, Map.of("totalCost", 1200)).expectStatus().isEqualTo(200);

        // Then
        assertMoney(120.0, get(SUMMARY).get("totalRealizedProfit").asDouble());
        assertMoney(720.0, getStocks().get(0).get("totalValue").asDouble());
    }

    @Test
    void stateOpeningCost_whenItCannotTakeOne_refusesAndChangesNothing() {
        // Given
        recordUnknownCostOpening(10, "2023-04-01", "2023-03-31");
        String opening = get(MOVEMENTS).get(0).get("id").asString();

        // When / Then
        putCost(opening, Map.of()).expectStatus().isEqualTo(400);
        putCost(opening, Map.of("unitCost", 100, "totalCost", 1000)).expectStatus().isEqualTo(400);
        putCost(opening, Map.of("unitCost", 0)).expectStatus().isEqualTo(400);
        putCost("no-such-entry", Map.of("unitCost", 100)).expectStatus().isEqualTo(400);
        client.put().uri(MOVEMENTS + "/" + opening + "/cost").header("Authorization", "Bearer " + generateToken("another@example.com"))
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("unitCost", 100)).exchange().expectStatus().isEqualTo(400);
        assertThat(getStocks().get(0).get("price").isNull()).isTrue();

        // When — a voided opening takes none
        client.post().uri(MOVEMENTS + "/" + opening + "/void").header("Authorization", "Bearer " + generateToken(OWNER)).exchange()
                .expectStatus().isEqualTo(200);
        putCost(opening, Map.of("unitCost", 100)).expectStatus().isEqualTo(400);
    }

    /** What the stock's page needs: how much of each purchase is left, beside the entry it came from (W-721). */
    @Test
    void getStock_whenSomeSharesAreSold_givesWhatIsLeftOfEachPurchaseWithItsEntry() {
        // Given — 10 opened, 10 bought later, 4 sold: the oldest go first, so 6 and 10 are left
        recordUnknownCostOpening(10, "2023-04-01", "2023-03-31");
        buy("2024-01-10", 10, 100.0);
        trade("SELL", "2024-02-01", 4, 150.0);

        // When
        JsonNode lots = get(STOCKS + "/INFY");

        // Then
        assertThat(lots.size()).isEqualTo(2);
        assertThat(lots.get(0).get("quantity").asDouble()).isEqualTo(6.0);
        assertThat(lots.get(0).get("acquisitions").get(0).get("kind").asString()).isEqualTo("MOVEMENT");
        assertThat(lots.get(1).get("quantity").asDouble()).isEqualTo(10.0);
        assertThat(lots.get(1).get("acquisitions").get(0).get("kind").asString()).isEqualTo("TRADE");
    }

    private ResponseSpec putCost(String id, Map<String, Object> cost) {
        return client.put().uri(MOVEMENTS + "/" + id + "/cost").header("Authorization", "Bearer " + generateToken(OWNER))
                .contentType(MediaType.APPLICATION_JSON).body(cost).exchange();
    }

    private void recordUnknownCostOpening(double quantity, String movementDate, String acquisitionDate) {
        client.post().uri(MOVEMENTS).header("Authorization", "Bearer " + generateToken(OWNER)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.ofEntries( Map.entry("brokerName", "ZERODHA"), Map.entry("assetType", "EQUITY"), Map.entry("stockCode", "INFY"), Map.entry("stockName", "Infosys"), Map.entry("isin", isinFor("INFY")), Map.entry("direction", "CREDIT"), Map.entry("reasonCode", "OPENING_POSITION"), Map.entry("quantity", quantity), Map.entry("movementDate", movementDate), Map.entry("openingSource", "HOLDINGS_STATEMENT"), Map.entry("costUnknown", true), Map.entry("acquisitionDate", acquisitionDate), Map.entry("acquisitionDateBound", "ON_OR_BEFORE"), Map.entry("acquisitionMode", "PURCHASE")))
                .exchange().expectStatus().isEqualTo(201);
    }

    private void buy(String date, double quantity, double price) {
        trade("BUY", date, quantity, price);
    }

    private void trade(String type, String date, double quantity, double price) {
        client.post().uri(TRADE_V2).header("Authorization", "Bearer " + generateToken(OWNER)).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of( "stockCode", "INFY", "stockName", "Infosys", "brokerName", "ZERODHA", "assetType", "EQUITY", "exchangeName", "NSE", "transactionType", type, "transactionDate", date, "quantity", quantity, "price", price, "segment", "DELIVERY"))
                .exchange().expectStatus().isEqualTo(200);
    }

    private JsonNode getStocks() {
        return get(STOCKS);
    }

    private JsonNode get(String path) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(OWNER));
        ResponseEntity<String> response = exchangeSuccessfully(
                URI.create(serverUrl + path),
                HttpMethod.GET, new HttpEntity<>(headers), String.class);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        return JSON.readTree(response.getBody());
    }

    private static void assertEvidence(JsonNode entry, String buyDate, String costEvidence,
                                       String acquisitionDateBound, double quantity) {
        assertThat(entry.get("buyDate").asString()).isEqualTo(buyDate);
        assertThat(entry.get("costEvidence").asString()).isEqualTo(costEvidence);
        assertThat(entry.get("acquisitionDateBound").asString()).isEqualTo(acquisitionDateBound);
        assertThat(entry.get("quantity").asDouble()).isEqualTo(quantity);
    }
}
