package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import java.net.URI;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Holdings routes expose per-lot cost and date-bound evidence and price from known-cost lots only (W-598, D-1486). */
class HoldingsCostEvidenceIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "holdings-evidence@example.com";
    private static final String STOCKS = "/api/v1/me/portfolio/stocks";
    private static final String TRADE_V2 = "/api/v1/me/portfolio/transaction/v2";
    private static final String MOVEMENTS = "/api/v1/me/portfolio/movements";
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

    private void recordUnknownCostOpening(double quantity, String movementDate, String acquisitionDate) {
        given().header("Authorization", "Bearer " + generateToken(OWNER)).contentType(ContentType.JSON)
                .body(Map.ofEntries(
                        Map.entry("brokerName", "ZERODHA"),
                        Map.entry("assetType", "EQUITY"),
                        Map.entry("stockCode", "INFY"),
                        Map.entry("stockName", "Infosys"),
                        Map.entry("isin", isinFor("INFY")),
                        Map.entry("direction", "CREDIT"),
                        Map.entry("reasonCode", "OPENING_POSITION"),
                        Map.entry("quantity", quantity),
                        Map.entry("movementDate", movementDate),
                        Map.entry("openingSource", "HOLDINGS_STATEMENT"),
                        Map.entry("costUnknown", true),
                        Map.entry("acquisitionDate", acquisitionDate),
                        Map.entry("acquisitionDateBound", "ON_OR_BEFORE"),
                        Map.entry("acquisitionMode", "PURCHASE")))
                .post(MOVEMENTS).then().statusCode(201);
    }

    private void buy(String date, double quantity, double price) {
        given().header("Authorization", "Bearer " + generateToken(OWNER)).contentType(ContentType.JSON)
                .body(Map.of(
                        "stockCode", "INFY",
                        "stockName", "Infosys",
                        "brokerName", "ZERODHA",
                        "assetType", "EQUITY",
                        "exchangeName", "NSE",
                        "transactionType", "BUY",
                        "transactionDate", date,
                        "quantity", quantity,
                        "price", price,
                        "segment", "DELIVERY"))
                .post(TRADE_V2).then().statusCode(200);
    }

    private JsonNode getStocks() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(OWNER));
        ResponseEntity<String> response = new RestTemplate().exchange(
                URI.create("http://localhost:" + RestAssured.port + STOCKS),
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
