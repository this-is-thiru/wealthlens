package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import io.restassured.RestAssured;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The upload form and its column list (W-372, D-1169): both name exactly the columns the upload reads, so a person filling the
 * form can give every one of them and nothing the upload ignores.
 */
class TemplateIntegrationTest extends AbstractIntegrationTest {

    // Copied by hand from AssetRequestParser's column map, in its order.
    private static final List<String> UPLOAD_COLUMNS = List.of("STOCK CODE", "STOCK NAME", "EXCHANGE NAME", "BROKER NAME",
            "ACCOUNT HOLDER", "SEGMENT", "ACCOUNT TYPE", "ASSET TYPE", "MATURITY DATE", "PRICE", "QUANTITY", "TRANSACTION TYPE",
            "TRANSACTION DATE", "BROKER CHARGES", "MISC CHARGES", "ORDER ID", "ORDER EXECUTION TIME", "TIME ZONE", "COMMENTS");

    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    @Test
    void getTemplate_whenAnyoneAsks_answersAnXlsxWhoseHeadingsAreTheUploadColumns() throws Exception {
        // Given — no token: the route is public

        // When
        HttpResponse<byte[]> response = get("/api/v1/public/templates");

        // Then
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).contains(XLSX);
        assertThat(response.headers().firstValue("Content-Disposition"))
                .contains("attachment; filename=transactions-template.xlsx");
        assertThat(headings(response.body())).isEqualTo(UPLOAD_COLUMNS);
    }

    @Test
    void getTemplateFields_whenAnyoneAsks_answersTheUploadColumns() throws Exception {
        // Given — no token: the route is public

        // When
        HttpResponse<byte[]> response = get("/api/v1/public/templates/fields");

        // Then
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(JsonMapper.builder().build().readValue(response.body(), new TypeReference<List<String>>() { })).isEqualTo(UPLOAD_COLUMNS);
    }

    @Test
    void sampleLabelRoutes_whenAsked_areNotServed() throws Exception {
        // Given — the shipping-label sample belonged to no WealthLens feature

        // When
        int generate = get("/api/v1/public/templates/generate-label").statusCode();
        int download = get("/api/v1/public/templates/download-label").statusCode();

        // Then
        assertThat(generate).isEqualTo(404);
        assertThat(download).isEqualTo(404);
    }

    // RestAssured's bodiless GET fails inside its HTTP builder here, so the JDK client asks (as TimeZoneIntegrationTest does).
    private static HttpResponse<byte[]> get(String path) throws IOException, InterruptedException {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create(RestAssured.baseURI + ":" + RestAssured.port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
    }

    private static List<String> headings(byte[] workbook) throws IOException {
        try (XSSFWorkbook book = new XSSFWorkbook(new ByteArrayInputStream(workbook))) {
            Row header = book.getSheetAt(0).getRow(0);
            List<String> headings = new ArrayList<>();
            for (Cell cell : header) {
                headings.add(cell.getStringCellValue());
            }
            return headings;
        }
    }
}
