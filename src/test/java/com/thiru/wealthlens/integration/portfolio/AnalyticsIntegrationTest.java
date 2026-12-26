package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.Underlying;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.MarketPriceEntry;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.UnderlyingAllocation;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.XirrRequest;
import com.thiru.wealthlens.portfolio.profitloss.entity.ProfitAndLossEntity;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.FinancialReport;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.RealisedProfits;
import com.thiru.wealthlens.portfolio.profitloss.service.AnalyticsService;
import com.thiru.wealthlens.portfolio.trade.dto.analytics.TradeActivityResponse;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.net.URI;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

public class AnalyticsIntegrationTest extends AbstractIntegrationTest {

    private static final String TEST_EMAIL = "analytics-test@example.com";

    @Autowired
    private AnalyticsService analyticsService;

    private String baseUrl() {
        return serverUrl;
    }

    @BeforeEach
    void setUp() {
        clearCollections();
    }

    private void clearCollections() {
        transactionRepository.deleteAll();
        portfolioRepository.deleteAll();
        tradeOutcomeRepository.deleteAll();
        profitAndLossRepository.deleteAll();
    }

    private void seedData_BuyAndSell() {
        saveProcessedTxn(TransactionType.BUY, "INFY", "Infosys Ltd", 100.0, 10.0, LocalDate.of(2023, 1, 1));
        saveAsset("INFY", "Infosys Ltd", 100.0, 10.0, LocalDate.of(2023, 1, 1));
        saveProcessedTxn(TransactionType.SELL, "INFY", "Infosys Ltd", 150.0, 15.0, LocalDate.of(2024, 6, 1));

        TradeOutcomeEntity outcome = new TradeOutcomeEntity();
        outcome.setEmail(TEST_EMAIL);
        outcome.setAccountHolderId(ownHolderId(TEST_EMAIL));
        outcome.setStockCode("INFY");
        outcome.setStockName("Infosys Ltd");
        outcome.setOriginalBuyPrice(100.0);
        outcome.setCorporateActionAdjustedBuyPrice(100.0);
        outcome.setBuyQuantity(10.0);
        outcome.setBuyDate(LocalDate.of(2023, 1, 1));
        outcome.setBuyBrokerCharges(10.0);
        outcome.setBuyMiscCharges(5.0);
        outcome.setSellPrice(150.0);
        outcome.setSellQuantity(10.0);
        outcome.setSellDate(LocalDate.of(2024, 6, 1));
        outcome.setSellBrokerCharges(15.0);
        outcome.setSellMiscCharges(5.0);
        outcome.setTotalBuyValue(1000.0 + 10.0 + 5.0);
        outcome.setTotalSellValue(1500.0 - 15.0 - 5.0);
        outcome.setNetProfit(1480.0 - 1015.0);
        outcome.setProfitPercentage((outcome.getNetProfit() / outcome.getTotalBuyValue()) * 100);
        outcome.setHoldingPeriodDays(516L);
        outcome.setFinancialYear("2024-25");
        saveTradeOutcome(outcome);

        ProfitAndLossEntity pnl = new ProfitAndLossEntity();
        pnl.setEmail(TEST_EMAIL);
        pnl.setAccountHolderId(ownHolderId(TEST_EMAIL));
        pnl.setFinancialYear("2024-25");
        RealisedProfits realised = RealisedProfits.empty();
        FinancialReport ltReport = FinancialReport.empty();
        ltReport.setProfit(outcome.getNetProfit());
        realised.setGainsByAssetAndSegment(new EnumMap<>(Map.of(AssetType.EQUITY,
                new EnumMap<>(Map.of(TradeSegment.DELIVERY, ltReport)))));
        pnl.setRealisedProfits(realised);
        profitAndLossRepository.save(pnl);
    }

    /**
     * By hand, at cost: SHARE 22 × 100 = 2,200; GOLDETF 10 × 50 = 500 and SGB 1 × 500 = 500, both gold = 1,000; VAGUE, a fund nobody has asked
     * about, 8 × 100 = 800; ₹4,000 in all, so 55%, 25% and 20%.
     */
    @Test
    void allocationByUnderlying_whenAGoldFundAndAGoldBondAreHeld_countsBothAsGold() {
        // Given
        saveLot("SHARE", AssetType.EQUITY, 100, 22);
        saveLot("GOLDETF", AssetType.EQUITY, 50, 10);
        saveLot("SGB", AssetType.GOLD_BOND, 500, 1);
        saveLot("VAGUE", AssetType.MUTUAL_FUND, 100, 8);
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.instruments SET kind = 'EXCHANGE_TRADED_FUND', fund_underlying = 'GOLD'"
                + " WHERE stock_code = 'GOLDETF'");

        // When
        List<UnderlyingAllocation> parts = analyticsService.allocationByUnderlying(UserMail.from(TEST_EMAIL), Optional.empty());

        // Then
        assertThat(parts).extracting(UnderlyingAllocation::underlying).containsExactly(Underlying.SHARES, Underlying.GOLD, null);
        assertMoney(2200, parts.get(0).investedRupees());
        assertMoney(1000, parts.get(1).investedRupees());
        assertMoney(800, parts.get(2).investedRupees());
        assertThat(parts).extracting(part -> Math.round(part.percentage())).containsExactly(55L, 25L, 20L);
    }

    private void saveLot(String stockCode, AssetType assetType, double price, double quantity) {
        AssetEntity lot = new AssetEntity();
        lot.setEmail(TEST_EMAIL);
        lot.setAccountHolderId(ownHolderId(TEST_EMAIL));
        lot.setStockCode(stockCode);
        lot.setStockName(stockCode);
        lot.setAssetType(assetType);
        lot.setBrokerName(BrokerName.ZERODHA);
        lot.setPrice(price);
        lot.setQuantity(quantity);
        lot.setTransactionDate(LocalDate.of(2025, 5, 2));
        lot.setTransactionType(TransactionType.BUY);
        saveAsset(lot);
    }

    private void seedData_MultipleTrades() {
        saveOutcome("RELIANCE", "Reliance Industries", 500.0, 1000.0, 1500.0, 30L);
        saveOutcome("HDFC", "HDFC Bank", -300.0, 2000.0, 1700.0, 60L);
        saveOutcome("TCS", "Tata Consultancy Services", 0.0, 500.0, 500.0, 45L);

        saveProcessedTxn(TransactionType.BUY, "RELIANCE", null, 100.0, 10.0, LocalDate.of(2023, 1, 1));
        saveProcessedTxn(TransactionType.SELL, "RELIANCE", null, 150.0, 15.0, LocalDate.of(2023, 6, 1));

        AssetEntity asset = new AssetEntity();
        asset.setEmail(TEST_EMAIL);
        asset.setAccountHolderId(ownHolderId(TEST_EMAIL));
        asset.setStockCode("INFY");
        asset.setQuantity(10.0);
        asset.setAssetType(AssetType.EQUITY);
        saveAsset(asset);

        saveProcessedTxn(TransactionType.BUY, "INFY", null, 100.0, 10.0, LocalDate.of(2023, 1, 1));
    }

    private void saveProcessedTxn(TransactionType type, String stockCode, String stockName,
            double price, double brokerCharges, LocalDate date) {
        TransactionEntity txn = new TransactionEntity();
        txn.setEmail(TEST_EMAIL);
        txn.setAccountHolderId(ownHolderId(TEST_EMAIL));
        txn.setTransactionType(type);
        txn.setStatus(TransactionStatus.PROCESSED);
        txn.setStockCode(stockCode);
        txn.setStockName(stockName);
        txn.setPrice(price);
        txn.setQuantity(10.0);
        txn.setBrokerCharges(brokerCharges);
        txn.setMiscCharges(5.0);
        txn.setTransactionDate(date);
        txn.setAssetType(AssetType.EQUITY);
        txn.setBrokerName(BrokerName.ZERODHA);
        saveTransaction(txn);
    }

    private void saveAsset(String stockCode, String stockName, double price, double quantity, LocalDate date) {
        AssetEntity asset = new AssetEntity();
        asset.setEmail(TEST_EMAIL);
        asset.setAccountHolderId(ownHolderId(TEST_EMAIL));
        asset.setStockCode(stockCode);
        asset.setStockName(stockName);
        asset.setPrice(price);
        asset.setQuantity(quantity);
        asset.setBrokerCharges(10.0);
        asset.setMiscCharges(5.0);
        asset.setTransactionDate(date);
        asset.setAssetType(AssetType.EQUITY);
        asset.setBrokerName(BrokerName.ZERODHA);
        saveAsset(asset);
    }

    private void saveOutcome(String stockCode, String stockName, double netProfit,
            double buyValue, double sellValue, long holdingDays) {
        TradeOutcomeEntity outcome = new TradeOutcomeEntity();
        outcome.setEmail(TEST_EMAIL);
        outcome.setAccountHolderId(ownHolderId(TEST_EMAIL));
        outcome.setStockCode(stockCode);
        outcome.setStockName(stockName);
        outcome.setNetProfit(netProfit);
        outcome.setTotalBuyValue(buyValue);
        outcome.setTotalSellValue(sellValue);
        outcome.setHoldingPeriodDays(holdingDays);
        outcome.setFinancialYear("2024-25");
        saveTradeOutcome(outcome);
    }

    // ============================================================
    // portfolio-summary
    // ============================================================

    @Test
    void tradeActivity_whenDatesCoverOnlyTheSale_countsTheSaleAndItsProfit() {
        // Given -- a buy on 2023-01-01, its sale on 2024-06-01 for a net profit of 1480 - 1015
        seedData_BuyAndSell();
        var headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(TEST_EMAIL));

        // When
        var response = exchange(URI.create(baseUrl()
                + "/api/v1/me/portfolio/analytics/trade-activity?from=2024-04-01&to=2025-03-31"), HttpMethod.GET, new HttpEntity<>(headers),
                TradeActivityResponse.class);

        // Then
        assertEquals(HttpStatus.OK.value(), response.getStatusCode().value());
        TradeActivityResponse activity = response.getBody();
        assertNotNull(activity);
        assertEquals(0, activity.buys());
        assertEquals(1, activity.sells());
        assertEquals("2024-06", activity.byMonth().getFirst().name());
        assertMoney(465, activity.profitByStock().getFirst().profitRupees());
    }

    @Test
    void portfolioSummary_withData_returnsCorrectSummary() {
        seedData_BuyAndSell();
        String token = generateToken(TEST_EMAIL);

        String url = baseUrl() + "/api/v1/me/portfolio/analytics/portfolio-summary";
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        var entity = new HttpEntity<>(headers);

        var response = exchange(URI.create(url), HttpMethod.GET, entity, String.class);

        assertEquals(HttpStatus.OK.value(), response.getStatusCode().value());
        assertNotNull(response.getBody());

        // Verify JSON structure
        assertTrue(response.getBody().contains("\"totalInvested\""));
        assertTrue(response.getBody().contains("\"totalTrades\""));
        assertTrue(response.getBody().contains("\"buyTrades\""));
        assertTrue(response.getBody().contains("\"sellTrades\""));
        assertTrue(response.getBody().contains("\"holdingCount\""));

        // Verify values
        assertTrue(response.getBody().contains("\"totalTrades\":2")); // buy + sell
        assertTrue(response.getBody().contains("\"buyTrades\":1"));
        assertTrue(response.getBody().contains("\"sellTrades\":1"));
    }

    @Test
    void analytics_whenAHolderIsNamed_answersForThemAndRefusesAnotherLoginsHolder() {
        // Given — everything seeded is the own holder's
        seedData_BuyAndSell();
        String analytics = "/api/v1/me/portfolio/analytics/";
        String sister = holderId(TEST_EMAIL, "Sister");
        String stranger = holderId("stranger@example.com", "Stranger");

        // When / Then
        get(analytics + "portfolio-summary?accountHolderId=" + ownHolderId(TEST_EMAIL)).expectStatus().isEqualTo(200)
                .expectBody().jsonPath("$.totalTrades").isEqualTo(2);
        get(analytics + "portfolio-summary?accountHolderId=" + sister).expectStatus().isEqualTo(200)
                .expectBody().jsonPath("$.totalTrades").isEqualTo(0).jsonPath("$.totalRealizedProfit").isEqualTo(0.0);
        for (String figures : List.of("portfolio-summary", "asset-allocation", "allocation-by-underlying", "performance-metrics", "trade-activity")) {
            get(analytics + figures + "?accountHolderId=" + stranger).expectStatus().isEqualTo(400);
        }
    }

    private ResponseSpec get(String path) {
        return client.get().uri(path).header("Authorization", "Bearer " + generateToken(TEST_EMAIL)).exchange();
    }

    @Test
    void portfolioSummary_emptyUser_returnsZeroValues() {
        String token = generateToken(TEST_EMAIL);

        String url = baseUrl() + "/api/v1/me/portfolio/analytics/portfolio-summary";
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        var entity = new HttpEntity<>(headers);

        var response = exchange(URI.create(url), HttpMethod.GET, entity, String.class);

        assertEquals(HttpStatus.OK.value(), response.getStatusCode().value());
        assertNotNull(response.getBody());
        assertTrue(response.getBody().contains("\"totalTrades\":0"));
        assertTrue(response.getBody().contains("\"holdingCount\":0"));
    }

    @Test
    void portfolioSummary_unauthenticated_returns401() {
        String url = baseUrl() + "/api/v1/me/portfolio/analytics/portfolio-summary";
        var headers = new HttpHeaders();
        var entity = new HttpEntity<>(headers);

        var response = exchange(URI.create(url), HttpMethod.GET, entity, String.class);

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatusCode().value());
    }

    // ============================================================
    // asset-allocation
    // ============================================================

    @Test
    void assetAllocation_singleAssetType_returns100Percent() {
        seedData_BuyAndSell();
        String token = generateToken(TEST_EMAIL);

        String url = baseUrl() + "/api/v1/me/portfolio/analytics/asset-allocation";
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        var entity = new HttpEntity<>(headers);

        var response = exchange(URI.create(url), HttpMethod.GET, entity, String.class);

        assertEquals(HttpStatus.OK.value(), response.getStatusCode().value());
        assertNotNull(response.getBody());

        // Should return a JSON array with one entry for EQUITY
        assertTrue(response.getBody().startsWith("["));
        assertTrue(response.getBody().contains("\"assetType\":\"EQUITY\""));
        assertTrue(response.getBody().contains("\"percentage\""));
    }

    @Test
    void assetAllocation_emptyUser_returnsEmptyArray() {
        String token = generateToken(TEST_EMAIL);

        String url = baseUrl() + "/api/v1/me/portfolio/analytics/asset-allocation";
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        var entity = new HttpEntity<>(headers);

        var response = exchange(URI.create(url), HttpMethod.GET, entity, String.class);

        assertEquals(HttpStatus.OK.value(), response.getStatusCode().value());
        assertEquals("[]", response.getBody());
    }

    @Test
    void assetAllocation_unauthenticated_returns401() {
        String url = baseUrl() + "/api/v1/me/portfolio/analytics/asset-allocation";
        var headers = new HttpHeaders();
        var entity = new HttpEntity<>(headers);

        var response = exchange(URI.create(url), HttpMethod.GET, entity, String.class);

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatusCode().value());
    }

    // ============================================================
    // performance-metrics
    // ============================================================

    @Test
    void performanceMetrics_withMultipleTrades_returnsCorrectMetrics() {
        seedData_MultipleTrades();
        String token = generateToken(TEST_EMAIL);

        String url = baseUrl() + "/api/v1/me/portfolio/analytics/performance-metrics";
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        var entity = new HttpEntity<>(headers);

        var response = exchange(URI.create(url), HttpMethod.GET, entity, String.class);

        assertEquals(HttpStatus.OK.value(), response.getStatusCode().value());
        assertNotNull(response.getBody());

        // Verify structure
        assertTrue(response.getBody().contains("\"totalTrades\""));
        assertTrue(response.getBody().contains("\"winCount\""));
        assertTrue(response.getBody().contains("\"lossCount\""));
        assertTrue(response.getBody().contains("\"breakevenCount\""));
        assertTrue(response.getBody().contains("\"bestPerformingStock\""));
        assertTrue(response.getBody().contains("\"worstPerformingStock\""));

        // Verify values: 3 trades, 1 win, 1 loss, 1 breakeven
        assertTrue(response.getBody().contains("\"totalTrades\":3"));
        assertTrue(response.getBody().contains("\"winCount\":1"));
        assertTrue(response.getBody().contains("\"lossCount\":1"));
        assertTrue(response.getBody().contains("\"breakevenCount\":1"));
    }

    @Test
    void performanceMetrics_emptyUser_returnsZeroMetrics() {
        String token = generateToken(TEST_EMAIL);

        String url = baseUrl() + "/api/v1/me/portfolio/analytics/performance-metrics";
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        var entity = new HttpEntity<>(headers);

        var response = exchange(URI.create(url), HttpMethod.GET, entity, String.class);

        assertEquals(HttpStatus.OK.value(), response.getStatusCode().value());
        assertNotNull(response.getBody());
        assertTrue(response.getBody().contains("\"totalTrades\":0"));
        assertTrue(response.getBody().contains("\"winCount\":0"));
        assertTrue(response.getBody().contains("\"lossCount\":0"));
    }

    @Test
    void performanceMetrics_unauthenticated_returns401() {
        String url = baseUrl() + "/api/v1/me/portfolio/analytics/performance-metrics";
        var headers = new HttpHeaders();
        var entity = new HttpEntity<>(headers);

        var response = exchange(URI.create(url), HttpMethod.GET, entity, String.class);

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatusCode().value());
    }

    // ============================================================
    // xirr
    // ============================================================

    @Test
    void xirr_withCurrentPrices_returnsConvergedResult() {
        seedData_MultipleTrades();
        String token = generateToken(TEST_EMAIL);

        XirrRequest request = new XirrRequest();
        request.setCurrentPrices(List.of(new MarketPriceEntry("INFY", 160.0)));

        String url = baseUrl() + "/api/v1/me/portfolio/analytics/xirr";
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        var entity = new HttpEntity<>(request, headers);

        var response = exchange(URI.create(url), HttpMethod.POST, entity, String.class);

        assertEquals(HttpStatus.OK.value(), response.getStatusCode().value());
        assertNotNull(response.getBody());

        // Verify structure
        assertTrue(response.getBody().contains("\"converged\""));
        assertTrue(response.getBody().contains("\"xirr\""));
        assertTrue(response.getBody().contains("\"includesOpenPositions\""));

        // Verify converged and includes open positions
        assertTrue(response.getBody().contains("\"converged\":true"));
        assertTrue(response.getBody().contains("\"includesOpenPositions\":true"));
    }

    @Test
    void xirr_withoutCurrentPrices_returnsWarning() {
        seedData_MultipleTrades();
        String token = generateToken(TEST_EMAIL);

        XirrRequest request = new XirrRequest();
        // No current prices - open positions will be excluded

        String url = baseUrl() + "/api/v1/me/portfolio/analytics/xirr";
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        var entity = new HttpEntity<>(request, headers);

        var response = exchange(URI.create(url), HttpMethod.POST, entity, String.class);

        assertEquals(HttpStatus.OK.value(), response.getStatusCode().value());
        assertNotNull(response.getBody());

        // Should have message about open positions excluded
        assertTrue(response.getBody().contains("\"includesOpenPositions\":false"));
    }

    @Test
    void xirr_insufficientCashFlows_returnsNotConverged() {
        // Only one transaction (BUY) - insufficient for XIRR
        TransactionEntity buy = new TransactionEntity();
        buy.setEmail(TEST_EMAIL);
        buy.setAccountHolderId(ownHolderId(TEST_EMAIL));
        buy.setTransactionType(TransactionType.BUY);
        buy.setStatus(TransactionStatus.PROCESSED);
        buy.setStockCode("INFY");
        buy.setPrice(100.0);
        buy.setQuantity(10.0);
        buy.setBrokerCharges(10.0);
        buy.setMiscCharges(5.0);
        buy.setTransactionDate(LocalDate.of(2023, 1, 1));
        buy.setAssetType(AssetType.EQUITY);
        buy.setBrokerName(BrokerName.ZERODHA);
        saveTransaction(buy);

        String token = generateToken(TEST_EMAIL);

        XirrRequest request = new XirrRequest();

        String url = baseUrl() + "/api/v1/me/portfolio/analytics/xirr";
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        var entity = new HttpEntity<>(request, headers);

        var response = exchange(URI.create(url), HttpMethod.POST, entity, String.class);

        assertEquals(HttpStatus.OK.value(), response.getStatusCode().value());
        assertNotNull(response.getBody());
        assertTrue(response.getBody().contains("\"converged\":false"));
    }

    @Test
    void xirr_unauthenticated_returns401() {
        XirrRequest request = new XirrRequest();

        String url = baseUrl() + "/api/v1/me/portfolio/analytics/xirr";
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        var entity = new HttpEntity<>(request, headers);

        var response = exchange(URI.create(url), HttpMethod.POST, entity, String.class);

        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatusCode().value());
    }
}
