package com.thiru.wealthlens.integration;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.service.EntityExportService;
import com.thiru.wealthlens.portfolio.service.PortfolioService;
import com.thiru.wealthlens.portfolio.service.TransactionService;
import com.thiru.wealthlens.shared.dto.EntityExportRequest;
import com.thiru.wealthlens.shared.entity.query.QueryFilter;
import java.io.IOException;
import java.net.URI;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.*;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;

public class EntityExportIntegrationTest extends AbstractIntegrationTest {

    private static final String TEST_EMAIL = "entityexport@test.com";

    @Autowired
    private EntityExportService entityExportService;

    @Autowired
    private PortfolioService portfolioService;

    @Autowired
    private TransactionService transactionService;

    private RestTemplate createRestTemplate() {
        RestTemplate rt = new RestTemplate();
        rt.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) throws IOException {
                return false;
            }
        });
        return rt;
    }

    private String baseUrl() {
        return "http://localhost:" + io.restassured.RestAssured.port;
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
        asset.setBrokerName(com.thiru.wealthlens.portfolio.dto.enums.BrokerName.ZERODHA);
        asset.setAssetType(com.thiru.wealthlens.portfolio.dto.enums.AssetType.EQUITY);
        portfolioRepository.save(asset);

        EntityExportRequest request = new EntityExportRequest();
        request.setEntityName("assets");
        request.setSelectedColumns(List.of("stockCode", "stockName", "price", "quantity"));

        // WHEN
        String url = baseUrl() + "/api/v1/me/portfolio/stocks/download";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<EntityExportRequest> entity = new HttpEntity<>(request, headers);

        RestTemplate rt = createRestTemplate();
        ResponseEntity<byte[]> response = rt.exchange(URI.create(url), HttpMethod.POST, entity, byte[].class);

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
        txn.setTransactionType(com.thiru.wealthlens.portfolio.dto.enums.TransactionType.BUY);
        txn.setTransactionDate(LocalDate.now());
        txn.setBrokerName(com.thiru.wealthlens.portfolio.dto.enums.BrokerName.ZERODHA);
        transactionRepository.save(txn);

        EntityExportRequest request = new EntityExportRequest();
        request.setEntityName("transactions");
        request.setSelectedColumns(List.of("stockCode", "stockName", "price", "quantity"));

        // WHEN
        String url = baseUrl() + "/api/v1/me/portfolio/stocks/download";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<EntityExportRequest> entity = new HttpEntity<>(request, headers);

        RestTemplate rt = createRestTemplate();
        ResponseEntity<byte[]> response = rt.exchange(URI.create(url), HttpMethod.POST, entity, byte[].class);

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
        // Given — two recorded trades and a held one (W-386d: the export ignored the filters and wrote held trades too)
        transactionRepository.save(trade("INFY", com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus.PROCESSED));
        transactionRepository.save(trade("TCS", com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus.PROCESSED));
        transactionRepository.save(trade("INFY", com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus.TEMPORARY));
        EntityExportRequest request = new EntityExportRequest();
        request.setEntityName("transactions");
        request.setSelectedColumns(List.of("stockCode"));
        request.setQueryFilters(new ArrayList<>(List.of(QueryFilter.builder().filterKey("stock_code")
                .operation(QueryFilter.FilterOperation.EQUALS).value("INFY").isDateField(false).build())));
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(TEST_EMAIL));
        headers.setContentType(MediaType.APPLICATION_JSON);

        // When
        ResponseEntity<byte[]> response = createRestTemplate().exchange(URI.create(baseUrl() + "/api/v1/me/portfolio/stocks/download"),
                HttpMethod.POST, new HttpEntity<>(request, headers), byte[].class);

        // Then — a header row and the one recorded INFY trade
        assertEquals(200, response.getStatusCode().value(), new String(response.getBody(), java.nio.charset.StandardCharsets.UTF_8));
        try (org.apache.poi.xssf.usermodel.XSSFWorkbook workbook =
                new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(response.getBody()))) {
            org.apache.poi.ss.usermodel.Sheet sheet = workbook.getSheetAt(0);
            assertEquals(1, sheet.getLastRowNum());
            assertEquals("INFY", sheet.getRow(1).getCell(0).getStringCellValue());
        }
    }

    private TransactionEntity trade(String stockCode, com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus status) {
        TransactionEntity trade = new TransactionEntity();
        trade.setEmail(TEST_EMAIL);
        trade.setAccountHolderId(ownHolderId(TEST_EMAIL));
        trade.setStockCode(stockCode);
        trade.setStockName(stockCode);
        trade.setPrice(100.0);
        trade.setQuantity(5.0);
        trade.setTransactionType(com.thiru.wealthlens.portfolio.dto.enums.TransactionType.BUY);
        trade.setTransactionDate(LocalDate.of(2025, 6, 2));
        trade.setBrokerName(com.thiru.wealthlens.portfolio.dto.enums.BrokerName.ZERODHA);
        trade.setStatus(status);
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

        RestTemplate rt = createRestTemplate();
        ResponseEntity<byte[]> response = rt.exchange(URI.create(url), HttpMethod.POST, entity, byte[].class);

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

        RestTemplate rt = createRestTemplate();
        ResponseEntity<String> response = rt.exchange(URI.create(url), HttpMethod.POST, entity, String.class);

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
                QueryFilter.builder().filterKey("stockCode").operation(QueryFilter.FilterOperation.EQUALS).value("NON_EXISTENT").build()
        ));

        // WHEN
        String url = baseUrl() + "/api/v1/me/portfolio/stocks/download";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<EntityExportRequest> entity = new HttpEntity<>(request, headers);

        RestTemplate rt = createRestTemplate();
        ResponseEntity<String> response = rt.exchange(URI.create(url), HttpMethod.POST, entity, String.class);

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

        RestTemplate rt = createRestTemplate();
        ResponseEntity<byte[]> response = rt.exchange(URI.create(url), HttpMethod.POST, entity, byte[].class);

        // THEN
        assertEquals(200, response.getStatusCode().value());
        String contentType = response.getHeaders().getContentType().toString();
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", contentType);
        String contentDisposition = response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION);
        assertTrue(contentDisposition.contains("attachment"));
    }
}
