package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import io.restassured.RestAssured;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.sql.Date;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CreationHelper;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A bulk sheet's late rows replay each key once after the whole sheet, not once per row (W-540p): three late rows of one key
 * write one holding correction, and the lots and gains are what recording the same trades one at a time gives.
 */
class BulkHistoryIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private CorporateActionService corporateActionService;

    private static final String UPLOADED = "bulk-history@example.com";
    private static final String BY_HAND = "bulk-history-by-hand@example.com";
    private static final String YEAR = "2024-2025";
    private static final String UPLOAD = "/api/v1/me/portfolio/transactions/uploads?quarter=Q1";
    private static final String CORRECTIONS = "/api/v1/me/portfolio/holding-corrections";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @BeforeEach
    void registerTheTradedIsin() {
        registerIsins("INFY");
    }

    @Test
    void upload_whenThreeLateRowsOfOneKeyLand_replaysOnceAndEqualsRecordingThemByHand() throws IOException {
        // Given — both logins hold the same key: 10 @ 100 (5 Jan 2024), sold 10 @ 200 (1 Jun 2024)
        trade(UPLOADED, "BUY", 10, 100, "2024-01-05");
        trade(UPLOADED, "SELL", 10, 200, "2024-06-01");
        trade(BY_HAND, "BUY", 10, 100, "2024-01-05");
        trade(BY_HAND, "SELL", 10, 200, "2024-06-01");

        // When — the sheet records 3 late buys of the key at once; the other login records them one at a time
        ResponseEntity<String> uploaded = upload(sheet(UPLOADED, "2024-01-01", "2024-01-02", "2024-01-03"));
        assertThat(uploaded.getStatusCode().value()).as(uploaded.getBody()).isEqualTo(200);
        assertThat(uploaded.getBody()).contains("3 recorded");
        trade(BY_HAND, "BUY", 1, 50, "2024-01-01");
        trade(BY_HAND, "BUY", 1, 50, "2024-01-02");
        trade(BY_HAND, "BUY", 1, 50, "2024-01-03");

        // Then — the sheet replayed the key once; the by-hand path once per late trade
        assertThat(corrections(UPLOADED).size()).isEqualTo(1);
        assertThat(corrections(BY_HAND).size()).isEqualTo(3);

        // And — both give the same lots and realised gain: (200−50)×3 + (200−100)×7 = 1150, 3 left at 100
        assertThat(lots(UPLOADED)).isEqualTo(lots(BY_HAND)).containsExactly("3.0@100.0");
        assertThat(realised(UPLOADED)).isEqualTo(realised(BY_HAND)).isEqualTo(1150.0);
    }

    @Test
    void upload_whenALateBuyPrecedesAPerformedSplit_rebuildsAtOnceSoALaterSaleOfTheSplitQuantityIsTaken() throws IOException {
        // Given — 10 bought at 1,000 on 2024-01-01, and a 2:1 split ex 2024-02-01 already performed: 20 held
        trade(UPLOADED, "BUY", 10, 1000, "2024-01-01");
        corporateActionService.performPendingCorporateAction(UPLOADED, performedSplit(), BrokerName.ZERODHA);

        // When — one sheet: a late buy of 5 on 2024-01-15 (before the split, so 10 after it), then a sale of 30 on 2024-03-01
        ResponseEntity<String> uploaded = upload(sheetOf(UPLOADED, new Object[] {"BUY", 5.0, 600.0, "2024-01-15"},
                new Object[] {"SELL", 30.0, 600.0, "2024-03-01"}));

        // Then — (10 + 5) × 2 = 30 held before the sale, so it is taken and nothing is left; before the fix the late lot stayed
        // unsplit until the sheet's end (25 held) and the sale was refused
        assertThat(uploaded.getStatusCode().value()).as(uploaded.getBody()).isEqualTo(200);
        assertThat(lots(UPLOADED)).isEmpty();
    }

    private CorporateActionEntity performedSplit() {
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode("INFY");
        split.setStockName("INFY");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRecordDate(LocalDate.of(2024, 2, 1));
        split.setExDate(LocalDate.of(2024, 2, 1));
        split.setPriority(1);
        split.setRatio("2:1");
        return corporateActionRepository.save(split);
    }

    private ResponseEntity<String> upload(byte[] file) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(UPLOADED));
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", new ByteArrayResource(file) {
            @Override
            public String getFilename() {
                return "transactions.xlsx";
            }
        });
        return client().exchange(URI.create("http://localhost:" + RestAssured.port + UPLOAD), HttpMethod.POST,
                new HttpEntity<>(body, headers), String.class);
    }

    private void trade(String email, String side, double quantity, double price, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("accountHolderId", ownHolderId(email));
        body.put("transactionType", side);
        body.put("price", price);
        body.put("quantity", quantity);
        body.put("transactionDate", date);
        ResponseEntity<String> traded = call(HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", email, body);
        assertThat(traded.getStatusCode().value()).as(traded.getBody()).isEqualTo(200);
    }

    private JsonNode corrections(String email) {
        ResponseEntity<String> page = call(HttpMethod.GET, CORRECTIONS, email, null);
        assertThat(page.getStatusCode().value()).as(page.getBody()).isEqualTo(200);
        return JSON.readTree(page.getBody()).get("content");
    }

    private List<String> lots(String email) {
        return portfolioRepository.findByEmail(email).stream().filter(lot -> lot.getQuantity() != 0)
                .map(lot -> lot.getQuantity() + "@" + lot.getPrice()).sorted().toList();
    }

    private double realised(String email) {
        String path = "/api/v1/me/portfolio/profit-and-loss?financialYear=" + YEAR + "&accountHolderId=" + ownHolderId(email);
        ResponseEntity<String> pnl = call(HttpMethod.GET, path, email, null);
        assertThat(pnl.getStatusCode().value()).as(pnl.getBody()).isEqualTo(200);
        return JSON.readTree(pnl.getBody()).get("realisedProfits").get("gainsByAssetAndSegment")
                .get("EQUITY").get("DELIVERY").get("profit").asDouble();
    }

    private ResponseEntity<String> call(HttpMethod method, String path, String email, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(generateToken(email));
        return client().exchange(URI.create("http://localhost:" + RestAssured.port + path), method,
                new HttpEntity<>(body, headers), String.class);
    }

    /** A client that answers the response itself, so a refusal's body is read rather than thrown. */
    private static RestTemplate client() {
        RestTemplate client = new RestTemplate();
        client.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        return client;
    }

    /** A Q1 sheet in the upload's layout: one late buy of 1 @ 50 per date, all of the login's own holding. */
    private static byte[] sheet(String email, String... dates) throws IOException {
        Object[][] rows = new Object[dates.length][];
        for (int place = 0; place < dates.length; place++) {
            rows[place] = new Object[] {"BUY", 1.0, 50.0, dates[place]};
        }
        return sheetOf(email, rows);
    }

    /** A Q1 sheet in the upload's layout, one row per {side, quantity, price, date}, all of the login's own holding. */
    private static byte[] sheetOf(String email, Object[]... trades) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (Workbook workbook = new XSSFWorkbook()) {
            workbook.createSheet("Q1");
            workbook.createSheet("Q2");
            workbook.createSheet("Q3");
            workbook.createSheet("Q4");
            Sheet sheet = workbook.getSheet("Q1");
            String[] headers = {"EMAIL", "STOCK CODE", "STOCK NAME", "EXCHANGE NAME", "BROKER NAME",
                    "ASSET TYPE", "MATURITY DATE", "PRICE", "QUANTITY", "TRANSACTION TYPE",
                    "TRANSACTION DATE", "BROKER CHARGES", "MISC CHARGES", "COMMENTS"};
            Row header = sheet.createRow(0);
            for (int column = 0; column < headers.length; column++) {
                header.createCell(column).setCellValue(headers[column]);
            }
            CreationHelper helper = workbook.getCreationHelper();
            CellStyle dateStyle = workbook.createCellStyle();
            dateStyle.setDataFormat(helper.createDataFormat().getFormat("yyyy-MM-dd"));
            for (int place = 0; place < trades.length; place++) {
                Object[] trade = trades[place];
                Row row = sheet.createRow(place + 1);
                row.createCell(0).setCellValue(email);
                row.createCell(1).setCellValue("INFY");
                row.createCell(2).setCellValue("Infosys");
                row.createCell(3).setCellValue("NSE");
                row.createCell(4).setCellValue("ZERODHA");
                row.createCell(5).setCellValue("EQUITY");
                row.createCell(6).setCellValue("");
                row.createCell(7).setCellValue((Double) trade[2]);
                row.createCell(8).setCellValue((Double) trade[1]);
                row.createCell(9).setCellValue((String) trade[0]);
                Cell dateCell = row.createCell(10);
                dateCell.setCellValue(Date.valueOf(LocalDate.parse((String) trade[3])));
                dateCell.setCellStyle(dateStyle);
                row.createCell(11).setCellValue(0.0);
                row.createCell(12).setCellValue(0.0);
                row.createCell(13).setCellValue("");
            }
            workbook.write(out);
        }
        return out.toByteArray();
    }
}
