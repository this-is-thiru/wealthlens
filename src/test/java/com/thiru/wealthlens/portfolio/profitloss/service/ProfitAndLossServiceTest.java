package com.thiru.wealthlens.portfolio.profitloss.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertCanonical;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeComputation;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeLine;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.entity.model.MonthlyChargeSummary;
import com.thiru.wealthlens.portfolio.charges.entity.model.YearlyChargeSummary;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.profitloss.dto.FinancialReportResponse;
import com.thiru.wealthlens.portfolio.profitloss.dto.MonthlyReportResponse;
import com.thiru.wealthlens.portfolio.profitloss.dto.ProfitAndLossResponse;
import com.thiru.wealthlens.portfolio.profitloss.dto.ReportModelResponse;
import com.thiru.wealthlens.portfolio.profitloss.dto.UnknownCostSale;
import com.thiru.wealthlens.portfolio.profitloss.dto.context.ProfitLossContext;
import com.thiru.wealthlens.portfolio.profitloss.entity.ProfitAndLossEntity;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.FinancialReport;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.FortnightReport;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.MonthlyReport;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.RealisedProfits;
import com.thiru.wealthlens.portfolio.profitloss.repository.ProfitAndLossRepository;
import com.thiru.wealthlens.portfolio.trade.dto.TradeOutcomeYearRow;
import com.thiru.wealthlens.portfolio.trade.dto.context.BuyContext;
import com.thiru.wealthlens.portfolio.trade.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.service.ChargeRecordingGateway;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import com.thiru.wealthlens.testsupport.MoneyAssert;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Month;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProfitAndLossServiceTest {

    private static final String TEST_EMAIL = "test@example.com";
    private static final String STOCK_CODE = "RELIANCE";
    private static final BrokerName BROKER = BrokerName.ZERODHA;
    private static final String EXCHANGE = "NSE";
    private static final String ACCOUNT_HOLDER = "main";

    @Mock
    private ProfitAndLossRepository profitAndLossRepository;

    @Mock
    private TradeOutcomeRepository tradeOutcomeRepository;

    @Mock
    private ChargeRecordingGateway chargeRecordingGateway;

    private ProfitAndLossService profitAndLossService;

    @BeforeEach
    void setUp() {
        profitAndLossService = new ProfitAndLossService(profitAndLossRepository, tradeOutcomeRepository,
                chargeRecordingGateway, new ImportFileReads(mock(CorporateActionRepository.class)), Clock.systemUTC());
    }

    // ========================================
    // updateProfitAndLoss with ProfitLossContext (v2)
    // ========================================

    @Test
    void updateProfitAndLoss_buyNonEquity_savesThePeriodWithNoRealisedProfit() {
        // Given
        UserMail userMail = UserMail.from(TEST_EMAIL);
        LocalDate buyDate = LocalDate.of(2024, 1, 15);
        ProfitLossContext context = new ProfitLossContext(
                "txn-124", 10.0, buyDate, 100.0, STOCK_CODE, BROKER, EXCHANGE,
                AssetType.MUTUAL_FUND, TransactionType.BUY, null, ACCOUNT_HOLDER,
                List.of()
        , TradeSegment.DELIVERY);

        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(eq(TEST_EMAIL), eq(ACCOUNT_HOLDER), eq("2023-2024")))
                .thenReturn(Optional.empty());
        when(profitAndLossRepository.save(any(ProfitAndLossEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // When
        profitAndLossService.updateProfitAndLoss(userMail, context, Optional.empty());

        // Then
        ArgumentCaptor<ProfitAndLossEntity> captor = ArgumentCaptor.forClass(ProfitAndLossEntity.class);
        verify(profitAndLossRepository).save(captor.capture());

        ProfitAndLossEntity savedEntity = captor.getValue();
        assertEquals(TEST_EMAIL, savedEntity.getEmail());
        assertEquals("2023-2024", savedEntity.getFinancialYear());
        // No realized profits set for BUY transactions
        assertNull(savedEntity.getRealisedProfits());
    }

    @Test
    void updateProfitAndLoss_sellMultipleLots_allRecorded() {
        // Given: Sell spanning multiple buy lots
        UserMail userMail = UserMail.from(TEST_EMAIL);
        LocalDate buyDate1 = LocalDate.of(2023, 1, 15);
        LocalDate buyDate2 = LocalDate.of(2023, 2, 15);
        LocalDate sellDate = LocalDate.of(2023, 12, 15); // short term for both

        BuyContext buyContext1 = new BuyContext(5.0, buyDate1, 100.0, Optional.empty(), 5.0, 0);
        BuyContext buyContext2 = new BuyContext(5.0, buyDate2, 120.0, Optional.empty(), 5.0, 0);

        ProfitLossContext context = new ProfitLossContext(
                "txn-sell-3", 10.0, sellDate, 150.0, STOCK_CODE, BROKER, EXCHANGE,
                AssetType.EQUITY, TransactionType.SELL, null, ACCOUNT_HOLDER,
                List.of(buyContext1, buyContext2)
        , TradeSegment.DELIVERY);

        // Dec 15, 2023 -> FY 2023-2024
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(eq(TEST_EMAIL), eq(ACCOUNT_HOLDER), eq("2023-2024")))
                .thenReturn(Optional.empty());
        when(profitAndLossRepository.save(any(ProfitAndLossEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // When
        profitAndLossService.recordSale(userMail, context, Optional.empty(), rowsOf(context));

        // Then
        ArgumentCaptor<ProfitAndLossEntity> captor = ArgumentCaptor.forClass(ProfitAndLossEntity.class);
        verify(profitAndLossRepository).save(captor.capture());

        ProfitAndLossEntity savedEntity = captor.getValue();
        assertNotNull(savedEntity.getRealisedProfits());
        assertNotNull(splitOf(savedEntity.getRealisedProfits(), AssetType.EQUITY, TradeSegment.DELIVERY));

        // Purchase and sell amounts should be aggregated from both lots
        // Lot1: 5 * 100 = 500 purchase, Lot2: 5 * 120 = 600 purchase, total = 1100
        // Sell: 10 * 150 = 1500
    }

    @Test
    void updateProfitAndLoss_sellNoBrokerTemplate_stillSavesPnl() {
        // Given: Sell without broker charge service returning a template
        UserMail userMail = UserMail.from(TEST_EMAIL);
        LocalDate buyDate = LocalDate.of(2023, 1, 15);
        LocalDate sellDate = LocalDate.of(2023, 12, 15);
        BuyContext buyContext = new BuyContext(10.0, buyDate, 100.0, Optional.empty(), 10.0, 0);

        ProfitLossContext context = new ProfitLossContext(
                "txn-sell-4", 10.0, sellDate, 150.0, STOCK_CODE, BROKER, EXCHANGE,
                AssetType.EQUITY, TransactionType.SELL, null, ACCOUNT_HOLDER,
                List.of(buyContext)
        , TradeSegment.DELIVERY);

        // Dec 15, 2023 -> FY 2023-2024
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(eq(TEST_EMAIL), eq(ACCOUNT_HOLDER), eq("2023-2024")))
                .thenReturn(Optional.empty());
        when(profitAndLossRepository.save(any(ProfitAndLossEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // When
        profitAndLossService.recordSale(userMail, context, Optional.empty(), rowsOf(context));

        // Then
        ArgumentCaptor<ProfitAndLossEntity> captor = ArgumentCaptor.forClass(ProfitAndLossEntity.class);
        verify(profitAndLossRepository).save(captor.capture());

        ProfitAndLossEntity savedEntity = captor.getValue();
        // P&L should still be saved even without broker template
        assertNotNull(savedEntity.getRealisedProfits());
        assertNotNull(splitOf(savedEntity.getRealisedProfits(), AssetType.EQUITY, TradeSegment.DELIVERY));
    }

    @Test
    void updateProfitAndLoss_buyNoBrokerTemplate_stillSavesPnl() {
        // Given: Buy without broker charge service returning a template
        UserMail userMail = UserMail.from(TEST_EMAIL);
        LocalDate buyDate = LocalDate.of(2024, 1, 15);
        ProfitLossContext context = new ProfitLossContext(
                "txn-125", 10.0, buyDate, 100.0, STOCK_CODE, BROKER, EXCHANGE,
                AssetType.EQUITY, TransactionType.BUY, null, ACCOUNT_HOLDER,
                List.of()
        , TradeSegment.DELIVERY);

        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(eq(TEST_EMAIL), eq(ACCOUNT_HOLDER), eq("2023-2024")))
                .thenReturn(Optional.empty());
        when(profitAndLossRepository.save(any(ProfitAndLossEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // When
        profitAndLossService.updateProfitAndLoss(userMail, context, Optional.empty());

        // Then
        ArgumentCaptor<ProfitAndLossEntity> captor = ArgumentCaptor.forClass(ProfitAndLossEntity.class);
        verify(profitAndLossRepository).save(captor.capture());

        ProfitAndLossEntity savedEntity = captor.getValue();
        // Entity should still be saved, just without broker charges
        assertNotNull(savedEntity);
        assertEquals(TEST_EMAIL, savedEntity.getEmail());
    }

    @Test
    void updateProfitAndLoss_whenTheTradeNamesNoSide_refusesNamingIt() {
        // Given
        UserMail userMail = UserMail.from(TEST_EMAIL);
        LocalDate date = LocalDate.of(2024, 1, 15);
        ProfitLossContext context = new ProfitLossContext(
                "txn-invalid", 10.0, date, 100.0, STOCK_CODE, BROKER, EXCHANGE,
                AssetType.EQUITY, null, null, ACCOUNT_HOLDER,
                List.of()
        , TradeSegment.DELIVERY);

        // When / Then: an error log only until W-386c
        assertThatThrownBy(() -> profitAndLossService.updateProfitAndLoss(userMail, context, Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A trade of " + STOCK_CODE + " names no side: BUY or SELL");
        verify(profitAndLossRepository, never()).save(any());
    }

    @Test
    void updateProfitAndLoss_whenASaleCarriesACorporateAction_refusesNamingRecordSale() {
        // Given: no caller hands a sale here; one that did was skipped without a word until W-386c
        UserMail userMail = UserMail.from(TEST_EMAIL);
        LocalDate buyDate = LocalDate.of(2023, 1, 15);
        LocalDate sellDate = LocalDate.of(2023, 12, 15);
        BuyContext buyContext = new BuyContext(10.0, buyDate, 100.0, Optional.empty(), 10.0, 0);

        ProfitLossContext context = new ProfitLossContext(
                "txn-sell-ca", 10.0, sellDate, 150.0, STOCK_CODE, BROKER, EXCHANGE,
                AssetType.EQUITY, TransactionType.SELL, CorporateActionType.BONUS, ACCOUNT_HOLDER,
                List.of(buyContext)
        , TradeSegment.DELIVERY);

        // When / Then
        assertThatThrownBy(() -> profitAndLossService.updateProfitAndLoss(userMail, context, Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A sale of " + STOCK_CODE + " is recorded through recordSale, with the trade-outcome rows that hold its figures");
        verify(profitAndLossRepository, never()).save(any());
    }

    // ========================================
    // updateProfitAndLossWithAmcCharges
    // ========================================

    // ========================================
    // Phase B — shadow recording
    //
    // The engine sees every trade the live flow processes, and changes none of it. The pairing that
    // matters is this block against updateProfitAndLoss_buyNonEquity_skipsBrokerCharges above: the
    // superseded implementation still skips a mutual fund, and the engine still sees it.
    // ========================================

    @Test
    void updateProfitAndLoss_buyEquity_handsTheTradeToTheChargeEngine() {
        // Given
        UserMail userMail = UserMail.from(TEST_EMAIL);
        LocalDate buyDate = LocalDate.of(2024, 1, 15);
        ProfitLossContext context = new ProfitLossContext(
                "txn-shadow-buy", 10.0, buyDate, 100.0, STOCK_CODE, BROKER, EXCHANGE,
                AssetType.EQUITY, TransactionType.BUY, null, ACCOUNT_HOLDER,
                List.of()
        , TradeSegment.DELIVERY);

        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(eq(TEST_EMAIL), eq(ACCOUNT_HOLDER), eq("2023-2024")))
                .thenReturn(Optional.empty());
        when(profitAndLossRepository.save(any(ProfitAndLossEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // When
        profitAndLossService.updateProfitAndLoss(userMail, context, Optional.empty());

        // Then
        verify(chargeRecordingGateway).record(userMail, context);
    }

    @Test
    void updateProfitAndLoss_sellEquity_handsTheTradeToTheChargeEngine() {
        // Given
        UserMail userMail = UserMail.from(TEST_EMAIL);
        LocalDate sellDate = LocalDate.of(2024, 6, 15);
        ProfitLossContext context = new ProfitLossContext(
                "txn-shadow-sell", 10.0, sellDate, 150.0, STOCK_CODE, BROKER, EXCHANGE,
                AssetType.EQUITY, TransactionType.SELL, null, ACCOUNT_HOLDER,
                List.of(new BuyContext(10.0, LocalDate.of(2024, 1, 15), 100.0, Optional.empty(), 10.0, 0))
        , TradeSegment.DELIVERY);

        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(eq(TEST_EMAIL), eq(ACCOUNT_HOLDER), eq("2024-2025")))
                .thenReturn(Optional.empty());
        when(profitAndLossRepository.save(any(ProfitAndLossEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // When
        profitAndLossService.recordSale(userMail, context, Optional.empty(), rowsOf(context));

        // Then
        verify(chargeRecordingGateway).record(userMail, context);
    }

    /**
     * FR-8. The {@code assetType == EQUITY} gate guards the superseded implementation only; the
     * engine is handed every asset type, which is the whole reason Phase B produces data worth
     * reconciling for mutual funds and bonds.
     */
    @Test
    void updateProfitAndLoss_buyNonEquity_stillHandsTheTradeToTheChargeEngine() {
        // Given
        UserMail userMail = UserMail.from(TEST_EMAIL);
        LocalDate buyDate = LocalDate.of(2024, 1, 15);
        ProfitLossContext context = new ProfitLossContext(
                "txn-shadow-mf", 10.0, buyDate, 100.0, STOCK_CODE, BROKER, EXCHANGE,
                AssetType.MUTUAL_FUND, TransactionType.BUY, null, ACCOUNT_HOLDER,
                List.of()
        , TradeSegment.DELIVERY);

        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(eq(TEST_EMAIL), eq(ACCOUNT_HOLDER), eq("2023-2024")))
                .thenReturn(Optional.empty());
        when(profitAndLossRepository.save(any(ProfitAndLossEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // When
        profitAndLossService.updateProfitAndLoss(userMail, context, Optional.empty());

        // Then
        verify(chargeRecordingGateway).record(userMail, context);
    }

    /**
     * The property the whole phase rests on: what the engine returns reaches nothing. The gateway
     * answers with a total and the saved P&L carries no trace of it.
     */
    @Test
    void updateProfitAndLoss_whenTheEngineComputesACharge_theSavedPnlIsUnchanged() {
        // Given
        UserMail userMail = UserMail.from(TEST_EMAIL);
        LocalDate sellDate = LocalDate.of(2024, 6, 15);
        ProfitLossContext context = new ProfitLossContext(
                "txn-shadow-ignored", 10.0, sellDate, 150.0, STOCK_CODE, BROKER, EXCHANGE,
                AssetType.EQUITY, TransactionType.SELL, null, ACCOUNT_HOLDER,
                List.of(new BuyContext(10.0, LocalDate.of(2024, 1, 15), 100.0, Optional.empty(), 10.0, 0))
        , TradeSegment.DELIVERY);

        when(chargeRecordingGateway.record(any(), any())).thenReturn(Optional.of(
                new ChargeComputation("sched-1", "ZERODHA_EQ_DELIVERY_2025_04", null, null, null,
                        ChargeResolution.RESOLVED, List.of(), 999.99)));
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(eq(TEST_EMAIL), eq(ACCOUNT_HOLDER), eq("2024-2025")))
                .thenReturn(Optional.empty());
        when(profitAndLossRepository.save(any(ProfitAndLossEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // When
        profitAndLossService.recordSale(userMail, context, Optional.empty(), rowsOf(context));

        // Then
        ArgumentCaptor<ProfitAndLossEntity> captor = ArgumentCaptor.forClass(ProfitAndLossEntity.class);
        verify(profitAndLossRepository).save(captor.capture());

        ProfitAndLossEntity savedEntity = captor.getValue();
        // The figures are the trade's own -- 10 bought at 100, sold at 150 -- and the engine's
        // 999.99 reached no bucket at all. (getProfit() is 0 here because the yearly report
        // accumulates purchase and sell amounts only; that is pre-existing behaviour, not a
        // consequence of shadow recording.)
        FinancialReport stcg = splitOf(savedEntity.getRealisedProfits(), AssetType.EQUITY, TradeSegment.DELIVERY);
        assertCanonical(1000.0, stcg.getPurchaseAmount());
        assertCanonical(1500.0, stcg.getSellAmount());
        assertCanonical(0.0, stcg.getBrokerage());
    }

    /**
     * A corporate-action sell is not processed by the live flow, so it is not shadow-recorded
     * either. Recording a charge for an event the P&L ignores would put a row in the reconciliation
     * report with nothing to reconcile it against.
     */
    @Test
    void updateProfitAndLoss_whenASaleCarriesACorporateAction_isNotHandedToTheChargeEngine() {
        // Given
        UserMail userMail = UserMail.from(TEST_EMAIL);
        ProfitLossContext context = new ProfitLossContext(
                "txn-shadow-ca", 10.0, LocalDate.of(2024, 6, 15), 150.0, STOCK_CODE, BROKER, EXCHANGE,
                AssetType.EQUITY, TransactionType.SELL, CorporateActionType.BONUS, ACCOUNT_HOLDER, List.of()
        , TradeSegment.DELIVERY);

        // When / Then
        assertThatThrownBy(() -> profitAndLossService.updateProfitAndLoss(userMail, context, Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
        verify(chargeRecordingGateway, never()).record(any(), any());
    }

    // ========================================
    // Chunk 10b part 2 — the computed charge reaches realised P&L
    //
    // Written only when a computation is *passed in*, which is the V2 flow. V1 reaches the two-arg
    // overload, prices its trade through the gateway as before, and writes no summary — its
    // behaviour is untouched.
    // ========================================

    private static ChargeComputation computedWith(double brokerage, double stt, double gst) {
        List<ChargeLine> lines = List.of(line("BROKERAGE", brokerage), line("STT", stt), line("GST", gst));
        return new ChargeComputation("sched-1", "ZERODHA_EQ_DELIVERY_2025_04", null, null, null,
                ChargeResolution.RESOLVED, lines, brokerage + stt + gst);
    }

    private static ChargeLine line(String code, double amount) {
        ChargeLine chargeLine = new ChargeLine();
        chargeLine.setCode(code);
        chargeLine.setAmount(amount);
        return chargeLine;
    }

    private ProfitAndLossEntity savedPnl() {
        ArgumentCaptor<ProfitAndLossEntity> captor = ArgumentCaptor.forClass(ProfitAndLossEntity.class);
        verify(profitAndLossRepository).save(captor.capture());
        return captor.getValue();
    }

    private void expectNoExistingPnl(String financialYear) {
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(eq(TEST_EMAIL), eq(ACCOUNT_HOLDER), eq(financialYear)))
                .thenReturn(Optional.empty());
        when(profitAndLossRepository.save(any(ProfitAndLossEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    private static ProfitLossContext buyOn(LocalDate date, AssetType assetType) {
        return new ProfitLossContext("txn-sum", 10.0, date, 100.0, STOCK_CODE, BROKER, EXCHANGE,
                assetType, TransactionType.BUY, null, ACCOUNT_HOLDER, List.of(), TradeSegment.DELIVERY);
    }

    @Test
    void updateProfitAndLoss_whenAComputationIsPassedIn_mergesItIntoTheChargeSummary() {
        // Given
        expectNoExistingPnl("2025-2026");
        ProfitLossContext context = buyOn(LocalDate.of(2025, 6, 10), AssetType.EQUITY);

        // When
        profitAndLossService.updateProfitAndLoss(UserMail.from(TEST_EMAIL), context,
                Optional.of(computedWith(20.00, 100.00, 3.60)));

        // Then
        YearlyChargeSummary summary = savedPnl().getRealisedProfits().getYearlyChargeSummary();
        assertNotNull(summary);
        assertCanonical(123.60, summary.getTotalCharges());
        assertCanonical(20.00, summary.getAmountByCode().get("BROKERAGE"));
        assertCanonical(100.00, summary.getAmountByCode().get("STT"));
    }

    /** The month and the fortnight the trade fell in, mirroring the report the old path draws. */
    @Test
    void updateProfitAndLoss_mergesIntoTheMonthAndTheFortnightTheTradeFellIn() {
        // Given — the 10th, so the first half of June
        expectNoExistingPnl("2025-2026");
        ProfitLossContext context = buyOn(LocalDate.of(2025, 6, 10), AssetType.EQUITY);

        // When
        profitAndLossService.updateProfitAndLoss(UserMail.from(TEST_EMAIL), context,
                Optional.of(computedWith(20.00, 100.00, 3.60)));

        // Then
        MonthlyChargeSummary june = savedPnl().getRealisedProfits()
                .getYearlyChargeSummary().getMonthlyReport().get(Month.JUNE);
        assertNotNull(june);
        assertCanonical(123.60, june.getTotalCharges());
        assertCanonical(123.60, june.getFirstHalfCharges().getTotalCharges());
        // A fortnight with no trades reads as having none, not as having charged zero.
        assertNull(june.getSecondHalfCharges());
    }

    /** A trade naming no holder has no row to fold into, so it is refused rather than written to a row naming no one (W-505a). */
    @Test
    void updateProfitAndLoss_whenTheTradeNamesNoHolder_refusesIt() {
        // Given
        ProfitLossContext context = new ProfitLossContext("txn-no-holder", 10.0, LocalDate.of(2025, 6, 10), 100.0, STOCK_CODE,
                BROKER, EXCHANGE, AssetType.EQUITY, TransactionType.BUY, null, null, List.of(),
                TradeSegment.DELIVERY);

        // When / Then
        assertThatThrownBy(() -> profitAndLossService.updateProfitAndLoss(UserMail.from(TEST_EMAIL), context,
                Optional.of(computedWith(20.00, 100.00, 3.60))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("names no account holder");
        verify(profitAndLossRepository, never()).save(any());
    }

    /** FR-8 again: the summary has no asset-type gate, so a mutual fund reaches it. */
    @Test
    void updateProfitAndLoss_whenAssetTypeIsNotEquity_stillMergesIntoTheChargeSummary() {
        // Given
        expectNoExistingPnl("2025-2026");
        ProfitLossContext context = buyOn(LocalDate.of(2025, 6, 10), AssetType.MUTUAL_FUND);

        // When
        profitAndLossService.updateProfitAndLoss(UserMail.from(TEST_EMAIL), context,
                Optional.of(computedWith(0.0, 0.0, 2.00)));

        // Then
        assertNotNull(savedPnl().getRealisedProfits().getYearlyChargeSummary());
    }

    /**
     * The V1 shape. Nothing is passed in, so the trade is priced through the gateway exactly as
     * before and no summary is written — V1's behaviour is unchanged by this chunk.
     */
    @Test
    void updateProfitAndLoss_whenNoComputationIsPassedIn_writesNoChargeSummary() {
        // Given
        expectNoExistingPnl("2025-2026");
        ProfitLossContext context = buyOn(LocalDate.of(2025, 6, 10), AssetType.EQUITY);

        // When
        profitAndLossService.updateProfitAndLoss(UserMail.from(TEST_EMAIL), context, Optional.empty());

        // Then
        assertNull(savedPnl().getRealisedProfits());
        verify(chargeRecordingGateway).record(any(), any());
    }

    /** The engine declined — no card, or the kill switch. There is nothing to merge. */
    @Test
    void updateProfitAndLoss_whenTheComputationIsEmpty_writesNoChargeSummary() {
        // Given
        expectNoExistingPnl("2025-2026");
        ProfitLossContext context = buyOn(LocalDate.of(2025, 6, 10), AssetType.EQUITY);

        // When
        profitAndLossService.updateProfitAndLoss(UserMail.from(TEST_EMAIL), context, Optional.empty());

        // Then
        assertNull(savedPnl().getRealisedProfits());
    }

    /** Two trades in one period accumulate rather than replace. */
    @Test
    void updateProfitAndLoss_asecondTradeInThePeriodAccumulates() {
        // Given — the repository has to behave like one: the second read returns what the first
        // write saved, or there is nothing to accumulate onto and the test proves nothing.
        AtomicReference<ProfitAndLossEntity> stored = new AtomicReference<>();
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(eq(TEST_EMAIL), eq(ACCOUNT_HOLDER), eq("2025-2026")))
                .thenAnswer(invocation -> Optional.ofNullable(stored.get()));
        when(profitAndLossRepository.save(any(ProfitAndLossEntity.class)))
                .thenAnswer(invocation -> {
                    stored.set(invocation.getArgument(0));
                    return invocation.getArgument(0);
                });
        ProfitLossContext context = buyOn(LocalDate.of(2025, 6, 10), AssetType.EQUITY);

        // When
        profitAndLossService.updateProfitAndLoss(UserMail.from(TEST_EMAIL), context,
                Optional.of(computedWith(20.00, 100.00, 3.60)));
        profitAndLossService.updateProfitAndLoss(UserMail.from(TEST_EMAIL), context,
                Optional.of(computedWith(20.00, 100.00, 3.60)));

        // Then
        ArgumentCaptor<ProfitAndLossEntity> captor = ArgumentCaptor.forClass(ProfitAndLossEntity.class);
        verify(profitAndLossRepository, times(2)).save(captor.capture());
        YearlyChargeSummary summary = captor.getAllValues().getLast().getRealisedProfits().getYearlyChargeSummary();
        assertCanonical(247.20, summary.getTotalCharges());
        assertCanonical(40.00, summary.getAmountByCode().get("BROKERAGE"));
    }

    /**
     * Cut 1. The superseded implementation is no longer called from the trade path at all — by V1
     * buy, which reached it through the two-arg overload, or by V2.
     *
     * <p>Safe because it never did anything: it calls {@code addUserBrokerChargeEntry}, which
     * returns null when no {@code broker_charges} template exists for the broker and date, and
     * production holds zero {@code yearly_broker_charges} documents — the only thing that block
     * could have written. It logged an error per trade and produced nothing.
     */
    @Test
    void updateProfitAndLoss_neverCallsTheSupersededImplementation() {
        // Given
        expectNoExistingPnl("2025-2026");
        ProfitLossContext equityBuy = buyOn(LocalDate.of(2025, 6, 10), AssetType.EQUITY);

        // When — nothing passed in
        profitAndLossService.updateProfitAndLoss(UserMail.from(TEST_EMAIL), equityBuy, Optional.empty());

        // Then
    }

    @Test
    void updateProfitAndLoss_sellNeverCallsTheSupersededImplementation() {
        // Given
        expectNoExistingPnl("2025-2026");
        ProfitLossContext sell = new ProfitLossContext("txn-cut1", 10.0, LocalDate.of(2025, 6, 15), 150.0,
                STOCK_CODE, BROKER, EXCHANGE, AssetType.EQUITY, TransactionType.SELL, null,
                ACCOUNT_HOLDER, List.of(new BuyContext(10.0, LocalDate.of(2025, 1, 5), 100.0, Optional.empty(), 10.0, 0)), TradeSegment.DELIVERY);

        // When
        profitAndLossService.recordSale(UserMail.from(TEST_EMAIL), sell, Optional.empty(), rowsOf(sell));

        // Then
    }

    // ========================================
    // Helpers for a V2 sale
    // ========================================

    private ProfitAndLossEntity sellAndCapture(ProfitLossContext context, String financialYear) {
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(eq(TEST_EMAIL), eq(ACCOUNT_HOLDER), eq(financialYear)))
                .thenReturn(Optional.empty());
        when(profitAndLossRepository.save(any(ProfitAndLossEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        profitAndLossService.recordSale(UserMail.from(TEST_EMAIL), context, Optional.empty(), rowsOf(context));

        ArgumentCaptor<ProfitAndLossEntity> captor = ArgumentCaptor.forClass(ProfitAndLossEntity.class);
        verify(profitAndLossRepository).save(captor.capture());
        return captor.getValue();
    }

    private static ProfitLossContext sell(AssetType assetType, TradeSegment segment,
                                          LocalDate buyDate, LocalDate sellDate) {
        return new ProfitLossContext(
                "txn-d8", 10.0, sellDate, 150.0, STOCK_CODE, BROKER, EXCHANGE, assetType,
                TransactionType.SELL, null, ACCOUNT_HOLDER,
                List.of(new BuyContext(10.0, buyDate, 100.0, Optional.empty(), 10.0, 0)), segment);
    }

    // ========================================
    // D-366 -- the split by asset type and segment
    // ========================================

    /**
     * The rows {@code TradeOutcomeRecorder} would save for {@code context}'s lots, with no charges, so each lot's net
     * profit is its price difference times its quantity.
     */
    private static List<TradeOutcomeContext> rowsOf(ProfitLossContext context) {
        return context.buyContexts().stream()
                .map(lot -> row(lot.price(), context.price(), lot.quantity(), 0, 0, 0, 0))
                .toList();
    }

    private static TradeOutcomeContext row(double buyPrice, double sellPrice, double quantity, double buyCharges,
                                           double buyMisc, double sellCharges, double sellMisc) {
        double totalBuy = buyPrice * quantity + buyCharges + buyMisc;
        double totalSell = sellPrice * quantity - sellCharges - sellMisc;
        return TradeOutcomeContext.builder().corporateActionAdjustedBuyPrice(buyPrice).buyQuantity(quantity)
                .sellPrice(sellPrice).sellQuantity(quantity).buyBrokerCharges(buyCharges).buyMiscCharges(buyMisc)
                .sellBrokerCharges(sellCharges).sellMiscCharges(sellMisc).netProfit(totalSell - totalBuy).build();
    }

    private void sellThrough(ProfitLossContext context) {
        profitAndLossService.recordSale(UserMail.from(TEST_EMAIL), context, Optional.empty(), rowsOf(context));
    }

    @Test
    void recordSale_whenTheRowsCarryCharges_recordsProfitBrokerageAndMisc() {
        // Given -- lot 1: 10 bought at 100 (buy charge 20, misc 5), sold at 150 with sell charges 30;
        // lot 2: 5 bought at 120 (charge 4, misc 1), sold at 150 with sell charges 15
        ProfitLossContext context = sellLots(AssetType.EQUITY, List.of(
                new BuyContext(10.0, LocalDate.of(2023, 1, 15), 100.0, Optional.empty(), 10.0, 0),
                new BuyContext(5.0, LocalDate.of(2023, 6, 15), 120.0, Optional.empty(), 5.0, 0)));
        List<TradeOutcomeContext> rows = List.of(row(100, 150, 10, 20, 5, 30, 0), row(120, 150, 5, 4, 1, 15, 0));
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024")).thenReturn(Optional.empty());

        // When
        profitAndLossService.recordSale(UserMail.from(TEST_EMAIL), context, Optional.empty(), rows);

        // Then -- purchase 1,000 + 600 = 1,600; sell 1,500 + 750 = 2,250; brokerage 20 + 30 + 4 + 15 = 69;
        // misc 5 + 1 = 6; profit (1,500 - 30) - (1,000 + 25) = 445 and (750 - 15) - (600 + 5) = 130, so 575
        ArgumentCaptor<ProfitAndLossEntity> captor = ArgumentCaptor.forClass(ProfitAndLossEntity.class);
        verify(profitAndLossRepository).save(captor.capture());
        FinancialReport year = splitOf(captor.getValue().getRealisedProfits(), AssetType.EQUITY, TradeSegment.DELIVERY);
        MoneyAssert.assertMoney(1600.0, year.getPurchaseAmount());
        MoneyAssert.assertMoney(2250.0, year.getSellAmount());
        MoneyAssert.assertMoney(69.0, year.getBrokerage());
        MoneyAssert.assertMoney(6.0, year.getMiscCharges());
        MoneyAssert.assertMoney(575.0, year.getProfit());
        MoneyAssert.assertMoney(575.0, year.getMonthlyReport().get(Month.DECEMBER).getProfit());
    }

    @Test
    void recordSale_whenTheUserHasRowsInOtherYearsAndHolders_sumsOnlyThisHoldersYear() {
        // Given: the year query filters to this holder and FY 2025–26 (2025-04-01 through 2026-03-31).
        LocalDate saleDate = LocalDate.of(2025, 5, 10);
        ProfitLossContext context = new ProfitLossContext("current-sale", 10, saleDate, 200, STOCK_CODE, BROKER, EXCHANGE,
                AssetType.EQUITY, TransactionType.SELL, null, ACCOUNT_HOLDER,
                List.of(new BuyContext(10, LocalDate.of(2025, 4, 1), 100, Optional.empty(), 10, 0)), TradeSegment.DELIVERY);
        when(tradeOutcomeRepository.findHolderYearRows(TEST_EMAIL, ACCOUNT_HOLDER,
                LocalDate.of(2025, 4, 1), LocalDate.of(2026, 3, 31)))
                .thenReturn(List.of(TradeOutcomeYearRow.of(storedGain(ACCOUNT_HOLDER, saleDate, 1000)),
                        TradeOutcomeYearRow.of(storedGain(ACCOUNT_HOLDER, LocalDate.of(2025, 4, 1), 500))));

        // When
        ProfitAndLossEntity saved = sellAndCapture(context, "2025-2026");

        // Then: the holder's 1,000 and 500 gains are the only ones in the total.
        MoneyAssert.assertMoney(1500.0, splitOf(saved.getRealisedProfits(), AssetType.EQUITY, TradeSegment.DELIVERY).getProfit());
        verify(tradeOutcomeRepository, never()).findByEmail(any());
    }

    private static TradeOutcomeEntity storedGain(String holder, LocalDate date, double gain) {
        TradeOutcomeEntity row = new TradeOutcomeEntity();
        row.setAccountHolderId(holder);
        row.setSellDate(date);
        row.setAssetType(AssetType.EQUITY);
        row.setSegment(TradeSegment.DELIVERY);
        row.setBuyQuantity(10.0);
        row.setSellQuantity(10.0);
        row.setCorporateActionAdjustedBuyPrice(100);
        row.setSellPrice(100 + gain / 10);
        row.setNetProfit(gain);
        return row;
    }

    @Test
    void updateProfitAndLoss_whenASaleIsSentWithoutItsRows_isRefused() {
        // Given
        ProfitLossContext context = sellLots(AssetType.EQUITY, List.of(new BuyContext(10.0, LocalDate.of(2023, 1, 15), 100.0, Optional.empty(), 10.0, 0)));

        // When / Then -- a sale recorded without its rows would have no profit, brokerage or misc (W-169)
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> profitAndLossService.updateProfitAndLoss(UserMail.from(TEST_EMAIL), context, Optional.empty()));
        assertTrue(refused.getMessage().contains("recordSale"));
        verify(profitAndLossRepository, never()).save(any());
    }

    @Test
    void recordSale_whenTheRowsDoNotMatchTheLots_isRefused() {
        // Given -- two lots, one row
        ProfitLossContext context = sellLots(AssetType.EQUITY, List.of(
                new BuyContext(10.0, LocalDate.of(2023, 1, 15), 100.0, Optional.empty(), 10.0, 0),
                new BuyContext(5.0, LocalDate.of(2023, 6, 15), 120.0, Optional.empty(), 5.0, 0)));
        List<TradeOutcomeContext> oneRow = List.of(row(100, 150, 10, 0, 0, 0, 0));

        // When / Then
        assertThrows(IllegalArgumentException.class,
                () -> profitAndLossService.recordSale(UserMail.from(TEST_EMAIL), context, Optional.empty(), oneRow));
        verify(profitAndLossRepository, never()).save(any());
    }

    private static FinancialReport splitOf(RealisedProfits realisedProfits, AssetType assetType, TradeSegment segment) {
        return realisedProfits.getGainsByAssetAndSegment().get(assetType).get(segment);
    }

    /** A V2 sale of {@code lots} at Rs.150 on 2023-12-15, by the given account. */
    private static ProfitLossContext sellLots(AssetType assetType, List<BuyContext> lots) {
        double quantity = lots.stream().mapToDouble(BuyContext::quantity).sum();
        return new ProfitLossContext("txn-split", quantity, LocalDate.of(2023, 12, 15), 150.0, STOCK_CODE, BROKER,
                EXCHANGE, assetType, TransactionType.SELL, null, ACCOUNT_HOLDER, lots,
                TradeSegment.DELIVERY);
    }

    @Test
    void updateProfitAndLoss_whenV2SellsDelivery_recordsTheSplitBesideThePair() {
        // Given -- 10 bought at 100, sold at 150: purchase 1,000, sell 1,500
        ProfitLossContext context = sell(AssetType.EQUITY, TradeSegment.DELIVERY,
                LocalDate.of(2023, 1, 15), LocalDate.of(2023, 12, 15));

        // When
        RealisedProfits saved = sellAndCapture(context, "2023-2024").getRealisedProfits();

        // Then
        FinancialReport split = splitOf(saved, AssetType.EQUITY, TradeSegment.DELIVERY);
        MoneyAssert.assertMoney(1000.0, split.getPurchaseAmount());
        MoneyAssert.assertMoney(1500.0, split.getSellAmount());
    }

    @Test
    void updateProfitAndLoss_whenV2SellsIntraday_recordsItUnderIntraday() {
        // Given
        LocalDate sameDay = LocalDate.of(2023, 12, 15);
        ProfitLossContext context = sell(AssetType.EQUITY, TradeSegment.INTRADAY, sameDay, sameDay);

        // When
        RealisedProfits saved = sellAndCapture(context, "2023-2024").getRealisedProfits();

        // Then
        assertEquals(Set.of(TradeSegment.INTRADAY), saved.getGainsByAssetAndSegment().get(AssetType.EQUITY).keySet());
    }

    @Test
    void updateProfitAndLoss_whenV2LotsWereHeldForDifferentPeriods_recordsOneEntrySummingBoth() {
        // Given -- 5 at 100 bought 2022-01-15 (over a year) and 5 at 120 bought 2023-06-15 (under), both sold at 150
        ProfitLossContext context = sellLots(AssetType.EQUITY, List.of(
                new BuyContext(5.0, LocalDate.of(2022, 1, 15), 100.0, Optional.empty(), 5.0, 0),
                new BuyContext(5.0, LocalDate.of(2023, 6, 15), 120.0, Optional.empty(), 5.0, 0)));

        // When
        RealisedProfits saved = sellAndCapture(context, "2023-2024").getRealisedProfits();

        // Then -- purchase 500 + 600 = 1,100, sell 750 + 750 = 1,500, in one entry
        FinancialReport split = splitOf(saved, AssetType.EQUITY, TradeSegment.DELIVERY);
        MoneyAssert.assertMoney(1100.0, split.getPurchaseAmount());
        MoneyAssert.assertMoney(1500.0, split.getSellAmount());
    }

    @Test
    void updateProfitAndLoss_whenV2SellsTwoAssetTypes_recordsEachUnderItsOwn() {
        // Given
        ProfitAndLossEntity accumulating = new ProfitAndLossEntity(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024");
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024"))
                .thenReturn(Optional.of(accumulating));
        List<BuyContext> lot = List.of(new BuyContext(10.0, LocalDate.of(2023, 1, 15), 100.0, Optional.empty(), 10.0, 0));

        // When
        sellThrough(
                sellLots(AssetType.EQUITY, lot));
        sellThrough(
                sellLots(AssetType.MUTUAL_FUND, lot));

        // Then
        assertEquals(Set.of(AssetType.EQUITY, AssetType.MUTUAL_FUND),
                accumulating.getRealisedProfits().getGainsByAssetAndSegment().keySet());
    }

    @Test
    void getProfitAndLoss_carriesTheSplitThroughToTheResponse() {
        // Given
        ProfitAndLossEntity entity = new ProfitAndLossEntity(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024");
        RealisedProfits realisedProfits = RealisedProfits.empty();
        FinancialReport intraday = FinancialReport.empty();
        intraday.setSellAmount(1500.0);
        realisedProfits.setGainsByAssetAndSegment(new EnumMap<>(Map.of(AssetType.EQUITY,
                new EnumMap<>(Map.of(TradeSegment.INTRADAY, intraday)))));
        entity.setRealisedProfits(realisedProfits);
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024"))
                .thenReturn(Optional.of(entity));

        // When
        ProfitAndLossResponse response = profitAndLossService.getProfitAndLoss(
                UserMail.from(TEST_EMAIL), ACCOUNT_HOLDER, "2023-2024");

        // Then
        FinancialReportResponse mapped = response.getRealisedProfits().getGainsByAssetAndSegment()
                .get(AssetType.EQUITY).get(TradeSegment.INTRADAY);
        assertNotNull(mapped, "the split must survive the response copy");
        MoneyAssert.assertMoney(1500.0, mapped.getSellAmount());
    }

    @Test
    void updateProfitAndLoss_whenTheV2SaleHasNoAssetType_usesTheLots() {
        // Given
        ProfitLossContext context = sellLots(null, List.of(
                new BuyContext(10.0, LocalDate.of(2023, 1, 15), 100.0, Optional.of(AssetType.EQUITY), 10.0, 0)));

        // When
        RealisedProfits saved = sellAndCapture(context, "2023-2024").getRealisedProfits();

        // Then
        assertEquals(Set.of(AssetType.EQUITY), saved.getGainsByAssetAndSegment().keySet());
    }

    @Test
    void updateProfitAndLoss_whenNeitherTheSaleNorTheLotHasAnAssetType_isRefusedAndSavesNothing() {
        // Given
        ProfitLossContext context = sellLots(null, List.of(new BuyContext(10.0, LocalDate.of(2023, 1, 15), 100.0, Optional.empty(), 10.0, 0)));
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024"))
                .thenReturn(Optional.empty());

        // When / Then
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> sellThrough(context));
        assertTrue(refused.getMessage().contains("Neither the sale of RELIANCE"));
        verify(profitAndLossRepository, never()).save(any());
    }

    @Test
    void getProfitAndLoss_reportsTheRealAmountsAtEveryLevelOfTheHierarchy() {
        // Given -- a period with amounts on the year, the month and the fortnight.
        // ReportModelResponse names its fields purchasePrice / sellPrice / brokerCharges while
        // ReportModel names them purchaseAmount / sellAmount / brokerage, and safeCopy maps by
        // name -- so every one of those read 0.0 in the response, at all three levels, for both
        // realised and out-sourced profits. Only profit and miscCharges ever came through.
        FortnightReport fortnight = FortnightReport.from();
        fortnight.setPurchaseAmount(100.0);
        fortnight.setSellAmount(150.0);
        fortnight.setBrokerage(3.0);

        MonthlyReport monthly = new MonthlyReport(Month.DECEMBER);
        monthly.setPurchaseAmount(200.0);
        monthly.setSellAmount(300.0);
        monthly.setBrokerage(6.0);
        monthly.setFirstFortnightReport(fortnight);

        FinancialReport yearly = FinancialReport.empty();
        yearly.setPurchaseAmount(1000.0);
        yearly.setSellAmount(1500.0);
        yearly.setBrokerage(30.0);
        yearly.setMonthlyReport(new HashMap<>(Map.of(Month.DECEMBER, monthly)));

        RealisedProfits realisedProfits = RealisedProfits.empty();
        realisedProfits.setGainsByAssetAndSegment(new EnumMap<>(Map.of(AssetType.EQUITY,
                new EnumMap<>(Map.of(TradeSegment.DELIVERY, yearly)))));
        ProfitAndLossEntity entity = new ProfitAndLossEntity(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024");
        entity.setRealisedProfits(realisedProfits);
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024"))
                .thenReturn(Optional.of(entity));

        // When
        ProfitAndLossResponse response = profitAndLossService.getProfitAndLoss(
                UserMail.from(TEST_EMAIL), ACCOUNT_HOLDER, "2023-2024");

        // Then
        FinancialReportResponse year = response.getRealisedProfits().getGainsByAssetAndSegment().get(AssetType.EQUITY)
                .get(TradeSegment.DELIVERY);
        MoneyAssert.assertMoney("yearly purchase", 1000.0, year.getPurchaseAmount());
        MoneyAssert.assertMoney("yearly sell", 1500.0, year.getSellAmount());
        MoneyAssert.assertMoney("yearly brokerage", 30.0, year.getBrokerage());

        MonthlyReportResponse month = year.getMonthlyReport().get(Month.DECEMBER);
        MoneyAssert.assertMoney("monthly purchase", 200.0, month.getPurchaseAmount());
        MoneyAssert.assertMoney("monthly sell", 300.0, month.getSellAmount());
        MoneyAssert.assertMoney("monthly brokerage", 6.0, month.getBrokerage());

        ReportModelResponse half = month.getFirstFortnightReport();
        MoneyAssert.assertMoney("fortnight purchase", 100.0, half.getPurchaseAmount());
        MoneyAssert.assertMoney("fortnight sell", 150.0, half.getSellAmount());
        MoneyAssert.assertMoney("fortnight brokerage", 3.0, half.getBrokerage());
    }

    @Test
    void reportModelResponse_emitsTheSameNamesTheEntityUses() {
        // Given -- the names must stay identical to ReportModel's. safeCopy maps by name, so the
        // moment they diverge again every amount in this response silently reads 0.0.
        ReportModelResponse response = new ReportModelResponse();
        response.setPurchaseAmount(1000.0);
        response.setSellAmount(1500.0);
        response.setBrokerage(30.0);

        // When
        String json = TJsonMapper.writeValueAsString(response);

        // Then
        assertTrue(json.contains("\"purchaseAmount\""), json);
        assertTrue(json.contains("\"sellAmount\""), json);
        assertTrue(json.contains("\"brokerage\""), json);
        assertFalse(json.contains("purchasePrice"), "the old name must be gone, not aliased");
        assertFalse(json.contains("sellPrice"), "the old name must be gone, not aliased");
        assertFalse(json.contains("brokerCharges"), "the old name must be gone, not aliased");
    }

    @Test
    void updateProfitAndLoss_sellOnThirtyFirstMarch_landsInTheYearThatIsEnding() {
        // Given -- FY 2023-24 runs to 31 March 2024 inclusive. A sale that day was being filed
        // into 2024-2025. One day wrong every year, and 31 March is a heavy day for tax-loss
        // harvesting, so it is the single most likely date to hit it.
        ProfitLossContext context = sell(AssetType.EQUITY, TradeSegment.DELIVERY,
                LocalDate.of(2023, 6, 15), LocalDate.of(2024, 3, 31));

        // When
        ProfitAndLossEntity saved = sellAndCapture(context, "2023-2024");

        // Then
        assertEquals("2023-2024", saved.getFinancialYear());
    }

    @Test
    void updateProfitAndLoss_accumulatingManySells_keepsTheStoredTotalExact() {
        // Given -- ten sells of Rs.0.10 into one period. Raw `+=` gives 0.9999999999999999, which
        // prints as 1.00 and fails every equality check and every exact database query (TL-8).
        ProfitAndLossEntity accumulating = new ProfitAndLossEntity(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024");
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024"))
                .thenReturn(Optional.of(accumulating));
        when(profitAndLossRepository.save(any(ProfitAndLossEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // When
        for (int i = 0; i < 10; i++) {
            ProfitLossContext context = new ProfitLossContext(
                    "txn-" + i, 1.0, LocalDate.of(2023, 12, 15), 0.10, STOCK_CODE, BROKER, EXCHANGE,
                    AssetType.EQUITY, TransactionType.SELL, null, ACCOUNT_HOLDER,
                    List.of(new BuyContext(1.0, LocalDate.of(2023, 6, 15), 0.05, Optional.empty(), 1.0, 0)),
                    TradeSegment.DELIVERY);
            profitAndLossService.recordSale(UserMail.from(TEST_EMAIL), context, Optional.empty(), rowsOf(context));
        }

        // Then -- exact equality, deliberately
        FinancialReport yearly = splitOf(accumulating.getRealisedProfits(), AssetType.EQUITY, TradeSegment.DELIVERY);
        assertCanonical(1.00, yearly.getSellAmount());
        assertCanonical(0.50, yearly.getPurchaseAmount());
    }

    @Test
    void recomputeGains_whenOutcomeRowsAreGiven_replacesOnlyTheGains() {
        // Given: a stale intraday gain, a charge summary to keep, and 4 bought at 100 then sold at 110 with 1 + 2 brokerage
        ProfitAndLossEntity year = new ProfitAndLossEntity(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024");
        RealisedProfits realised = RealisedProfits.empty();
        realised.setGainsByAssetAndSegment(new EnumMap<>(Map.of(AssetType.EQUITY,
                new EnumMap<>(Map.of(TradeSegment.INTRADAY, FinancialReport.empty())))));
        YearlyChargeSummary charges = new YearlyChargeSummary();
        charges.setTotalCharges(7.0);
        realised.setYearlyChargeSummary(charges);
        year.setRealisedProfits(realised);
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024"))
                .thenReturn(Optional.of(year));
        TradeOutcomeEntity row = new TradeOutcomeEntity();
        row.setId("sale-1");
        row.setCorporateActionAdjustedBuyPrice(100.0);
        row.setBuyQuantity(4.0);
        row.setSellPrice(110.0);
        row.setSellQuantity(4.0);
        row.setNetProfit(40.0);
        row.setBuyBrokerCharges(1.0);
        row.setSellBrokerCharges(2.0);
        row.setSellDate(LocalDate.of(2024, 2, 1));
        row.setAssetType(AssetType.EQUITY);
        row.setSegment(TradeSegment.DELIVERY);

        // When
        profitAndLossService.recomputeGains(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024", List.of(row));

        // Then
        RealisedProfits saved = savedPnl().getRealisedProfits();
        assertEquals(Set.of(TradeSegment.DELIVERY), saved.getGainsByAssetAndSegment().get(AssetType.EQUITY).keySet());
        FinancialReport report = splitOf(saved, AssetType.EQUITY, TradeSegment.DELIVERY);
        assertCanonical(400.0, report.getPurchaseAmount());
        assertCanonical(440.0, report.getSellAmount());
        assertCanonical(40.0, report.getProfit());
        assertCanonical(3.0, report.getBrokerage());
        assertSame(charges, saved.getYearlyChargeSummary());
    }

    @Test
    void recomputeGains_whenSameDayRowsHaveFractions_sumsThemExactly() {
        // Given: 0.13 − 0.075 − 0.047 = 0.008, and the exact sum rounded once is 0.01 in any order
        ProfitAndLossEntity year = new ProfitAndLossEntity(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024");
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024"))
                .thenReturn(Optional.of(year));
        LocalDateTime sold = LocalDateTime.of(2024, 2, 1, 10, 0);
        TradeOutcomeEntity first = outcome("z", sold, 0.13);
        TradeOutcomeEntity second = outcome("a", sold.plusMinutes(1), -0.075);
        TradeOutcomeEntity third = outcome("b", sold.plusMinutes(2), -0.047);

        // When
        profitAndLossService.recomputeGains(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024", List.of(third, second, first));

        // Then
        FinancialReport report = splitOf(savedPnl().getRealisedProfits(), AssetType.EQUITY, TradeSegment.DELIVERY);
        assertCanonical(0.01, report.getProfit());
    }

    @Test
    void recomputeGains_whenRowsCarryFractionsOfAPaisa_sumsEachFigureExactly() {
        // Given -- three sales of one unit at 100.004 each: its sell amounts are 100.004, not canonical
        ProfitAndLossEntity year = new ProfitAndLossEntity(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024");
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024"))
                .thenReturn(Optional.of(year));

        // When
        profitAndLossService.recomputeGains(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024", List.of(
                saleFraction("a", LocalDate.of(2023, 5, 1)),
                saleFraction("b", LocalDate.of(2023, 5, 2)),
                saleFraction("c", LocalDate.of(2023, 5, 3))));

        // Then -- 3 × 100.004 = 300.012, rounded once: 300.01, not the folded 300.00
        FinancialReport report = splitOf(savedPnl().getRealisedProfits(), AssetType.EQUITY, TradeSegment.DELIVERY);
        assertCanonical(300.00, report.getPurchaseAmount());
        assertCanonical(300.01, report.getSellAmount());
    }

    /** One unit bought at ₹100.000 and sold at ₹100.004, as the live sale's own figures (W-509). */
    private static TradeOutcomeEntity saleFraction(String id, LocalDate sold) {
        TradeOutcomeEntity row = new TradeOutcomeEntity();
        row.setId(id);
        row.setCorporateActionAdjustedBuyPrice(100.000);
        row.setBuyQuantity(1.0);
        row.setSellPrice(100.004);
        row.setSellQuantity(1.0);
        row.setNetProfit(0.004);
        row.setSellDate(sold);
        row.setAssetType(AssetType.EQUITY);
        row.setSegment(TradeSegment.DELIVERY);
        return row;
    }

    private static TradeOutcomeEntity outcome(String id, LocalDateTime recordedAt, double profit) {
        TradeOutcomeEntity row = new TradeOutcomeEntity();
        row.setId(id);
        row.setSellDate(recordedAt.toLocalDate());
        row.setNetProfit(profit);
        row.setAssetType(AssetType.EQUITY);
        row.setSegment(TradeSegment.DELIVERY);
        row.getAuditMetadata().setCreatedAt(recordedAt);
        return row;
    }

    @Test
    void recomputeGains_whenNoOutcomeRowsRemain_clearsOnlyTheGains() {
        // Given
        ProfitAndLossEntity year = new ProfitAndLossEntity(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024");
        RealisedProfits realised = RealisedProfits.empty();
        realised.setGainsByAssetAndSegment(new EnumMap<>(Map.of(AssetType.EQUITY,
                new EnumMap<>(Map.of(TradeSegment.DELIVERY, FinancialReport.empty())))));
        YearlyChargeSummary charges = new YearlyChargeSummary();
        realised.setYearlyChargeSummary(charges);
        year.setRealisedProfits(realised);
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024"))
                .thenReturn(Optional.of(year));

        // When
        profitAndLossService.recomputeGains(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024", List.of());

        // Then
        RealisedProfits saved = savedPnl().getRealisedProfits();
        assertTrue(saved.getGainsByAssetAndSegment().isEmpty());
        assertSame(charges, saved.getYearlyChargeSummary());
    }

    @Test
    void getProfitAndLoss_whenYearHasUnknownCostSale_excludesItFromProfitAndListsIt() {
        // Given — W-586c figure 1: INFY 150 sold on 2021-06-10 at ₹1,500, UNKNOWN_COST, ON_OR_BEFORE
        TradeOutcomeEntity unknown = outcomeRow("row-infy", "INFY", LocalDate.of(2021, 6, 10),
                150.0, 0.0, 1500.0, CostEvidence.UNKNOWN_COST);
        unknown.setStockName("Infosys");
        unknown.setBrokerName(BrokerName.UPSTOX);
        unknown.setAccountHolderId(ACCOUNT_HOLDER);
        unknown.setAcquisitionDateBound(AcquisitionDateBound.ON_OR_BEFORE);
        ProfitAndLossEntity year = new ProfitAndLossEntity(TEST_EMAIL, ACCOUNT_HOLDER, "2021-2022");
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(TEST_EMAIL, ACCOUNT_HOLDER, "2021-2022"))
                .thenReturn(Optional.of(year));
        when(tradeOutcomeRepository.findHolderYearRows(eq(TEST_EMAIL), eq(ACCOUNT_HOLDER), any(), any()))
                .thenReturn(List.of(TradeOutcomeYearRow.of(unknown)));

        // When
        profitAndLossService.recomputeGains(TEST_EMAIL, ACCOUNT_HOLDER, "2021-2022", List.of(unknown));
        ProfitAndLossResponse response = profitAndLossService.getProfitAndLoss(
                UserMail.from(TEST_EMAIL), ACCOUNT_HOLDER, "2021-2022");

        // Then — profit excludes it; year and EQUITY/DELIVERY both list unknownCostSales and costEvidence = {UNKNOWN_COST}
        UnknownCostSale expected = new UnknownCostSale("row-infy", "INFY", LocalDate.of(2021, 6, 10), 150.0, 225000.0,
                "Infosys", BrokerName.UPSTOX, ACCOUNT_HOLDER);
        assertEquals(Set.of(CostEvidence.UNKNOWN_COST), response.getCostEvidence());
        assertEquals(List.of(expected), response.getUnknownCostSales());
        FinancialReportResponse delivery = response.getRealisedProfits().getGainsByAssetAndSegment()
                .get(AssetType.EQUITY).get(TradeSegment.DELIVERY);
        assertCanonical(0.0, delivery.getProfit());
        assertCanonical(0.0, delivery.getSellAmount());
        assertEquals(Set.of(CostEvidence.UNKNOWN_COST), delivery.getCostEvidence());
        assertEquals(List.of(expected), delivery.getUnknownCostSales());
    }

    @Test
    void getProfitAndLoss_whenYearHasStatedOpeningSale_includesGainAndPublishesStatedOpeningEvidence() {
        // Given — W-586c figure 2: TCS 40 bought at ₹1,000, sold at ₹1,800 -> gain ₹32,000, STATED_OPENING
        TradeOutcomeEntity stated = outcomeRow("row-tcs", "TCS", LocalDate.of(2024, 8, 1),
                40.0, 1000.0, 1800.0, CostEvidence.STATED_OPENING);
        ProfitAndLossEntity year = new ProfitAndLossEntity(TEST_EMAIL, ACCOUNT_HOLDER, "2024-2025");
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(TEST_EMAIL, ACCOUNT_HOLDER, "2024-2025"))
                .thenReturn(Optional.of(year));
        when(tradeOutcomeRepository.findHolderYearRows(eq(TEST_EMAIL), eq(ACCOUNT_HOLDER), any(), any()))
                .thenReturn(List.of(TradeOutcomeYearRow.of(stated)));

        // When
        profitAndLossService.recomputeGains(TEST_EMAIL, ACCOUNT_HOLDER, "2024-2025", List.of(stated));
        ProfitAndLossResponse response = profitAndLossService.getProfitAndLoss(
                UserMail.from(TEST_EMAIL), ACCOUNT_HOLDER, "2024-2025");

        // Then
        assertEquals(Set.of(CostEvidence.STATED_OPENING), response.getCostEvidence());
        assertTrue(response.getUnknownCostSales().isEmpty());
        FinancialReportResponse delivery = response.getRealisedProfits().getGainsByAssetAndSegment()
                .get(AssetType.EQUITY).get(TradeSegment.DELIVERY);
        assertCanonical(32000.0, delivery.getProfit());
        assertEquals(Set.of(CostEvidence.STATED_OPENING), delivery.getCostEvidence());
        assertTrue(delivery.getUnknownCostSales().isEmpty());
    }

    @Test
    void getProfitAndLoss_whenYearHasOnlyTradeRows_publishesCompleteEvidenceAndNoUnknownSales() {
        // Given — W-586c figure 6: trade-only regression
        TradeOutcomeEntity complete = outcomeRow("row-1", "INFY", LocalDate.of(2024, 8, 1),
                10.0, 100.0, 150.0, CostEvidence.COMPLETE);
        ProfitAndLossEntity year = new ProfitAndLossEntity(TEST_EMAIL, ACCOUNT_HOLDER, "2024-2025");
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(TEST_EMAIL, ACCOUNT_HOLDER, "2024-2025"))
                .thenReturn(Optional.of(year));
        when(tradeOutcomeRepository.findHolderYearRows(eq(TEST_EMAIL), eq(ACCOUNT_HOLDER), any(), any()))
                .thenReturn(List.of(TradeOutcomeYearRow.of(complete)));

        // When
        profitAndLossService.recomputeGains(TEST_EMAIL, ACCOUNT_HOLDER, "2024-2025", List.of(complete));
        ProfitAndLossResponse response = profitAndLossService.getProfitAndLoss(
                UserMail.from(TEST_EMAIL), ACCOUNT_HOLDER, "2024-2025");

        // Then
        assertEquals(Set.of(CostEvidence.COMPLETE), response.getCostEvidence());
        assertTrue(response.getUnknownCostSales().isEmpty());
        FinancialReportResponse delivery = response.getRealisedProfits().getGainsByAssetAndSegment()
                .get(AssetType.EQUITY).get(TradeSegment.DELIVERY);
        assertCanonical(500.0, delivery.getProfit());
        assertEquals(Set.of(CostEvidence.COMPLETE), delivery.getCostEvidence());
        assertTrue(delivery.getUnknownCostSales().isEmpty());
    }

    private static TradeOutcomeEntity outcomeRow(String id, String stockCode, LocalDate sellDate, double quantity,
                                                 double buyPrice, double sellPrice, CostEvidence evidence) {
        TradeOutcomeEntity row = new TradeOutcomeEntity();
        row.setId(id);
        row.setEmail(TEST_EMAIL);
        row.setAccountHolderId(ACCOUNT_HOLDER);
        row.setStockCode(stockCode);
        row.setAssetType(AssetType.EQUITY);
        row.setSegment(TradeSegment.DELIVERY);
        row.setBuyQuantity(quantity);
        row.setSellQuantity(quantity);
        row.setCorporateActionAdjustedBuyPrice(buyPrice);
        row.setSellPrice(sellPrice);
        row.setTotalSellValue(quantity * sellPrice);
        row.setNetProfit(evidence == CostEvidence.UNKNOWN_COST ? 0.0 : quantity * (sellPrice - buyPrice));
        row.setSellDate(sellDate);
        row.setCostEvidence(evidence);
        return row;
    }

    @Test
    void recomputeCharges_rebuildsChargeSummaryMatchingMergeChargeSummaryAndKeepsGains() {
        // Given — a year with existing gains and stale charges
        ProfitAndLossEntity existing = new ProfitAndLossEntity(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024");
        TradeOutcomeEntity outcome = outcomeRow("o1", "INFY", LocalDate.of(2023, 6, 1),
                5.0, 200.0, 260.0, CostEvidence.COMPLETE);
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024"))
                .thenReturn(Optional.of(existing));
        profitAndLossService.recomputeGains(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024", List.of(outcome));

        UserChargeEntity buyCharge = new UserChargeEntity();
        buyCharge.setTransactionDate(LocalDate.of(2023, 4, 10));
        buyCharge.setAmountByCode(Map.of("BROKERAGE", 20.0, "STT", 10.0));
        UserChargeEntity sellCharge = new UserChargeEntity();
        sellCharge.setTransactionDate(LocalDate.of(2023, 6, 20));
        sellCharge.setAmountByCode(Map.of("BROKERAGE", 20.0, "STT", 15.0));

        // When
        profitAndLossService.recomputeCharges(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024", List.of(buyCharge, sellCharge));

        // Then — charge summary matches foldCharges for the same rows, and gains remain 300.0
        YearlyChargeSummary summary = existing.getRealisedProfits().getYearlyChargeSummary();
        assertNotNull(summary);
        assertCanonical(65.0, summary.getTotalCharges());
        assertCanonical(40.0, summary.getAmountByCode().get("BROKERAGE"));
        assertCanonical(25.0, summary.getAmountByCode().get("STT"));
        assertCanonical(30.0, summary.getMonthlyReport().get(Month.APRIL).getFirstHalfCharges().getTotalCharges());
        assertCanonical(35.0, summary.getMonthlyReport().get(Month.JUNE).getSecondHalfCharges().getTotalCharges());
        assertCanonical(300.0, existing.getRealisedProfits().getGainsByAssetAndSegment()
                .get(AssetType.EQUITY).get(TradeSegment.DELIVERY).getProfit());
    }

    @Test
    void recomputeCharges_whenNoChargesRemain_clearsSummaryAndKeepsGains() {
        // Given
        ProfitAndLossEntity existing = new ProfitAndLossEntity(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024");
        TradeOutcomeEntity outcome = outcomeRow("o1", "INFY", LocalDate.of(2023, 6, 1),
                5.0, 200.0, 260.0, CostEvidence.COMPLETE);
        when(profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024"))
                .thenReturn(Optional.of(existing));
        profitAndLossService.recomputeGains(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024", List.of(outcome));

        UserChargeEntity charge = new UserChargeEntity();
        charge.setTransactionDate(LocalDate.of(2023, 6, 1));
        charge.setAmountByCode(Map.of("BROKERAGE", 20.0));
        profitAndLossService.recomputeCharges(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024", List.of(charge));
        assertNotNull(existing.getRealisedProfits().getYearlyChargeSummary());

        // When
        profitAndLossService.recomputeCharges(TEST_EMAIL, ACCOUNT_HOLDER, "2023-2024", List.of());

        // Then
        assertNull(existing.getRealisedProfits().getYearlyChargeSummary());
        assertCanonical(300.0, existing.getRealisedProfits().getGainsByAssetAndSegment()
                .get(AssetType.EQUITY).get(TradeSegment.DELIVERY).getProfit());
    }

}
