package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.testsupport.UploadForm;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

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
        putOnFile(List.of(Map.of("kind", "ISIN", "value", INFY_ISIN, "stockCode", "INFY")));
    }

    @Test
    void openingSuggestions_whenTwoSalesHaveNothingBeforeThem_suggestsSumOnDayBeforeAndImportPointsAtRoute() {
        // Given
        setStart("2023-04-01");
        byte[] file = tradebook(
                sell("2023-05-02", 50, 1250, "S1", "S1"),
                sell("2023-06-01", 100, 1300, "S2", "S2"));

        // When
        importFile(file).expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("2 held for your answer at GET /api/v1/me/portfolio/pending-trades").contains("see GET /api/v1/me/portfolio/opening-suggestions"));
        DocumentContext suggestions = readSuggestions();

        // Then
        assertThat(suggestions.<List<Object>>read("$")).hasSize(1);
        assertThat(suggestions.read("$[0].stockCode", String.class)).isEqualTo("INFY");
        assertThat(suggestions.read("$[0].brokerName", String.class)).isEqualTo("ZERODHA");
        assertThat(suggestions.read("$[0].openOn", String.class)).isEqualTo("2023-05-01");
        assertThat(suggestions.read("$[0].atLeast", Double.class)).isEqualTo(150.0);
        assertThat(suggestions.read("$[0].reason", String.class)).isNull();
        assertThat(suggestions.<List<Object>>read("$[0].pendingTradeIds")).hasSize(2);
    }

    @Test
    void openingSuggestions_whenARecordedBuyFallsBetweenHeldSales_suggestsDeepestShortfall() {
        // Given — recorded buy of 30 on 2023-05-20; then sales of 50 on 2023-05-02 and 100 on 2023-06-01 are held
        // Walk: -50 on 2023-05-02, +30 on 2023-05-20 (-20), -100 on 2023-06-01 (-120)
        setStart("2023-04-01");
        importFile(tradebook(buy("2023-05-20", 30, 1280, "B1", "B1"))).expectStatus().isEqualTo(200);
        byte[] sales = tradebook(
                sell("2023-05-02", 50, 1250, "S1", "S1"),
                sell("2023-06-01", 100, 1300, "S2", "S2"));

        // When
        importFile(sales).expectStatus().isEqualTo(200);
        DocumentContext suggestions = readSuggestions();

        // Then
        assertThat(suggestions.<List<Object>>read("$")).hasSize(1);
        assertThat(suggestions.read("$[0].openOn", String.class)).isEqualTo("2023-05-01");
        assertThat(suggestions.read("$[0].atLeast", Double.class)).isEqualTo(120.0);
        assertThat(suggestions.read("$[0].reason", String.class)).isNull();
        assertThat(suggestions.<List<Object>>read("$[0].pendingTradeIds")).hasSize(2);
    }

    @Test
    void openingSuggestions_whenABonusFallsBetweenOpenOnAndLastHeldSale_returnsReasonWithoutQuantity() {
        // Given
        setStart("2023-04-01");
        byte[] file = tradebook(
                sell("2023-05-02", 50, 1250, "S1", "S1"),
                sell("2023-06-01", 100, 1300, "S2", "S2"));
        importFile(file).expectStatus().isEqualTo(200);
        saveBonus("INFY", LocalDate.of(2023, 5, 15));
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.instruments SET name = 'Infosys Limited' WHERE stock_code = 'INFY'");

        // When
        DocumentContext suggestions = readSuggestions();

        // Then
        assertThat(suggestions.<List<Object>>read("$")).hasSize(1);
        assertThat(suggestions.read("$[0].openOn", String.class)).isEqualTo("2023-05-01");
        assertThat(suggestions.read("$[0].atLeast", Double.class)).isNull();
        assertThat(suggestions.read("$[0].reason", String.class))
                .isEqualTo("a corporate action falls between; enter the opening yourself");
        assertThat(suggestions.read("$[0].reasonCode", String.class)).isEqualTo("CORPORATE_ACTION_BETWEEN");
        assertThat(suggestions.<List<String>>read("$[0].eventsBetween[*].type")).containsExactly("BONUS");
        assertThat(suggestions.read("$[0].eventsBetween[0].date", String.class)).isEqualTo("2023-05-15");
        assertThat(suggestions.read("$[0].stockName", String.class)).isEqualTo("Infosys Limited");
        assertThat(suggestions.<List<Object>>read("$[0].pendingTradeIds")).hasSize(2);
    }

    @Test
    void openingSuggestions_whenHeldSaleIsBehindABlockingGap_returnsNoSuggestionAndImportOmitsRoute() {
        // Given — stated periods 2021-04-01..2022-03-31 and 2023-04-01..2024-03-31 leave a blocking gap 2022-04-01..2023-03-31
        setStart("2021-04-01");
        importCoveredFile(tradebook(buy("2021-05-02", 100, 1200, "B1", "B1")), "2021-04-01", "2022-03-31")
                .expectStatus().isEqualTo(200);

        // When
        importCoveredFile(tradebook(sell("2023-05-02", 50, 1300, "S1", "S1")), "2023-04-01", "2024-03-31")
                .expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("1 held for your answer at GET /api/v1/me/portfolio/pending-trades").doesNotContain("opening-suggestions"));
        DocumentContext suggestions = readSuggestions();

        // Then
        assertThat(suggestions.<List<Object>>read("$")).isEmpty();
    }

    @Test
    void openingSuggestions_whenSuggestedOpeningIsPostedThroughMovements_releasesBothHeldSales() {
        // Given
        setStart("2023-04-01");
        byte[] file = tradebook(
                sell("2023-05-02", 50, 1250, "S1", "S1"),
                sell("2023-06-01", 100, 1300, "S2", "S2"));
        importFile(file).expectStatus().isEqualTo(200);
        DocumentContext suggestions = readSuggestions();
        String openOn = suggestions.read("$[0].openOn", String.class);
        double atLeast = suggestions.read("$[0].atLeast", Double.class);
        String holderId = suggestions.read("$[0].accountHolderId", String.class);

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
        client.post().uri("/api/v1/me/portfolio/movements").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON).body(opening).exchange().expectStatus().isEqualTo(201);

        // Then — both held sales are released and no suggestion remains
        List<PendingTradeEntity> stillPending = pendingTradeRepository.findByEmailAndStatusInOrder(
                USER, PendingTradeStatus.PENDING);
        assertThat(stillPending).isEmpty();
        assertThat(readSuggestions().<List<Object>>read("$")).isEmpty();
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
        HttpRequest request = HttpRequest.newBuilder(URI.create(serverUrl
                        + "/api/v1/me/portfolio/broker-import-starts"))
                .header("Authorization", "Bearer " + generateToken(USER))
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build();
        send(request, 200);
    }

    private ResponseSpec importFile(byte[] bytes) {
        return client.post()
                .uri(uri -> uri.path("/api/v1/me/portfolio/transactions/broker-imports").queryParam("brokerName", "ZERODHA").build())
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.MULTIPART_FORM_DATA)
                .body(UploadForm.of("tradebook.xlsx", bytes).parts()).exchange();
    }

    private ResponseSpec importCoveredFile(byte[] bytes, String coversFrom, String coversTo) {
        return client.post()
                .uri(uri -> uri.path("/api/v1/me/portfolio/transactions/broker-imports").queryParam("brokerName", "ZERODHA").build())
                .header("Authorization", "Bearer " + generateToken(USER)).contentType(MediaType.MULTIPART_FORM_DATA)
                .body(UploadForm.of("tradebook.xlsx", bytes).with("coversFrom", coversFrom).with("coversTo", coversTo).parts())
                .exchange();
    }

    private DocumentContext readSuggestions() {
        HttpRequest request = HttpRequest.newBuilder(URI.create(serverUrl
                        + "/api/v1/me/portfolio/opening-suggestions"))
                .header("Authorization", "Bearer " + generateToken(USER)).GET().build();
        return JsonPath.parse(send(request, 200));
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
