package com.thiru.wealthlens.portfolio.profitloss.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertCanonical;
import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferLotRepository;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.AssetAllocationResponse;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.MarketPriceEntry;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.PerformanceMetricsResponse;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.PortfolioSummaryResponse;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.XirrRequest;
import com.thiru.wealthlens.portfolio.profitloss.dto.analytics.XirrResponse;
import com.thiru.wealthlens.portfolio.profitloss.entity.ProfitAndLossEntity;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.FinancialReport;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.RealisedProfits;
import com.thiru.wealthlens.portfolio.profitloss.repository.ProfitAndLossRepository;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.testsupport.MoneyAssert;
import java.time.Clock;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AnalyticsServiceTest {

    @Mock
    private PortfolioRepository portfolioRepository;

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private ProfitAndLossRepository profitAndLossRepository;

    @Mock
    private TradeOutcomeRepository tradeOutcomeRepository;

    @Mock
    private UserChargeService userChargeService;

    @Mock
    private AccountHolders accountHolders;

    @Spy
    private Clock clock = Clock.systemUTC();

    @Mock
    private SecurityMovementRepository securityMovementRepository;

    @Mock
    private CustodyTransferRepository custodyTransferRepository;

    @Mock
    private CustodyTransferLotRepository custodyTransferLotRepository;

    private AnalyticsService analyticsService;

    /** The real ledger over the mocked tables, so each figure is tested from the rows it comes from. */
    @BeforeEach
    void setUp() {
        HoldingLedger holdingLedger = new HoldingLedger(transactionRepository, securityMovementRepository, custodyTransferRepository,
                custodyTransferLotRepository, userChargeService);
        analyticsService = new AnalyticsService(portfolioRepository, holdingLedger, profitAndLossRepository, tradeOutcomeRepository,
                accountHolders, clock);
    }

    @Test
    void getPortfolioSummary_whenCorrectData_returnsCorrectSummary() {
        // Given
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);

        AssetEntity asset = new AssetEntity();
        asset.setPrice(100.0);
        asset.setQuantity(10.0);
        when(portfolioRepository.findByEmail(email)).thenReturn(List.of(asset));

        TransactionEntity buyTxn = new TransactionEntity();
        buyTxn.setTransactionType(TransactionType.BUY);
        TransactionEntity sellTxn = new TransactionEntity();
        sellTxn.setTransactionType(TransactionType.SELL);
        when(transactionRepository.findRecordedInTradeOrder(email)).thenReturn(List.of(buyTxn, sellTxn));

        when(profitAndLossRepository.findAllByEmail(email)).thenReturn(List.of());

        ownHolderIs(email, "own-holder");

        // When
        PortfolioSummaryResponse result = analyticsService.getPortfolioSummary(userMail);

        // Then
        assertNotNull(result);
        assertCanonical(1000.0, result.getTotalInvested());
        assertEquals(2L, result.getTotalTrades());
        assertEquals(1L, result.getBuyTrades());
        assertEquals(1L, result.getSellTrades());
        assertEquals(1L, result.getHoldingCount());
        assertNotNull(result.getLastUpdated());
    }

    @Test
    void getPortfolioSummary_withPnlData_calculatesRealizedProfit() {
        // Given
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);

        when(portfolioRepository.findByEmail(email)).thenReturn(List.of());
        when(transactionRepository.findRecordedInTradeOrder(email)).thenReturn(List.of());

        ProfitAndLossEntity pnl = new ProfitAndLossEntity();
        pnl.setAccountHolderId("own-holder");
        RealisedProfits realised = RealisedProfits.empty();
        FinancialReport stReport = FinancialReport.empty();
        stReport.setProfit(500.0);
        FinancialReport ltReport = FinancialReport.empty();
        ltReport.setProfit(300.0);
        realised.setGainsByAssetAndSegment(new EnumMap<>(Map.of(
                AssetType.EQUITY, new EnumMap<>(Map.of(TradeSegment.DELIVERY, stReport, TradeSegment.INTRADAY, ltReport)))));
        pnl.setRealisedProfits(realised);

        when(profitAndLossRepository.findAllByEmail(email)).thenReturn(List.of(pnl));

        ownHolderIs(email, "own-holder");

        // When
        PortfolioSummaryResponse result = analyticsService.getPortfolioSummary(userMail);

        // Then
        assertCanonical(800.0, result.getTotalRealizedProfit());
    }

    /** The total is the own holder's, as it was SELF's before W-505a (D-1276 C4a); every row names its holder (W-507). */
    @Test
    void getPortfolioSummary_whenAnotherHolderHasProfit_countsOnlyTheOwnHolders() {
        // Given — own ₹500 and Ravi's ₹300: ₹500 is the login's own
        String email = "test@example.com";
        when(portfolioRepository.findByEmail(email)).thenReturn(List.of());
        when(transactionRepository.findRecordedInTradeOrder(email)).thenReturn(List.of());
        when(profitAndLossRepository.findAllByEmail(email)).thenReturn(List.of(rowOf("own-holder", 500.0), rowOf("ravi", 300.0)));
        ownHolderIs(email, "own-holder");

        // When
        PortfolioSummaryResponse result = analyticsService.getPortfolioSummary(UserMail.from(email));

        // Then
        MoneyAssert.assertMoney(500.0, result.getTotalRealizedProfit());
    }

    private void ownHolderIs(String email, String holderId) {
        AccountHolderEntity own = new AccountHolderEntity();
        own.setId(holderId);
        when(accountHolders.own(email)).thenReturn(own);
    }

    private static ProfitAndLossEntity rowOf(String holderId, double profit) {
        ProfitAndLossEntity row = new ProfitAndLossEntity("test@example.com", holderId, "2025-2026");
        FinancialReport report = FinancialReport.empty();
        report.setProfit(profit);
        RealisedProfits realised = RealisedProfits.empty();
        realised.setGainsByAssetAndSegment(new EnumMap<>(Map.of(AssetType.EQUITY, new EnumMap<>(Map.of(TradeSegment.DELIVERY, report)))));
        row.setRealisedProfits(realised);
        return row;
    }

    @Test
    void getAssetAllocation_whenEmptyPortfolio_returnsEmptyList() {
        // Given
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);
        when(portfolioRepository.findByEmail(email)).thenReturn(List.of());

        // When
        List<AssetAllocationResponse> result = analyticsService.getAssetAllocation(userMail);

        // Then
        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    @Test
    void getAssetAllocation_whenMultipleAssets_returnsCorrectPercentages() {
        // Given
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);

        AssetEntity equity = new AssetEntity();
        equity.setAssetType(AssetType.EQUITY);
        equity.setPrice(100.0);
        equity.setQuantity(5.0);

        AssetEntity mf = new AssetEntity();
        mf.setAssetType(AssetType.MUTUAL_FUND);
        mf.setPrice(50.0);
        mf.setQuantity(10.0);

        when(portfolioRepository.findByEmail(email)).thenReturn(List.of(equity, mf));

        // When
        List<AssetAllocationResponse> result = analyticsService.getAssetAllocation(userMail);

        // Then
        assertNotNull(result);
        assertEquals(2, result.size());

        double totalInvested = result.stream()
                .mapToDouble(AssetAllocationResponse::getInvestedValue)
                .sum();
        assertMoney(1000.0, totalInvested);

        double sum = result.stream().mapToDouble(AssetAllocationResponse::getPercentage).sum();
        assertThat(sum).isCloseTo(100.0, within(0.01));

        // Verify EQUITY: 500 invested = 50%, MUTUAL_FUND: 500 invested = 50%
        AssetAllocationResponse equityResponse = result.stream()
                .filter(r -> r.getAssetType() == AssetType.EQUITY)
                .findFirst()
                .orElseThrow();
        assertMoney(500.0, equityResponse.getInvestedValue());
        assertThat(equityResponse.getPercentage()).isCloseTo(50.0, within(0.01));
    }

    @Test
    void getPortfolioSummary_whenNoHoldings_returnsZeroHoldingCount() {
        // Given
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);

        AssetEntity asset = new AssetEntity();
        asset.setPrice(100.0);
        asset.setQuantity(0.0); // No holdings
        when(portfolioRepository.findByEmail(email)).thenReturn(List.of(asset));
        when(transactionRepository.findRecordedInTradeOrder(email)).thenReturn(List.of());
        when(profitAndLossRepository.findAllByEmail(email)).thenReturn(List.of());

        ownHolderIs(email, "own-holder");

        // When
        PortfolioSummaryResponse result = analyticsService.getPortfolioSummary(userMail);

        // Then
        assertEquals(0L, result.getHoldingCount());
    }

    @Test
    void getAssetAllocation_filtersOutNullAssetTypes() {
        // Given
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);

        AssetEntity equity = new AssetEntity();
        equity.setAssetType(AssetType.EQUITY);
        equity.setPrice(100.0);
        equity.setQuantity(5.0);

        AssetEntity noType = new AssetEntity();
        noType.setAssetType(null); // Should be filtered
        noType.setPrice(50.0);
        noType.setQuantity(10.0);

        when(portfolioRepository.findByEmail(email)).thenReturn(List.of(equity, noType));

        // When
        List<AssetAllocationResponse> result = analyticsService.getAssetAllocation(userMail);

        // Then
        assertEquals(1, result.size());
        assertEquals(AssetType.EQUITY, result.get(0).getAssetType());
    }

    @Test
    void shouldReturnCorrectWinLossCounts() {
        // Given
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);

        TradeOutcomeEntity win = new TradeOutcomeEntity();
        win.setNetProfit(500.0);
        win.setHoldingPeriodDays(30L);
        win.setTotalBuyValue(1000.0);
        win.setTotalSellValue(1500.0);
        win.setStockCode("RELIANCE");

        TradeOutcomeEntity loss = new TradeOutcomeEntity();
        loss.setNetProfit(-300.0);
        loss.setHoldingPeriodDays(60L);
        loss.setTotalBuyValue(2000.0);
        loss.setTotalSellValue(1700.0);
        loss.setStockCode("HDFC");

        TradeOutcomeEntity breakeven = new TradeOutcomeEntity();
        breakeven.setNetProfit(0.0);
        breakeven.setHoldingPeriodDays(45L);
        breakeven.setTotalBuyValue(500.0);
        breakeven.setTotalSellValue(500.0);
        breakeven.setStockCode("TCS");

        TradeOutcomeEntity anotherWin = new TradeOutcomeEntity();
        anotherWin.setNetProfit(200.0);
        anotherWin.setHoldingPeriodDays(90L);
        anotherWin.setTotalBuyValue(800.0);
        anotherWin.setTotalSellValue(1000.0);
        anotherWin.setStockCode("RELIANCE");

        when(tradeOutcomeRepository.findByEmail(email)).thenReturn(List.of(win, loss, breakeven, anotherWin));

        // When
        PerformanceMetricsResponse result = analyticsService.getPerformanceMetrics(userMail);

        // Then
        assertEquals(4L, result.getTotalTrades());
        assertEquals(2L, result.getWinCount());
        assertEquals(1L, result.getLossCount());
        assertEquals(1L, result.getBreakevenCount());
        assertMoney(350.0, result.getAverageProfitPerWin());
        assertMoney(300.0, result.getAverageLossPerLoss());
        assertThat(result.getWinLossRatio()).isCloseTo(2.0, within(0.01));
        assertThat(result.getAverageHoldingPeriodDays()).isCloseTo(56.25, within(0.01));
    }

    @Test
    void shouldIdentifyBestAndWorstStock() {
        // Given
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);

        TradeOutcomeEntity relianceWin = new TradeOutcomeEntity();
        relianceWin.setStockCode("RELIANCE");
        relianceWin.setNetProfit(1000.0);
        relianceWin.setTotalBuyValue(5000.0);
        relianceWin.setTotalSellValue(6000.0);
        relianceWin.setHoldingPeriodDays(30L);

        TradeOutcomeEntity hdfcLoss = new TradeOutcomeEntity();
        hdfcLoss.setStockCode("HDFC");
        hdfcLoss.setNetProfit(-500.0);
        hdfcLoss.setTotalBuyValue(3000.0);
        hdfcLoss.setTotalSellValue(2500.0);
        hdfcLoss.setHoldingPeriodDays(60L);

        TradeOutcomeEntity tcsSmallWin = new TradeOutcomeEntity();
        tcsSmallWin.setStockCode("TCS");
        tcsSmallWin.setNetProfit(100.0);
        tcsSmallWin.setTotalBuyValue(1000.0);
        tcsSmallWin.setTotalSellValue(1100.0);
        tcsSmallWin.setHoldingPeriodDays(45L);

        when(tradeOutcomeRepository.findByEmail(email)).thenReturn(List.of(relianceWin, hdfcLoss, tcsSmallWin));

        // When
        PerformanceMetricsResponse result = analyticsService.getPerformanceMetrics(userMail);

        // Then
        assertNotNull(result.getBestPerformingStock());
        assertNotNull(result.getWorstPerformingStock());
        assertEquals("RELIANCE", result.getBestPerformingStock().getStockCode());
        assertEquals("HDFC", result.getWorstPerformingStock().getStockCode());
        assertThat(result.getBestPerformingStock().getReturnPercentage()).isCloseTo(20.0, within(0.01));
        assertThat(result.getWorstPerformingStock().getReturnPercentage()).isCloseTo(-16.67, within(0.01));
    }

    @Test
    void shouldReturnZeroMetricsWhenEmpty() {
        // Given
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);
        when(tradeOutcomeRepository.findByEmail(email)).thenReturn(List.of());

        // When
        PerformanceMetricsResponse result = analyticsService.getPerformanceMetrics(userMail);

        // Then
        assertEquals(0L, result.getTotalTrades());
        assertEquals(0L, result.getWinCount());
        assertEquals(0L, result.getLossCount());
        assertEquals(0L, result.getBreakevenCount());
        assertCanonical(0.0, result.getAverageProfitPerWin());
        assertCanonical(0.0, result.getAverageLossPerLoss());
        assertNull(result.getWinLossRatio());
        assertThat(result.getAverageHoldingPeriodDays()).isEqualTo(0.0);
        assertThat(result.getPortfolioTurnover()).isEqualTo(0.0);
    }

    @Test
    void shouldHandleNullNetProfitInMigratedRecords() {
        // Given
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);

        TradeOutcomeEntity withProfit = new TradeOutcomeEntity();
        withProfit.setNetProfit(500.0);
        withProfit.setHoldingPeriodDays(30L);
        withProfit.setTotalBuyValue(1000.0);
        withProfit.setTotalSellValue(1500.0);
        withProfit.setStockCode("RELIANCE");

        TradeOutcomeEntity migratedRecord = new TradeOutcomeEntity();
        migratedRecord.setNetProfit(-200.0); // negative = loss
        migratedRecord.setHoldingPeriodDays(60L);
        migratedRecord.setTotalBuyValue(2000.0);
        migratedRecord.setTotalSellValue(1800.0);
        migratedRecord.setStockCode("HDFC");

        when(tradeOutcomeRepository.findByEmail(email)).thenReturn(List.of(withProfit, migratedRecord));

        // When & Then - should not throw NPE
        PerformanceMetricsResponse result = analyticsService.getPerformanceMetrics(userMail);

        assertEquals(2L, result.getTotalTrades());
        assertEquals(1L, result.getWinCount());
        assertEquals(1L, result.getLossCount());
        assertEquals(0L, result.getBreakevenCount());
    }

    @Test
    void shouldCalculatePortfolioXirr() {
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);

        TransactionEntity buy = new TransactionEntity();
        buy.setTransactionType(TransactionType.BUY);
        buy.setPrice(100.0);
        buy.setQuantity(10.0);
        buy.setBrokerCharges(10.0);
        buy.setMiscCharges(5.0);
        buy.setTransactionDate(LocalDate.of(2023, 1, 1));

        TransactionEntity sell = new TransactionEntity();
        sell.setTransactionType(TransactionType.SELL);
        sell.setPrice(150.0);
        sell.setQuantity(10.0);
        sell.setBrokerCharges(15.0);
        sell.setMiscCharges(5.0);
        sell.setTransactionDate(LocalDate.of(2024, 1, 1));

        when(transactionRepository.findRecordedInTradeOrder(email)).thenReturn(List.of(buy, sell));
        when(portfolioRepository.findByEmail(email)).thenReturn(List.of());

        XirrResponse result = analyticsService.calculateXirr(userMail, new XirrRequest());

        assertTrue(result.getConverged());
        assertTrue(result.getXirr() > 0);
    }

    @Test
    void shouldCalculateXirrWithCurrentPrices() {
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);

        TransactionEntity buy = new TransactionEntity();
        buy.setTransactionType(TransactionType.BUY);
        buy.setPrice(100.0);
        buy.setQuantity(10.0);
        buy.setBrokerCharges(10.0);
        buy.setMiscCharges(5.0);
        buy.setTransactionDate(LocalDate.of(2023, 1, 1));

        AssetEntity asset = new AssetEntity();
        asset.setStockCode("INFY");
        asset.setQuantity(10.0);

        when(transactionRepository.findRecordedInTradeOrder(email)).thenReturn(List.of(buy));
        when(portfolioRepository.findByEmail(email)).thenReturn(List.of(asset));

        XirrRequest request = new XirrRequest();
        request.setCurrentPrices(List.of(new MarketPriceEntry("INFY", 150.0)));

        XirrResponse result = analyticsService.calculateXirr(userMail, request);

        assertTrue(result.getConverged());
        assertTrue(result.getIncludesOpenPositions());
        assertTrue(result.getXirr() > 0);
    }

    @Test
    void shouldReturnZeroWhenInsufficientCashFlows() {
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);

        when(transactionRepository.findRecordedInTradeOrder(email)).thenReturn(List.of());
        when(portfolioRepository.findByEmail(email)).thenReturn(List.of());

        XirrResponse result = analyticsService.calculateXirr(userMail, new XirrRequest());

        assertFalse(result.getConverged());
        assertThat(result.getXirr()).isEqualTo(0.0);
        assertEquals(0, result.getCashFlowsCount());
    }

    @Test
    void shouldWarnWhenOpenPositionsExcluded() {
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);

        // Two transactions: BUY and SELL creates at least 2 cash flows
        TransactionEntity buy = new TransactionEntity();
        buy.setTransactionType(TransactionType.BUY);
        buy.setPrice(100.0);
        buy.setQuantity(10.0);
        buy.setBrokerCharges(0.0);
        buy.setMiscCharges(0.0);
        buy.setTransactionDate(LocalDate.of(2023, 1, 1));

        TransactionEntity sell = new TransactionEntity();
        sell.setTransactionType(TransactionType.SELL);
        sell.setPrice(120.0);
        sell.setQuantity(5.0);
        sell.setBrokerCharges(0.0);
        sell.setMiscCharges(0.0);
        sell.setTransactionDate(LocalDate.of(2023, 6, 1));

        AssetEntity asset = new AssetEntity();
        asset.setStockCode("INFY");
        asset.setQuantity(5.0); // Still have open position

        when(transactionRepository.findRecordedInTradeOrder(email)).thenReturn(List.of(buy, sell));
        when(portfolioRepository.findByEmail(email)).thenReturn(List.of(asset));

        XirrResponse result = analyticsService.calculateXirr(userMail, new XirrRequest());

        assertNotNull(result.getMessage());
        // The open lot, INFY, has no price, so it is named as left out (W-318)
        assertTrue(result.getMessage().contains("Left out for want of a current price: INFY"));
    }

    @Test
    void getPerformanceMetrics_whenAPropertySaleIsStored_countsOnlyTheMarketTrade() {
        // Given — a stock sold at a profit of 1,000 and a plot sold at a profit of 50,00,000 (W-227)
        UserMail userMail = UserMail.from("test@example.com");
        TradeOutcomeEntity stock = new TradeOutcomeEntity();
        stock.setStockCode("RELIANCE");
        stock.setAssetType(AssetType.EQUITY);
        stock.setNetProfit(1000.0);
        stock.setTotalBuyValue(5000.0);
        stock.setTotalSellValue(6000.0);
        stock.setHoldingPeriodDays(30L);
        TradeOutcomeEntity plot = new TradeOutcomeEntity();
        plot.setStockCode("Plot 7");
        plot.setAssetType(AssetType.LAND_OR_BUILDING);
        plot.setNetProfit(5000000.0);
        plot.setTotalBuyValue(4000000.0);
        plot.setTotalSellValue(9000000.0);
        plot.setHoldingPeriodDays(3745L);
        when(tradeOutcomeRepository.findByEmail("test@example.com")).thenReturn(List.of(stock, plot));

        // When
        PerformanceMetricsResponse result = analyticsService.getPerformanceMetrics(userMail);

        // Then — the stock alone: one win, turnover 6,000 / 5,000, the best stock RELIANCE
        assertEquals(1L, result.getTotalTrades());
        assertEquals(1L, result.getWinCount());
        assertThat(result.getPortfolioTurnover()).isCloseTo(1.2, within(0.0001));
        assertThat(result.getAverageHoldingPeriodDays()).isCloseTo(30.0, within(0.01));
        assertEquals("RELIANCE", result.getBestPerformingStock().getStockCode());
    }

    @Test
    void getPerformanceMetrics_whenAStockWasRenamedBetweenSales_namesItAsTheLatestSaleDid() {
        // Given — read back latest first, so the order of the rows does not decide
        TradeOutcomeEntity later = namedSale("ZOMATO", "Eternal Ltd", LocalDate.of(2025, 6, 2), 500.0);
        TradeOutcomeEntity earlier = namedSale("ZOMATO", "Zomato Ltd", LocalDate.of(2024, 6, 3), 100.0);
        TradeOutcomeEntity unnamed = namedSale("IDEA", null, LocalDate.of(2025, 1, 2), -200.0);
        when(tradeOutcomeRepository.findByEmail("test@example.com")).thenReturn(List.of(later, earlier, unnamed));

        // When
        PerformanceMetricsResponse result = analyticsService.getPerformanceMetrics(UserMail.from("test@example.com"));

        // Then
        assertEquals("Eternal Ltd", result.getBestPerformingStock().getStockName());
        assertThat(result.getWorstPerformingStock().getStockName()).isNull();
    }

    private static TradeOutcomeEntity namedSale(String stockCode, String stockName, LocalDate soldOn, double profit) {
        TradeOutcomeEntity sale = new TradeOutcomeEntity();
        sale.setStockCode(stockCode);
        sale.setStockName(stockName);
        sale.setAssetType(AssetType.EQUITY);
        sale.setSellDate(soldOn);
        sale.setNetProfit(profit);
        sale.setTotalBuyValue(1000.0);
        sale.setTotalSellValue(1000.0 + profit);
        sale.setHoldingPeriodDays(30L);
        return sale;
    }

    @Test
    void calculateXirr_whenADemergerAllotmentTransactionExists_excludesItFromCashFlows() {
        // Given — 100 ITC bought at ₹1,000, plus a non-cash DEMERGER allotment of 10 ITCHOTELS @ ₹1,351 (W-476)
        String email = "test@example.com";
        UserMail userMail = UserMail.from(email);
        TransactionEntity buy = new TransactionEntity();
        buy.setStockCode("ITC");
        buy.setTransactionType(TransactionType.BUY);
        buy.setPrice(1000.0);
        buy.setQuantity(100.0);
        buy.setTransactionDate(LocalDate.of(2025, 1, 1));

        TransactionEntity demergerAllotment = new TransactionEntity();
        demergerAllotment.setStockCode("ITCHOTELS");
        demergerAllotment.setTransactionType(TransactionType.BUY);
        demergerAllotment.setCorporateActionType(CorporateActionType.DEMERGER);
        demergerAllotment.setPrice(1351.0);
        demergerAllotment.setQuantity(10.0);
        demergerAllotment.setTransactionDate(LocalDate.of(2025, 6, 2));

        AssetEntity parent = new AssetEntity();
        parent.setStockCode("ITC");
        parent.setQuantity(100.0);
        AssetEntity child = new AssetEntity();
        child.setStockCode("ITCHOTELS");
        child.setQuantity(10.0);

        when(transactionRepository.findRecordedInTradeOrder(email)).thenReturn(List.of(buy, demergerAllotment));
        when(portfolioRepository.findByEmail(email)).thenReturn(List.of(parent, child));

        XirrRequest request = new XirrRequest();
        request.setCurrentPrices(List.of(
                new MarketPriceEntry("ITC", 950.0),
                new MarketPriceEntry("ITCHOTELS", 1500.0)));

        // When
        XirrResponse result = analyticsService.calculateXirr(userMail, request);

        // Then — only the original buy (-₹1,00,000) and open value (+₹1,10,000) enter cashFlows, never the demerger split
        assertEquals(2, result.getCashFlowsCount());
    }

    @Test
    void calculateXirr_whenAMergerCreditExists_excludesItFromCashFlows() {
        // Given — 100 OLDCO bought at ₹2,500 (₹2,50,000 out), a 1:1 MERGER credit of 100 NEWCO at ₹2,500, and 100 NEWCO open (W-573)
        String email = "test@example.com";
        TransactionEntity buy = trade("B1", TransactionType.BUY, 2500.0, LocalDate.of(2025, 1, 1), 0.0, 0.0);
        buy.setStockCode("OLDCO");
        buy.setQuantity(100.0);
        TransactionEntity credit = trade("C1", TransactionType.BUY, 2500.0, LocalDate.of(2025, 6, 2), 0.0, 0.0);
        credit.setStockCode("NEWCO");
        credit.setQuantity(100.0);
        credit.setCorporateActionType(CorporateActionType.MERGER);
        AssetEntity holding = new AssetEntity();
        holding.setStockCode("NEWCO");
        holding.setQuantity(100.0);
        when(transactionRepository.findRecordedInTradeOrder(email)).thenReturn(List.of(buy, credit));
        when(portfolioRepository.findByEmail(email)).thenReturn(List.of(holding));
        XirrRequest request = new XirrRequest();
        request.setCurrentPrices(List.of(new MarketPriceEntry("NEWCO", 2500.0)));

        // When
        XirrResponse result = analyticsService.calculateXirr(UserMail.from(email), request);

        // Then — only the ₹2,50,000 outflow and the ₹2,50,000 open value enter; the credit is no cash flow
        assertEquals(2, result.getCashFlowsCount());
        assertThat(result.getXirr()).isCloseTo(0.0, within(0.000001));
    }

    @Test
    void calculateXirr_whenTheEngineComputedATradesCharges_readsThemNotTheEnteredOnes() {
        // Given — 10 X bought at ₹100 on 2025-01-01, sold at ₹114.40 on 2026-01-01 (365 days); nothing entered, the engine
        // computed ₹20 on the buy and ₹22 on the sale: −₹1,020 out, ₹1,144 − ₹22 = ₹1,122 in, 1,122 / 1,020 = 1.10
        String email = "test@example.com";
        TransactionEntity buy = trade("B1", TransactionType.BUY, 100.0, LocalDate.of(2025, 1, 1), 0.0, 0.0);
        TransactionEntity sell = trade("S1", TransactionType.SELL, 114.40, LocalDate.of(2026, 1, 1), 0.0, 0.0);
        when(transactionRepository.findRecordedInTradeOrder(email)).thenReturn(List.of(buy, sell));
        when(userChargeService.findForTransactions(eq(email), anyCollection())).thenReturn(Map.of(
                "B1", recordedCharge(ChargeResolution.RESOLVED, 20.0), "S1", recordedCharge(ChargeResolution.RESOLVED, 22.0)));

        // When
        XirrResponse result = analyticsService.calculateXirr(UserMail.from(email), new XirrRequest());

        // Then — a year at 10%; read from the entered ₹0 it would be 1,144 / 1,000 − 1 = 14.4%
        assertEquals(2, result.getCashFlowsCount());
        assertThat(result.getXirr()).isCloseTo(0.10, within(0.000001));
    }

    @Test
    void calculateXirr_whenTheEngineNamedNoFigureOrNoRowExists_readsTheEnteredChargeAndAddsMisc() {
        // Given — the buy's row has no figure (NO_SCHEDULE, ₹0): entered ₹15 + misc ₹5, −₹1,020 out; the sale has no row:
        // 10 × ₹112.40 = ₹1,124 − entered ₹2 = ₹1,122 in; 1,122 / 1,020 = 1.10
        String email = "test@example.com";
        TransactionEntity buy = trade("B1", TransactionType.BUY, 100.0, LocalDate.of(2025, 1, 1), 15.0, 5.0);
        TransactionEntity sell = trade("S1", TransactionType.SELL, 112.40, LocalDate.of(2026, 1, 1), 2.0, 0.0);
        when(transactionRepository.findRecordedInTradeOrder(email)).thenReturn(List.of(buy, sell));
        when(userChargeService.findForTransactions(eq(email), anyCollection())).thenReturn(Map.of(
                "B1", recordedCharge(ChargeResolution.NO_SCHEDULE, 0.0)));

        // When
        XirrResponse result = analyticsService.calculateXirr(UserMail.from(email), new XirrRequest());

        // Then
        assertThat(result.getXirr()).isCloseTo(0.10, within(0.000001));
    }

    @Test
    void getPortfolioSummary_whenUnknownCostLotIsOpen_listsStockAndExcludesItFromTotalInvested() {
        // Given — W-586c C5 / figure 7: open COMPLETE lot TCS (10 × ₹1,000 = ₹10,000) and UNKNOWN_COST lot INFY
        String email = "test@example.com";
        AssetEntity tcs = new AssetEntity();
        tcs.setStockCode("TCS");
        tcs.setPrice(1000.0);
        tcs.setQuantity(10.0);
        AssetEntity infy = new AssetEntity();
        infy.setStockCode("INFY");
        infy.setPrice(0.0);
        infy.setQuantity(150.0);
        infy.setCostEvidence(CostEvidence.UNKNOWN_COST);
        AccountHolderEntity own = new AccountHolderEntity();
        own.setId("own-id");
        when(portfolioRepository.findByEmail(email)).thenReturn(List.of(tcs, infy));
        when(transactionRepository.findRecordedInTradeOrder(email)).thenReturn(List.of());
        when(profitAndLossRepository.findAllByEmail(email)).thenReturn(List.of());
        when(accountHolders.own(email)).thenReturn(own);

        // When
        PortfolioSummaryResponse summary = analyticsService.getPortfolioSummary(UserMail.from(email));

        // Then
        assertMoney(10000.0, summary.getTotalInvested());
        assertThat(summary.getUnknownCostStocks()).containsExactly("INFY");
    }

    @Test
    void calculateXirr_whenUnknownCostOpeningLotIsOpen_leavesOutAndNamesStock() {
        // Given — W-586c figure 7: figure 1's open INFY lot beside a complete X buy/sell returning 10%
        String email = "test@example.com";
        TransactionEntity buy = trade("B1", TransactionType.BUY, 100.0, LocalDate.of(2025, 1, 1), 0.0, 0.0);
        TransactionEntity sell = trade("S1", TransactionType.SELL, 110.0, LocalDate.of(2026, 1, 1), 0.0, 0.0);
        AssetEntity infy = new AssetEntity();
        infy.setStockCode("INFY");
        infy.setQuantity(150.0);
        infy.setCostEvidence(CostEvidence.UNKNOWN_COST);
        when(transactionRepository.findRecordedInTradeOrder(email)).thenReturn(List.of(buy, sell));
        when(portfolioRepository.findByEmail(email)).thenReturn(List.of(infy));
        XirrRequest request = new XirrRequest();
        request.setCurrentPrices(List.of(new MarketPriceEntry("INFY", 1500.0)));

        // When
        XirrResponse result = analyticsService.calculateXirr(UserMail.from(email), request);

        // Then — INFY left out and named; X computes as before (10%)
        assertTrue(result.getConverged());
        assertFalse(result.getIncludesOpenPositions());
        assertEquals(2, result.getCashFlowsCount());
        assertThat(result.getXirr()).isCloseTo(0.10, within(0.000001));
        assertThat(result.getMessage()).contains("INFY");
    }

    @Test
    void calculateXirr_whenStatedOpeningSaleRowExists_leavesOutAndNamesStock() {
        // Given — W-586c C5: a stock whose sale row rests on STATED_OPENING has no cash flow for its opening cost
        String email = "test@example.com";
        TransactionEntity buyX = trade("B1", TransactionType.BUY, 100.0, LocalDate.of(2025, 1, 1), 0.0, 0.0);
        TransactionEntity sellX = trade("S1", TransactionType.SELL, 110.0, LocalDate.of(2026, 1, 1), 0.0, 0.0);
        TransactionEntity sellTcs = trade("S2", TransactionType.SELL, 1800.0, LocalDate.of(2025, 6, 1), 0.0, 0.0);
        sellTcs.setStockCode("TCS");
        TradeOutcomeEntity statedRow = new TradeOutcomeEntity();
        statedRow.setStockCode("TCS");
        statedRow.setCostEvidence(CostEvidence.STATED_OPENING);
        when(transactionRepository.findRecordedInTradeOrder(email)).thenReturn(List.of(buyX, sellX, sellTcs));
        when(portfolioRepository.findByEmail(email)).thenReturn(List.of());
        when(tradeOutcomeRepository.findByEmail(email)).thenReturn(List.of(statedRow));

        // When
        XirrResponse result = analyticsService.calculateXirr(UserMail.from(email), new XirrRequest());

        // Then — TCS's sale cash flow is left out and TCS is named; X stays at 10%
        assertTrue(result.getConverged());
        assertEquals(2, result.getCashFlowsCount());
        assertThat(result.getXirr()).isCloseTo(0.10, within(0.000001));
        assertThat(result.getMessage()).contains("TCS");
    }

    @Test
    void calculateXirr_whenTheSharesWereAllotted_countsWhatTheAllotmentCost() {
        // Given — 100 allotted at ₹100 on 2025-01-01, sold at ₹110 on 2026-01-01, 365 days, no charges
        String email = "test@example.com";
        TransactionEntity sale = trade("S1", TransactionType.SELL, 110.0, LocalDate.of(2026, 1, 1), 0.0, 0.0);
        sale.setQuantity(100.0);
        when(transactionRepository.findRecordedInTradeOrder(email)).thenReturn(List.of(sale));
        when(securityMovementRepository.findByEmailAndVoidedFalse(email))
                .thenReturn(List.of(credit("X", MovementReasonCode.IPO_CREDIT)));

        // When
        XirrResponse result = analyticsService.calculateXirr(UserMail.from(email), new XirrRequest());

        // Then — 11,000 / 10,000 − 1 = 10 %
        assertEquals(2, result.getCashFlowsCount());
        assertThat(result.getXirr()).isCloseTo(0.10, within(0.000001));
    }

    @Test
    void calculateXirr_whenWhatWasPaidIsNotRecorded_leavesTheStockOutAndNamesIt() {
        // Given — X bought and sold for 10 %; ESOPCO credited by an employer and partly sold
        String email = "test@example.com";
        TransactionEntity buyX = trade("B1", TransactionType.BUY, 100.0, LocalDate.of(2025, 1, 1), 0.0, 0.0);
        TransactionEntity sellX = trade("S1", TransactionType.SELL, 110.0, LocalDate.of(2026, 1, 1), 0.0, 0.0);
        TransactionEntity sellEsop = trade("S2", TransactionType.SELL, 900.0, LocalDate.of(2025, 6, 1), 0.0, 0.0);
        sellEsop.setStockCode("ESOPCO");
        when(transactionRepository.findRecordedInTradeOrder(email)).thenReturn(List.of(buyX, sellEsop, sellX));
        when(securityMovementRepository.findByEmailAndVoidedFalse(email))
                .thenReturn(List.of(credit("ESOPCO", MovementReasonCode.ESOP_CREDIT)));

        // When
        XirrResponse result = analyticsService.calculateXirr(UserMail.from(email), new XirrRequest());

        // Then
        assertEquals(2, result.getCashFlowsCount());
        assertThat(result.getXirr()).isCloseTo(0.10, within(0.000001));
        assertThat(result.getMessage()).contains("not recorded: ESOPCO.");
    }

    @Test
    void getPortfolioSummary_whenSharesArrivedWithoutATrade_countsThemApartFromTrades() {
        // Given — one allotment and one sale of it
        String email = "test@example.com";
        when(portfolioRepository.findByEmail(email)).thenReturn(List.of());
        when(profitAndLossRepository.findAllByEmail(email)).thenReturn(List.of());
        when(transactionRepository.findRecordedInTradeOrder(email))
                .thenReturn(List.of(trade("S1", TransactionType.SELL, 110.0, LocalDate.of(2026, 1, 1), 0.0, 0.0)));
        when(securityMovementRepository.findByEmailAndVoidedFalse(email))
                .thenReturn(List.of(credit("X", MovementReasonCode.IPO_CREDIT)));
        ownHolderIs(email, "own-holder");

        // When
        PortfolioSummaryResponse summary = analyticsService.getPortfolioSummary(UserMail.from(email));

        // Then
        assertEquals(1L, summary.getTotalTrades());
        assertEquals(0L, summary.getBuyTrades());
        assertEquals(1L, summary.getSellTrades());
        assertEquals(1L, summary.getMovementCredits());
    }

    /** 100 shares credited on 2025-01-01, ₹100 stated for each. */
    private static SecurityMovementEntity credit(String stockCode, MovementReasonCode reason) {
        SecurityMovementEntity credit = new SecurityMovementEntity();
        credit.setId("credit-" + stockCode);
        credit.setStockCode(stockCode);
        credit.setDirection(MovementDirection.CREDIT);
        credit.setReasonCode(reason);
        credit.setMovementDate(LocalDate.of(2025, 1, 1));
        credit.setQuantity(100.0);
        credit.setUnitCost(100.0);
        return credit;
    }

    private static TransactionEntity trade(String id, TransactionType type, double price, LocalDate date, double brokerCharges,
                                           double miscCharges) {
        TransactionEntity trade = new TransactionEntity();
        trade.setId(id);
        trade.setStockCode("X");
        trade.setTransactionType(type);
        trade.setPrice(price);
        trade.setQuantity(10.0);
        trade.setTransactionDate(date);
        trade.setBrokerCharges(brokerCharges);
        trade.setMiscCharges(miscCharges);
        return trade;
    }

    private static UserChargeEntity recordedCharge(ChargeResolution resolution, double totalCharges) {
        UserChargeEntity charge = new UserChargeEntity();
        charge.setResolution(resolution);
        charge.setTotalCharges(totalCharges);
        return charge;
    }
}
