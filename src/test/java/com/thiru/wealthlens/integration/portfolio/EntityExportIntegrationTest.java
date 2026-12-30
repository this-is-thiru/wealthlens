package com.thiru.wealthlens.integration.portfolio;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.export.dto.EntityExportRequest;
import com.thiru.wealthlens.portfolio.export.service.EntityExportService;
import com.thiru.wealthlens.portfolio.holding.dto.AssetResponse;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioQueryService;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioService;
import com.thiru.wealthlens.portfolio.trade.service.TransactionService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.entity.query.FilterOperation;
import com.thiru.wealthlens.shared.entity.query.QueryFilter;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.*;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

public class EntityExportIntegrationTest extends AbstractIntegrationTest {

    private static final String TEST_EMAIL = "entityexport@test.com";

    @Autowired
    private EntityExportService entityExportService;

    @Autowired
    private PortfolioService portfolioService;

    @Autowired
    private PortfolioQueryService portfolioQueryService;

    @Autowired
    private TransactionService transactionService;

    private String baseUrl() {
        return serverUrl;
    }

    @Test
    void export_whenAssets_shouldReturnExcelStream() {
        // GIVEN
        String token = generateToken(TEST_EMAIL);
        String stockCode = "RELIANCE";
        String stockName = "Reliance Industries";

        AssetEntity asset = new AssetEntity();
        asset.setEmail(TEST_EMAIL);
        asset.setAccountHolderId(ownHolderId(TEST_EMAIL));
        asset.setStockCode(stockCode);
        asset.setStockName(stockName);
        asset.setPrice(2500.0);
        asset.setQuantity(10.0);
        asset.setTransactionDate(LocalDate.now());
        asset.setBrokerName(BrokerName.ZERODHA);
        asset.setAssetType(AssetType.EQUITY);
        saveAsset(asset);

        EntityExportRequest request = new EntityExportRequest();
        request.setEntityName("assets");
        request.setSelectedColumns(List.of("stockCode", "stockName", "price", "quantity"));

        // WHEN
        String url = baseUrl() + "/api/v1/me/portfolio/stocks/download";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<EntityExportRequest> entity = new HttpEntity<>(request, headers);

        ResponseEntity<byte[]> response = exchange(URI.create(url), HttpMethod.POST, entity, byte[].class);

        // THEN
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());
        assertThat(response.getBody().length, greaterThan(0));
        String contentType = response.getHeaders().getContentType().toString();
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", contentType);
        String contentDisposition = response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION);
        assertTrue(contentDisposition.contains("attachment"));
    }

    @Test
    void export_whenTransactions_shouldReturnExcelStream() {
        // GIVEN
        String token = generateToken(TEST_EMAIL);
        String stockCode = "TCS";
        String stockName = "Tata Consultancy Services";

        TransactionEntity txn = new TransactionEntity();
        txn.setEmail(TEST_EMAIL);
        txn.setAccountHolderId(ownHolderId(TEST_EMAIL));
        txn.setStockCode(stockCode);
        txn.setStockName(stockName);
        txn.setPrice(3800.0);
        txn.setQuantity(5.0);
        txn.setTransactionType(TransactionType.BUY);
        txn.setTransactionDate(LocalDate.now());
        txn.setBrokerName(BrokerName.ZERODHA);
        saveTransaction(txn);

        EntityExportRequest request = new EntityExportRequest();
        request.setEntityName("transactions");
        request.setSelectedColumns(List.of("stockCode", "stockName", "price", "quantity"));

        // WHEN
        String url = baseUrl() + "/api/v1/me/portfolio/stocks/download";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<EntityExportRequest> entity = new HttpEntity<>(request, headers);

        ResponseEntity<byte[]> response = exchange(URI.create(url), HttpMethod.POST, entity, byte[].class);

        // THEN
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());
        assertThat(response.getBody().length, greaterThan(0));
        String contentType = response.getHeaders().getContentType().toString();
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", contentType);
        String contentDisposition = response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION);
        assertTrue(contentDisposition.contains("attachment"));
    }

    @Test
    void export_whenTransactionsAreFiltered_writesOnlyTheRecordedTradesTheFiltersMatch() throws IOException {
        // Given — only one of the two trades matches the filter.
        saveTransaction(trade("INFY"));
        saveTransaction(trade("TCS"));
        EntityExportRequest request = new EntityExportRequest();
        request.setEntityName("transactions");
        request.setSelectedColumns(List.of("stockCode"));
        request.setQueryFilters(new ArrayList<>(List.of(QueryFilter.builder().filterKey("stock_code")
                .operation(FilterOperation.EQUALS).value("INFY").isDateField(false).build())));
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(TEST_EMAIL));
        headers.setContentType(MediaType.APPLICATION_JSON);

        // When
        ResponseEntity<byte[]> response = exchange(URI.create(baseUrl() + "/api/v1/me/portfolio/stocks/download"),
                HttpMethod.POST, new HttpEntity<>(request, headers), byte[].class);

        // Then — a header row and the one recorded INFY trade
        assertEquals(200, response.getStatusCode().value(), new String(response.getBody(), StandardCharsets.UTF_8));
        try (XSSFWorkbook workbook =
                new XSSFWorkbook(new ByteArrayInputStream(response.getBody()))) {
            Sheet sheet = workbook.getSheetAt(0);
            assertEquals(1, sheet.getLastRowNum());
            assertEquals("INFY", sheet.getRow(1).getCell(0).getStringCellValue());
        }
    }

    private TransactionEntity trade(String stockCode) {
        TransactionEntity trade = new TransactionEntity();
        trade.setEmail(TEST_EMAIL);
        trade.setAccountHolderId(ownHolderId(TEST_EMAIL));
        trade.setStockCode(stockCode);
        trade.setStockName(stockCode);
        trade.setPrice(100.0);
        trade.setQuantity(5.0);
        trade.setTransactionType(TransactionType.BUY);
        trade.setTransactionDate(LocalDate.of(2025, 6, 2));
        trade.setBrokerName(BrokerName.ZERODHA);
        return trade;
    }

    @Test
    void export_whenTemplate_shouldReturnTemplateStream() {
        // GIVEN
        String token = generateToken(TEST_EMAIL);

        EntityExportRequest request = new EntityExportRequest();
        request.setEntityName("transactions-template");
        request.setSelectedColumns(List.of("stockCode", "stockName", "price", "quantity"));

        // WHEN
        String url = baseUrl() + "/api/v1/me/portfolio/stocks/download";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<EntityExportRequest> entity = new HttpEntity<>(request, headers);

        ResponseEntity<byte[]> response = exchange(URI.create(url), HttpMethod.POST, entity, byte[].class);

        // THEN
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());
        assertThat(response.getBody().length, greaterThan(0));
        String contentType = response.getHeaders().getContentType().toString();
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", contentType);
        String contentDisposition = response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION);
        assertTrue(contentDisposition.contains("attachment"));
    }

    @Test
    void export_whenInvalidEntity_shouldThrow400() {
        // GIVEN
        String token = generateToken(TEST_EMAIL);

        EntityExportRequest request = new EntityExportRequest();
        request.setEntityName("invalid-entity");
        request.setSelectedColumns(new ArrayList<>());

        // WHEN
        String url = baseUrl() + "/api/v1/me/portfolio/stocks/download";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<EntityExportRequest> entity = new HttpEntity<>(request, headers);

        ResponseEntity<String> response = exchange(URI.create(url), HttpMethod.POST, entity, String.class);

        // THEN
        assertEquals(400, response.getStatusCode().value());
    }

    @Test
    void export_whenGenerationFails_shouldReturn500() {
        // GIVEN
        String token = generateToken(TEST_EMAIL);

        EntityExportRequest request = new EntityExportRequest();
        request.setEntityName("assets");
        request.setSelectedColumns(new ArrayList<>());
        request.setQueryFilters(List.of(
                QueryFilter.builder().filterKey("stockCode").operation(FilterOperation.EQUALS).value("NON_EXISTENT").build()
        ));

        // WHEN
        String url = baseUrl() + "/api/v1/me/portfolio/stocks/download";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<EntityExportRequest> entity = new HttpEntity<>(request, headers);

        ResponseEntity<String> response = exchange(URI.create(url), HttpMethod.POST, entity, String.class);

        // THEN - with invalid filter that causes processing to fail
        assertTrue(response.getStatusCode().value() == 400 || response.getStatusCode().value() == 500);
    }

    @Test
    void export_whenEmpty_shouldReturnValidStream() {
        // GIVEN
        String token = generateToken(TEST_EMAIL);

        EntityExportRequest request = new EntityExportRequest();
        request.setEntityName("assets");
        request.setSelectedColumns(List.of("stockCode", "stockName", "price", "quantity"));

        // WHEN
        String url = baseUrl() + "/api/v1/me/portfolio/stocks/download";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<EntityExportRequest> entity = new HttpEntity<>(request, headers);

        ResponseEntity<byte[]> response = exchange(URI.create(url), HttpMethod.POST, entity, byte[].class);

        // THEN
        assertEquals(200, response.getStatusCode().value());
        String contentType = response.getHeaders().getContentType().toString();
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", contentType);
        String contentDisposition = response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION);
        assertTrue(contentDisposition.contains("attachment"));
    }

    /** The page narrows the holdings it has read by words and kind, so the file must hold the same rows (W-932). */
    @Test
    void export_whenAssetsAreNarrowedByWordsOrKind_writesOnlyTheHoldingsLeft() throws IOException {
        // Given
        saveAsset(holding("INFY", "Infosys Limited"));
        saveAsset(holding("NIFTYBEES", "Nippon India ETF Nifty 50"));
        saveAsset(holding("TCS", "Tata Consultancy Services Limited"));
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.instruments SET kind = 'EXCHANGE_TRADED_FUND' WHERE stock_code = 'NIFTYBEES'");

        // When / Then
        assertEquals(List.of("INFY", "NIFTYBEES", "TCS"), exportedStocks(null, null));
        assertEquals(List.of("INFY"), exportedStocks("limited  inf", null));
        assertEquals(List.of("NIFTYBEES"), exportedStocks(null, InstrumentKind.EXCHANGE_TRADED_FUND));
        assertEquals(List.of("INFY", "TCS"), exportedStocks("  ", InstrumentKind.COMPANY_SHARE));
        assertEquals(List.of("TCS"), exportedStocks("tcs", InstrumentKind.COMPANY_SHARE));
        assertEquals(List.of(), exportedStocks("infosys", InstrumentKind.EXCHANGE_TRADED_FUND));
        assertEquals(List.of(), exportedStocks("%", null));
    }

    /** A holding's lots can carry different names, and its quantity must not depend on which one the words match (W-932). */
    @Test
    void export_whenOneLotOfAHoldingHasTheWords_writesTheWholeHolding() {
        // Given
        saveAsset(holding("INFY", "Infosys Limited"));
        saveAsset(holding("INFY", "INFY"));

        // When
        List<AssetResponse> holdings = portfolioQueryService.getExportEntities(UserMail.from(TEST_EMAIL), List.of(),
                Optional.of("infosys"), Optional.empty());

        // Then
        assertEquals(1, holdings.size());
        assertThat(holdings.getFirst().getQuantity(), closeTo(20.0, 1e-9));
    }

    private AssetEntity holding(String stockCode, String stockName) {
        AssetEntity lot = new AssetEntity();
        lot.setEmail(TEST_EMAIL);
        lot.setAccountHolderId(ownHolderId(TEST_EMAIL));
        lot.setStockCode(stockCode);
        lot.setStockName(stockName);
        lot.setPrice(100.0);
        lot.setQuantity(10.0);
        lot.setTransactionDate(LocalDate.of(2025, 6, 2));
        lot.setBrokerName(BrokerName.ZERODHA);
        lot.setAssetType(AssetType.EQUITY);
        return lot;
    }

    private List<String> exportedStocks(String search, InstrumentKind kind) throws IOException {
        EntityExportRequest request = new EntityExportRequest();
        request.setEntityName("assets");
        request.setSelectedColumns(List.of("stockCode"));
        request.setSearch(search);
        request.setInstrumentKind(kind);
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(TEST_EMAIL));
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<byte[]> response = exchange(URI.create(baseUrl() + "/api/v1/me/portfolio/stocks/download"),
                HttpMethod.POST, new HttpEntity<>(request, headers), byte[].class);
        assertEquals(200, response.getStatusCode().value(), new String(response.getBody(), StandardCharsets.UTF_8));
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(response.getBody()))) {
            Sheet sheet = workbook.getSheetAt(0);
            return IntStream.rangeClosed(1, sheet.getLastRowNum()).mapToObj(row -> sheet.getRow(row).getCell(0).getStringCellValue())
                    .sorted().toList();
        }
    }
}
