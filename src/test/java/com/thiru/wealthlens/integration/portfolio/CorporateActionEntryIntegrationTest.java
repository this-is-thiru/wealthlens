package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A company event entered wrongly is refused with a code and the field, and nothing of it is stored (W-879). */
class CorporateActionEntryIntegrationTest extends AbstractIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void add_whenAFieldOfTheEventIsAtFault_namesItAndStoresNothing() {
        // When / Then
        refused(event("BONUS", Map.of()), "MISSING", "ratio");
        refused(event("BONUS", Map.of("ratio", "1.5:1")), "RATIO_NOT_READ", "ratio");
        refused(event("BONUS", Map.of("ratio", "1:1", "stockCode", " ACME")), "OUTER_SPACE", "stockCode");
        refused(event("BONUS", Map.of("ratio", "1:1", "recordDate", "")), "MISSING", "recordDate");
        refused(event("BONUS", Map.of("ratio", "1:1", "exDate", "")), "MISSING", "exDate");
        refused(event("BONUS", Map.of("ratio", "1:1", "toIsin", "INE000A01029")), "NOT_FOR_THIS_TYPE", "toIsin");
        refused(event("STOCK_SPLIT", Map.of("ratio", "2")), "RATIO_NOT_READ", "ratio");
        refused(event("STOCK_SPLIT", Map.of("ratio", "2:1", "toIsin", " ")), "BLANK", "toIsin");
        refused(event("NAME_OR_SYMBOL_CHANGE", Map.of("toStockName", "New Name")), "MISSING", "toStockCode");
        refused(event("NAME_OR_SYMBOL_CHANGE", Map.of("toStockCode", "NEWCODE")), "MISSING", "toStockName");
        refused(event("ISIN_CHANGE", Map.of()), "MISSING", "toIsin");
        assertThat(corporateActionRepository.count()).isZero();
    }

    @Test
    void add_whenADemergerIsAtFault_namesItsPartAndStoresNothing() {
        // Given
        putOnFile("ONFILE", AssetType.EQUITY);
        Map<String, Object> child = Map.of("stockCode", "CHILD", "stockName", "Child");
        Map<String, Object> noKind = Map.of("stockCode", "CHILD", "stockName", "Child", "isin", "INE000A01029");
        Map<String, Object> anotherKind = Map.of("stockCode", "ONFILE", "stockName", "On File", "instrumentKind", "REIT");

        // When / Then
        refused(event("DEMERGER", Map.of()), "MISSING", "demergerDetail");
        refused(demerger("1:x", "80:20", child), "RATIO_NOT_READ", "demergerDetail.demergerRatio");
        refused(demerger("1:10", "80:20"), "MISSING", "demergerDetail.demergerStocks");
        refused(demerger("1:10", "80:20", child, child), "RATIO_PARTS_DIFFER", "demergerDetail.demergerRatio");
        refused(demerger("1:10", "80:20.01", child), "COST_NOT_WHOLE", "demergerDetail.demergerPriceRatio");
        refused(demerger("1:10", "80:20", noKind), "MISSING", "demergerDetail.demergerStocks.instrumentKind");
        refused(demerger("1:10", "80:20", anotherKind), "KIND_DIFFERS", "demergerDetail.demergerStocks.instrumentKind");
        assertThat(corporateActionRepository.count()).isZero();
    }

    /** The ISIN is checked where every other one is, so it gives that check's code (W-880). */
    @Test
    void add_whenTheNewIsinIsNoIsin_givesItBack() {
        // When
        JsonNode refusal = refusalOf(event("ISIN_CHANGE", Map.of("toIsin", "NOT-AN-ISIN")));

        // Then
        assertThat(refusal.get("reason").asString()).isEqualTo("NOT_AN_ISIN");
        assertThat(refusal.get("identifiers").get(0).asString()).isEqualTo("NOT-AN-ISIN");
    }

    /** An empty string in {@code changes} leaves the field out. */
    private static Map<String, Object> event(String type, Map<String, Object> changes) {
        Map<String, Object> body = new HashMap<>(Map.of("type", type, "stockCode", "ACME", "stockName", "Acme", "recordDate", "2024-06-03",
                "exDate", "2024-06-03"));
        body.putAll(changes);
        body.values().removeIf(""::equals);
        return body;
    }

    @SafeVarargs
    private static Map<String, Object> demerger(String ratio, String priceRatio, Map<String, Object>... stocks) {
        return event("DEMERGER", Map.of("demergerDetail", Map.of("demergerRatio", ratio, "demergerPriceRatio", priceRatio,
                "demergerStocks", new ArrayList<>(List.of(stocks)))));
    }

    private void refused(Map<String, Object> body, String reason, String field) {
        JsonNode refusal = refusalOf(body);
        assertThat(refusal.get("reason").asString()).as("%s", body).isEqualTo(reason);
        assertThat(refusal.get("field").asString()).as("%s", body).isEqualTo(field);
    }

    private JsonNode refusalOf(Map<String, Object> body) {
        byte[] answer = client.post().uri("/api/v1/admin/corporate-actions")
                .header("Authorization", "Bearer " + generateToken("ca-entry-admin@example.com", "SUPER_USER"))
                .contentType(MediaType.APPLICATION_JSON).body(body).exchange().expectStatus().isEqualTo(400)
                .expectBody().returnResult().getResponseBody();
        return JSON.readTree(answer).get("refusal");
    }
}
