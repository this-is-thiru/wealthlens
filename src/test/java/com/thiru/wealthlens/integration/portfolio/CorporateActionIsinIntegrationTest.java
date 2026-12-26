package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionPerformDto;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

/**
 * Corporate actions that issue a new ISIN move the instrument registry's dated ISINs atomically (W-523, D-1298):
 * closing the old ISIN at exDate - 1, opening toIsin from exDate, and registering a demerged company's ISIN with the demerger.
 */
class CorporateActionIsinIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "ca-isin-admin@example.com";
    private static final String USER = "ca-isin-user@example.com";

    @Autowired
    private InstrumentService instrumentService;

    @Autowired
    private InstrumentAliasService instrumentAliasService;

    @Autowired
    private CorporateActionService corporateActionService;

    @Test
    void addCorporateAction_whenSplitNamesToIsin_closesOldIsinAndOpensNewFromExDate() {
        // Given — ACME has an open ISIN INE000A01011
        registerIsin("ACME", "INE000A01011");
        Map<String, Object> split = action("ACME", "Acme Ltd", "STOCK_SPLIT", "2024-06-01", "2024-06-01");
        split.put("ratio", "2:1");
        split.put("toIsin", "INE000A01029");

        // When
        postAction(split).expectStatus().isEqualTo(200);
        buyV2("ACME", 5, 100, "2024-06-01");

        // Then — old ISIN holds through 2024-05-31, new ISIN from 2024-06-01, and a buy on 2024-06-01 (recorded once the split
        // is applied first, W-540d3c) carries the new ISIN
        assertThat(instrumentAliasService.isinOn("ACME", LocalDate.of(2024, 5, 31))).contains("INE000A01011");
        assertThat(instrumentAliasService.isinOn("ACME", LocalDate.of(2024, 6, 1))).contains("INE000A01029");
        var bought = portfolioRepository.findAll().stream()
                .filter(lot -> "ACME".equals(lot.getStockCode())).findFirst().orElseThrow();
        assertThat(bought.getIsin()).isEqualTo("INE000A01029");
    }

    @Test
    void addCorporateAction_whenDemergerNamesChildAndParentIsins_registersChildAndMovesParentAndAllotsCleanly() {
        // Given — PARENT bought before the demerger under its old ISIN; CHILD is NOT manually registered
        registerIsin("PARENT", "INE000P01011");
        buyV2("PARENT", 10, 500, "2024-04-01");

        Map<String, Object> childStock = new HashMap<>();
        childStock.put("stockCode", "CHILD");
        childStock.put("stockName", "Child Ltd");
        childStock.put("isin", "INE000C01011");
        childStock.put("instrumentKind", "COMPANY_SHARE");

        Map<String, Object> demergerDetail = new HashMap<>();
        demergerDetail.put("demergerRatio", "1:1");
        demergerDetail.put("demergerPriceRatio", "80:20");
        demergerDetail.put("mainStockCode", "PARENT");
        demergerDetail.put("mainStockName", "Parent Ltd");
        demergerDetail.put("demergerStocks", List.of(childStock));

        Map<String, Object> demerger = action("PARENT", "Parent Ltd", "DEMERGER", "2024-06-01", "2024-06-01");
        demerger.put("allotmentDate", "2024-06-05");
        demerger.put("toIsin", "INE000P01029");
        demerger.put("demergerDetail", demergerDetail);

        // When — record the demerger, then perform it for the user
        postAction(demerger).expectStatus().isEqualTo(200);
        corporateActionService.performPendingCorporateActions(USER, new CorporateActionPerformDto("APRIL", 2024, BrokerName.ZERODHA), false);

        // Then — parent ISIN moved at exDate, child ISIN registered from allotmentDate, and child lot allotted with INE000C01011
        assertThat(instrumentAliasService.isinOn("PARENT", LocalDate.of(2024, 5, 31))).contains("INE000P01011");
        assertThat(instrumentAliasService.isinOn("PARENT", LocalDate.of(2024, 6, 1))).contains("INE000P01029");
        assertThat(instrumentAliasService.isinOn("CHILD", LocalDate.of(2024, 6, 4))).isEmpty();
        assertThat(instrumentAliasService.isinOn("CHILD", LocalDate.of(2024, 6, 5))).contains("INE000C01011");
        AssetEntity childLot = portfolioRepository.findAll().stream()
                .filter(lot -> "CHILD".equals(lot.getStockCode())).findFirst().orElseThrow();
        assertThat(childLot.getIsin()).isEqualTo("INE000C01011");
    }

    @Test
    void addCorporateAction_whenIsinChange_movesRegistryDoesNotHoldTradesAndRefusesPerform() {
        // Given
        registerIsin("DELTA", "INE000D01011");
        Map<String, Object> change = action("DELTA", "Delta Ltd", "ISIN_CHANGE", "2024-06-01", "2024-06-01");
        change.put("toIsin", "INE000D01029");

        // When
        postAction(change).expectStatus().isEqualTo(200);
        String id = corporateActionRepository.findByType(CorporateActionType.ISIN_CHANGE).getFirst().getId();
        buyV2("DELTA", 2, 100, "2024-06-02");

        // Then — registry moved, trade processed immediately under new ISIN, and admin perform refused as recorded-not-performed
        assertThat(instrumentAliasService.isinOn("DELTA", LocalDate.of(2024, 5, 31))).contains("INE000D01011");
        assertThat(instrumentAliasService.isinOn("DELTA", LocalDate.of(2024, 6, 1))).contains("INE000D01029");
        TransactionEntity bought = transactionRepository.findAll().stream()
                .filter(txn -> "DELTA".equals(txn.getStockCode())).findFirst().orElseThrow();
        assertThat(bought.getIsin()).isEqualTo("INE000D01029");
        HttpResponse<String> perform = putPerform(id);
        assertThat(perform.statusCode()).isEqualTo(400);
        assertThat(perform.body()).contains("recorded, not performed");
    }

    /** A demerger that brings a new stock says what it is (W-783); one on file already needs no kind, and may not be given another. */
    @Test
    void addCorporateAction_whenADemergedStocksKindIsMissingOrDiffers_refusesAndRecordsNothing() {
        // Given
        registerIsin("PARENT", "INE000P01011");
        registerIsin("ONFILE", "INE000F01011");

        // When / Then
        postAction(demergerOf(Map.of("stockCode", "CHILD", "stockName", "Child Ltd", "isin", "INE000C01011"))).expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("CHILD is not on file")
                        .contains("instrumentKind"));
        postAction(demergerOf(Map.of("stockCode", "ONFILE", "stockName", "On File Ltd", "instrumentKind", "REIT"))).expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("on file as COMPANY_SHARE, not REIT"));
        assertThat(corporateActionRepository.findAll()).isEmpty();
        postAction(demergerOf(Map.of("stockCode", "ONFILE", "stockName", "On File Ltd"))).expectStatus().isEqualTo(200);
        Map<String, Object> second = demergerOf(Map.of("stockCode", "CHILD", "stockName", "Child Ltd", "isin", "INE000C01011",
                "instrumentKind", "INVIT"));
        second.putAll(Map.of("recordDate", "2024-07-01", "exDate", "2024-07-01", "allotmentDate", "2024-07-05"));
        postAction(second).expectStatus().isEqualTo(200);
        assertThat(instrumentService.kindOf("CHILD")).contains(InstrumentKind.INVIT);
        assertThat(instrumentAliasService.isinOn("CHILD", LocalDate.of(2024, 7, 5))).contains("INE000C01011");
        assertThat(instrumentAliasService.isinOn("CHILD", LocalDate.of(2024, 7, 4))).isEmpty();
    }

    private static Map<String, Object> demergerOf(Map<String, Object> stock) {
        Map<String, Object> demerger = action("PARENT", "Parent Ltd", "DEMERGER", "2024-06-01", "2024-06-01");
        demerger.put("allotmentDate", "2024-06-05");
        demerger.put("demergerDetail", Map.of("demergerRatio", "1:1", "demergerPriceRatio", "80:20", "mainStockCode", "PARENT",
                "mainStockName", "Parent Ltd", "demergerStocks", List.of(stock)));
        return demerger;
    }

    @Test
    void performCorporateAction_whenRenameNamesToIsin_movesCodeAndIsinTogether() {
        // Given
        registerIsin("OLDCO", "INE000R01011");
        Map<String, Object> rename = action("OLDCO", "Old Co", "NAME_OR_SYMBOL_CHANGE", "2024-06-01", "2024-06-01");
        rename.put("toStockCode", "NEWCO");
        rename.put("toStockName", "New Co");
        rename.put("toIsin", "INE000R01029");
        postAction(rename).expectStatus().isEqualTo(200);
        String id = corporateActionRepository.findByType(CorporateActionType.NAME_OR_SYMBOL_CHANGE).getFirst().getId();

        // When — perform (twice to verify idempotency)
        assertThat(putPerform(id).statusCode()).isEqualTo(200);
        assertThat(putPerform(id).statusCode()).isEqualTo(200);

        // Then
        assertThat(instrumentAliasService.isinOn("NEWCO", LocalDate.of(2024, 5, 31))).contains("INE000R01011");
        assertThat(instrumentAliasService.isinOn("NEWCO", LocalDate.of(2024, 6, 1))).contains("INE000R01029");
    }

    @Test
    void addCorporateAction_whenToIsinDisallowedOrClashesWithAnotherCode_refusesAndRollsBackAction() {
        // Given
        registerIsin("ACME", "INE000A01011");
        registerIsin("OTHER", "INE000O01011");

        Map<String, Object> bonusWithIsin = action("ACME", "Acme Ltd", "BONUS", "2024-06-01", "2024-06-01");
        bonusWithIsin.put("ratio", "1:1");
        bonusWithIsin.put("toIsin", "INE000A01029");

        Map<String, Object> clashingSplit = action("ACME", "Acme Ltd", "STOCK_SPLIT", "2024-06-01", "2024-06-01");
        clashingSplit.put("ratio", "2:1");
        clashingSplit.put("toIsin", "INE000O01011");

        Map<String, Object> emptyIsinChange = action("ACME", "Acme Ltd", "ISIN_CHANGE", "2024-06-01", "2024-06-01");

        // When / Then
        postAction(bonusWithIsin).expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("does not issue a new ISIN"));
        postAction(emptyIsinChange).expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("toIsin"));
        postAction(clashingSplit).expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("already names OTHER"));
        assertThat(corporateActionRepository.findAll()).isEmpty();
    }

    private HttpResponse<String> putPerform(String id) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(serverUrl + "/api/v1/admin/corporate-actions/" + id + "/perform"))
                    .header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER"))
                    .PUT(HttpRequest.BodyPublishers.noBody()).build();
            return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException | InterruptedException failure) {
            throw new RuntimeException(failure);
        }
    }

    private ResponseSpec postAction(Map<String, Object> body) {
        return client.post().uri("/api/v1/admin/corporate-actions")
                .header("Authorization", "Bearer " + generateToken(ADMIN, "SUPER_USER")).contentType(MediaType.APPLICATION_JSON)
                .body(body).exchange();
    }

    private static Map<String, Object> action(String stockCode, String stockName, String type, String recordDate, String exDate) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", stockCode);
        body.put("stockName", stockName);
        body.put("type", type);
        body.put("assetType", "EQUITY");
        body.put("recordDate", recordDate);
        body.put("exDate", exDate);
        return body;
    }

    private void buyV2(String stockCode, double quantity, double price, String date) {
        Map<String, Object> trade = new HashMap<>();
        trade.put("stockCode", stockCode);
        trade.put("stockName", stockCode + " Ltd");
        trade.put("exchangeName", "NSE");
        trade.put("brokerName", "ZERODHA");
        trade.put("accountHolderId", ownHolderId(USER));
        trade.put("assetType", "EQUITY");
        trade.put("transactionType", "BUY");
        trade.put("quantity", quantity);
        trade.put("price", price);
        trade.put("transactionDate", date);
        client.post().uri("/api/v1/me/portfolio/transaction/v2").header("Authorization", "Bearer " + generateToken(USER))
                .contentType(MediaType.APPLICATION_JSON).body(trade).exchange().expectStatus().isEqualTo(200);
    }

    private void registerIsin(String stockCode, String isin) {
        Map<String, Object> alias = new HashMap<>();
        alias.put("kind", "ISIN");
        alias.put("brokerName", null);
        alias.put("value", isin);
        alias.put("stockCode", stockCode);
        putOnFile(List.of(alias));
    }
}
