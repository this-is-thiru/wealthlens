package com.thiru.wealthlens.integration;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.repository.PendingTradeRepository;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.ValidatableResponse;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** W-586g g2 (D-1471): read-only opening suggestions from held EXCEEDS_HOLDING sales, confirmed only by posting an opening. */
class OpeningSuggestionsIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "opening-suggestions@example.com";
    private static final String ADMIN = "opening-suggestions-admin@example.com";
    private static final String INFY_ISIN = "INE009A01021";
    private static final String[] HEADER = {"Symbol", "ISIN", "Trade Date", "Exchange", "Segment", "Series", "Trade Type", "Auction",
        "Quantity", "Price", "Trade ID", "Order ID", "Order Execution Time"};

    @Autowired
    private CorporateActionRepository corporateActionRepository;

    @Autowired
    private PendingTradeRepository pendingTradeRepository;

    @BeforeEach
    void registerInfy() {
        given().header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(ContentType.JSON)
                .body(Map.of("aliases", List.of(Map.of("kind", "ISIN", "value", INFY_ISIN, "stockCode", "INFY"))))
                .post("/api/v1/admin/portfolio/instrument-aliases").then().statusCode(200);
    }

    @Test
    void openingSuggestions_whenTwoSalesHaveNothingBeforeThem_suggestsSumOnDayBeforeAndImportPointsAtRoute() {
        // Given
        setStart("2023-04-01");
        byte[] file = tradebook(
                sell("2023-05-02", 50, 1250, "S1", "S1"),
                sell("2023-06-01", 100, 1300, "S2", "S2"));

        // When
        importFile(file).statusCode(200)
                .body(containsString("2 held for your answer at GET /api/v1/me/portfolio/pending-trades"))
                .body(containsString("see GET /api/v1/me/portfolio/opening-suggestions"));
        JsonPath suggestions = readSuggestions();

        // Then
        assertThat(suggestions.getList("$")).hasSize(1);
        assertThat(suggestions.getString("[0].stockCode")).isEqualTo("INFY");
        assertThat(suggestions.getString("[0].brokerName")).isEqualTo("ZERODHA");
        assertThat(suggestions.getString("[0].openOn")).isEqualTo("2023-05-01");
        assertThat(suggestions.getDouble("[0].atLeast")).isEqualTo(150.0);
        assertThat(suggestions.getString("[0].reason")).isNull();
        assertThat(suggestions.getList("[0].pendingTradeIds")).hasSize(2);
    }

    @Test
    void openingSuggestions_whenARecordedBuyFallsBetweenHeldSales_suggestsDeepestShortfall() {
        // Given — recorded buy of 30 on 2023-05-20; then sales of 50 on 2023-05-02 and 100 on 2023-06-01 are held
        // Walk: -50 on 2023-05-02, +30 on 2023-05-20 (-20), -100 on 2023-06-01 (-120)
        setStart("2023-04-01");
        importFile(tradebook(buy("2023-05-20", 30, 1280, "B1", "B1"))).statusCode(200);
        byte[] sales = tradebook(
                sell("2023-05-02", 50, 1250, "S1", "S1"),
                sell("2023-06-01", 100, 1300, "S2", "S2"));

        // When
        importFile(sales).statusCode(200);
        JsonPath suggestions = readSuggestions();

        // Then
        assertThat(suggestions.getList("$")).hasSize(1);
        assertThat(suggestions.getString("[0].openOn")).isEqualTo("2023-05-01");
        assertThat(suggestions.getDouble("[0].atLeast")).isEqualTo(120.0);
        assertThat(suggestions.getString("[0].reason")).isNull();
        assertThat(suggestions.getList("[0].pendingTradeIds")).hasSize(2);
    }

    @Test
    void openingSuggestions_whenABonusFallsBetweenOpenOnAndLastHeldSale_returnsReasonWithoutQuantity() {
        // Given
        setStart("2023-04-01");
        byte[] file = tradebook(
                sell("2023-05-02", 50, 1250, "S1", "S1"),
                sell("2023-06-01", 100, 1300, "S2", "S2"));
        importFile(file).statusCode(200);
        saveBonus("INFY", LocalDate.of(2023, 5, 15));

        // When
        JsonPath suggestions = readSuggestions();

        // Then
        assertThat(suggestions.getList("$")).hasSize(1);
        assertThat(suggestions.getString("[0].openOn")).isEqualTo("2023-05-01");
        assertThat(suggestions.getObject("[0].atLeast", Double.class)).isNull();
        assertThat(suggestions.getString("[0].reason"))
                .isEqualTo("a corporate action falls between; enter the opening yourself");
        assertThat(suggestions.getList("[0].pendingTradeIds")).hasSize(2);
    }

    @Test
    void openingSuggestions_whenHeldSaleIsBehindABlockingGap_returnsNoSuggestionAndImportOmitsRoute() {
        // Given — stated periods 2021-04-01..2022-03-31 and 2023-04-01..2024-03-31 leave a blocking gap 2022-04-01..2023-03-31
        setStart("2021-04-01");
        importCoveredFile(tradebook(buy("2021-05-02", 100, 1200, "B1", "B1")), "2021-04-01", "2022-03-31")
                .statusCode(200);

        // When
        importCoveredFile(tradebook(sell("2023-05-02", 50, 1300, "S1", "S1")), "2023-04-01", "2024-03-31")
                .statusCode(200)
                .body(containsString("1 held for your answer at GET /api/v1/me/portfolio/pending-trades"))
                .body(not(containsString("opening-suggestions")));
        JsonPath suggestions = readSuggestions();

        // Then
        assertThat(suggestions.getList("$")).isEmpty();
    }

    @Test
    void openingSuggestions_whenSuggestedOpeningIsPostedThroughMovements_releasesBothHeldSales() {
        // Given
        setStart("2023-04-01");
        byte[] file = tradebook(
                sell("2023-05-02", 50, 1250, "S1", "S1"),
                sell("2023-06-01", 100, 1300, "S2", "S2"));
        importFile(file).statusCode(200);
        JsonPath suggestions = readSuggestions();
        String openOn = suggestions.getString("[0].openOn");
        double atLeast = suggestions.getDouble("[0].atLeast");
        String holderId = suggestions.getString("[0].accountHolderId");

        // When — confirm by posting an ordinary opening through /movements
        Map<String, Object> opening = new HashMap<>();
        opening.put("accountHolderId", holderId);
        opening.put("brokerName", "ZERODHA");
        opening.put("assetType", "EQUITY");
        opening.put("stockCode", "INFY");
        opening.put("stockName", "INFY");
        opening.put("isin", INFY_ISIN);
        opening.put("direction", "CREDIT");
        opening.put("reasonCode", "OPENING_POSITION");
        opening.put("quantity", atLeast);
        opening.put("movementDate", openOn);
        opening.put("unitCost", 1000.0);
        opening.put("acquisitionDate", "2022-01-01");
        opening.put("acquisitionDateBound", "ON_OR_BEFORE");
        opening.put("acquisitionMode", "PURCHASE");
        opening.put("openingSource", "HAND");
        given().header("Authorization", "Bearer " + generateToken(USER)).contentType(ContentType.JSON)
                .body(opening)
                .post("/api/v1/me/portfolio/movements").then().statusCode(201);

        // Then — both held sales are released and no suggestion remains
        List<PendingTradeEntity> stillPending = pendingTradeRepository.findByEmailAndStatusInOrder(
                USER, PendingTradeStatus.PENDING);
        assertThat(stillPending).isEmpty();
        assertThat(readSuggestions().getList("$")).isEmpty();
    }

    private void saveBonus(String stockCode, LocalDate exDate) {
        CorporateActionEntity bonus = new CorporateActionEntity();
        bonus.setStockCode(stockCode);
        bonus.setStockName(stockCode);
        bonus.setType(CorporateActionType.BONUS);
        bonus.setAssetType(AssetType.EQUITY);
        bonus.setExDate(exDate);
        bonus.setRecordDate(exDate);
        bonus.setAllotmentDate(exDate);
        bonus.setRatio("1:1");
        bonus.setPriority(1);
        corporateActionRepository.save(bonus);
    }

    private void setStart(String date) {
        String body = "{\"brokerName\":\"ZERODHA\",\"startsOn\":\"" + date + "\"}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(RestAssured.baseURI + ":" + RestAssured.port
                        + "/api/v1/me/portfolio/broker-import-starts"))
                .header("Authorization", "Bearer " + generateToken(USER))
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build();
        send(request, 200);
    }

    private ValidatableResponse importFile(byte[] bytes) {
        return given().header("Authorization", "Bearer " + generateToken(USER))
                .multiPart("file", "tradebook.xlsx", bytes)
                .queryParam("brokerName", "ZERODHA")
                .post("/api/v1/me/portfolio/transactions/broker-imports").then();
    }

    private ValidatableResponse importCoveredFile(byte[] bytes, String coversFrom, String coversTo) {
        return given().header("Authorization", "Bearer " + generateToken(USER))
                .multiPart("file", "tradebook.xlsx", bytes)
                .multiPart("coversFrom", coversFrom)
                .multiPart("coversTo", coversTo)
                .queryParam("brokerName", "ZERODHA")
                .post("/api/v1/me/portfolio/transactions/broker-imports").then();
    }

    private JsonPath readSuggestions() {
        HttpRequest request = HttpRequest.newBuilder(URI.create(RestAssured.baseURI + ":" + RestAssured.port
                        + "/api/v1/me/portfolio/opening-suggestions"))
                .header("Authorization", "Bearer " + generateToken(USER)).GET().build();
        return new JsonPath(send(request, 200));
    }

    private static String send(HttpRequest request, int expectedStatus) {
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as(response.body()).isEqualTo(expectedStatus);
            return response.body();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static Object[] buy(String date, double qty, double price, String tradeId, String orderId) {
        return new Object[]{"INFY", INFY_ISIN, date, "NSE", "EQ", "EQ", "buy", false, qty, price, tradeId, orderId,
            date + "T10:00:00"};
    }

    private static Object[] sell(String date, double qty, double price, String tradeId, String orderId) {
        return new Object[]{"INFY", INFY_ISIN, date, "NSE", "EQ", "EQ", "sell", false, qty, price, tradeId, orderId,
            date + "T10:00:00"};
    }

    private static byte[] tradebook(Object[]... rows) {
        try (Workbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet("Trades");
            Row header = sheet.createRow(14);
            for (int col = 0; col < HEADER.length; col++) {
                header.createCell(col).setCellValue(HEADER[col]);
            }
            for (int r = 0; r < rows.length; r++) {
                Row row = sheet.createRow(15 + r);
                for (int col = 0; col < rows[r].length; col++) {
                    Object value = rows[r][col];
                    if (value instanceof Number number) {
                        row.createCell(col).setCellValue(number.doubleValue());
                    } else if (value instanceof Boolean flag) {
                        row.createCell(col).setCellValue(flag);
                    } else if (value != null) {
                        row.createCell(col).setCellValue(value.toString());
                    }
                }
            }
            book.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
