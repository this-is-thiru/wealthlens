package com.thiru.wealthlens.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertCanonical;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.brokercharges.dto.context.ChargeComputation;
import com.thiru.wealthlens.brokercharges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.config.TradeExchangeProperties;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.context.ProfitLossContext;
import com.thiru.wealthlens.portfolio.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.dto.context.TransactionRecord;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.service.AccountHolders;
import com.thiru.wealthlens.portfolio.service.ChargeRecordingGateway;
import com.thiru.wealthlens.portfolio.service.CoveredPeriods;
import com.thiru.wealthlens.portfolio.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.service.InstrumentMaturityService;
import com.thiru.wealthlens.portfolio.service.PortfolioService;
import com.thiru.wealthlens.portfolio.service.ProfitAndLossService;
import com.thiru.wealthlens.portfolio.service.RoundedUnitsSale;
import com.thiru.wealthlens.portfolio.service.StockRenameService;
import com.thiru.wealthlens.portfolio.service.TemporaryTransactionService;
import com.thiru.wealthlens.portfolio.service.TradeOutcomeRecorder;
import com.thiru.wealthlens.portfolio.service.TransactionService;
import com.thiru.wealthlens.portfolio.service.intake.AlreadySettled;
import com.thiru.wealthlens.portfolio.service.intake.BeforeOpening;
import com.thiru.wealthlens.portfolio.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.service.intake.ResemblesRecorded;
import com.thiru.wealthlens.portfolio.service.intake.TradeIntake;
import com.thiru.wealthlens.portfolio.service.intake.TradeValidity;
import com.thiru.wealthlens.portfolio.service.intake.WaitingBehind;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.service.rebuild.LateTradeRebuild;
import com.thiru.wealthlens.portfolio.service.rebuild.LateTradeRebuilds;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;

@ExtendWith(MockitoExtension.class)
class PortfolioServiceTest {

    @Mock
    private PortfolioRepository portfolioRepository;

    @Mock
    private TransactionService transactionService;

    @Mock
    private ProfitAndLossService profitAndLossService;


    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private TemporaryTransactionService temporaryTransactionService;

    @Mock
    private HeldTradeService heldTradeService;

    @Mock
    private StockRenameService stockRenameService;

    @Mock
    private ChargeRecordingGateway chargeRecordingGateway;

    @Mock
    private TradeOutcomeRecorder tradeOutcomeRecorder;

    @Mock
    private AccountHolders accountHolders;

    /** Each redrive item runs in a transaction of its own (W-470 R1a); a mock commits and rolls back nothing. */
    @Mock
    private PlatformTransactionManager transactionManager;

    /** Every code here has an ISIN registered, so a trade is refused for its own reason, not for that (W-522). */
    @Mock
    private InstrumentAliasService instrumentAliasService;

    @Mock
    private InstrumentMaturityService instrumentMaturityService;

    @Mock
    private RoundedUnitsSale roundedUnitsSale;

    @Mock
    private HoldingKeyLock holdingKeyLock;

    @Mock
    private LateTradeRebuild lateTradeRebuild;
    @Mock
    private ApplicationEventPublisher eventPublisher;

    /** D-826 and D-828, written out by hand rather than read from the yaml the code binds. */
    private static final TradeExchangeProperties EXCHANGES = new TradeExchangeProperties(Map.of(
            AssetType.EQUITY, List.of("NSE", "BSE"),
            AssetType.MUTUAL_FUND, List.of("NSE", "BSE"),
            AssetType.BOND, List.of("NSE", "BSE", "OFF_EXCHANGE"),
            AssetType.GOLD_BOND, List.of("NSE", "BSE", "OFF_EXCHANGE"),
            AssetType.FD, List.of("OFF_EXCHANGE"),
            AssetType.INSURANCE, List.of("OFF_EXCHANGE")));

    private PortfolioService portfolioService;
    private UserMail userMail;

    @BeforeEach
    void setUp() {
        portfolioService = newService();
        userMail = UserMail.from("test@example.com");
        // Every trade is a first submission unless a test says otherwise (TL-7).
        lenient().when(transactionService.recordTransaction(any(), any(), any()))
                .thenAnswer(invocation -> TransactionRecord.created("txn-new"));
        lenient().when(instrumentAliasService.tradedIsin(any(), any(), any())).thenReturn("INE000A01011");
        lenient().when(instrumentMaturityService.maturityOf(any(), any())).thenAnswer(call -> call.getArgument(1));
    }

    private PortfolioService newService() {
        TradeValidity tradeValidity = new TradeValidity(stockRenameService, EXCHANGES, Clock.systemUTC(), instrumentAliasService,
                instrumentMaturityService);
        TradeIntake tradeIntake = new TradeIntake(List.of(new AlreadySettled(heldTradeService),
                new WaitingBehind(heldTradeService), tradeValidity, new ResemblesRecorded(heldTradeService)));
        return new PortfolioService(transactionService, portfolioRepository, profitAndLossService,
                temporaryTransactionService, heldTradeService, accountHolders, chargeRecordingGateway, tradeOutcomeRecorder,
                tradeIntake, roundedUnitsSale, transactionRepository, holdingKeyLock, lateTradeRebuild,
                new ImportFileReads(mock(CorporateActionRepository.class)), eventPublisher, mock(CoveredPeriods.class),
                mock(BeforeOpening.class));
    }

    @Test
    void uploadTransactions_doesNotRefuseUserWideOnPendingRows() {
        // Given — under C3 (W-540b3), uploadTransactions proceeds to parse rather than refusing user-wide;
        // null file reaches the parser instead of throwing a user-wide pending refusal
        assertThrows(NullPointerException.class,
                () -> portfolioService.uploadTransactions(userMail, "Q1", null));
        verify(temporaryTransactionService, never()).hasTemporaryTransactions(any());
        verify(heldTradeService, never()).requireNoneOpen(any(), any());
    }

    @Test
    void rebuildLateKeys_whenTwoKeysAreNoted_locksAndRebuildsEachOnceInReadingOrder() {
        // Given — a bulk sheet's late keys, noted out of order
        HoldingKey infy = new HoldingKey(userMail.getEmail(), "INFY", BrokerName.ZERODHA, "holder");
        HoldingKey acme = new HoldingKey(userMail.getEmail(), "ACME", BrokerName.ZERODHA, "holder");
        LateTradeRebuilds late = new LateTradeRebuilds();
        late.note(infy, LocalDate.of(2024, 3, 1));
        late.note(acme, LocalDate.of(2024, 2, 1));

        // When
        portfolioService.rebuildLateKeys(userMail, late);

        // Then — each key locked and replayed once, ACME first, and no per-row rebuild ran
        InOrder order = inOrder(holdingKeyLock, lateTradeRebuild);
        order.verify(holdingKeyLock).holdFor(acme);
        order.verify(lateTradeRebuild).rebuildLate(userMail, acme, LocalDate.of(2024, 2, 1), false);
        order.verify(holdingKeyLock).holdFor(infy);
        order.verify(lateTradeRebuild).rebuildLate(userMail, infy, LocalDate.of(2024, 3, 1), false);
        verify(lateTradeRebuild, never()).rebuildIfLate(any(), any());
    }






    private AssetRequest createAssetRequest(String stockCode) {
        AssetRequest request = new AssetRequest();
        request.setStockCode(stockCode);
        request.setBrokerName(BrokerName.ZERODHA);
        request.setTransactionType(TransactionType.BUY);
        request.setPrice(100.0);
        request.setQuantity(10.0);
        request.setTransactionDate(LocalDate.now());
        request.setEmail(userMail.getEmail());
        request.setAssetType(AssetType.EQUITY);
        request.setExchangeName("NSE");
        return request;
    }

    // ========================================
    // Chunk 10a — AC-10: the computed total drives cost basis
    //
    // V2 only. buyStock/sellStock (V1) are unused and deliberately untouched, which is why
    // buyStockV2 no longer shares updateBrokerChargesAndProfitAndLoss with them.
    // ========================================

    private static final double ENTERED_CHARGES = 125.50;
    private static final double COMPUTED_CHARGES = 118.74;

    private AssetRequest buyRequest() {
        AssetRequest request = new AssetRequest();
        request.setStockCode("RELIANCE");
        request.setStockName("Reliance Industries");
        request.setExchangeName("NSE");
        request.setBrokerName(BrokerName.ZERODHA);
        request.setAssetType(AssetType.EQUITY);
        request.setTransactionType(TransactionType.BUY);
        request.setAccountHolder("self");
        request.setQuantity(100D);
        request.setPrice(1000D);
        request.setBrokerCharges(ENTERED_CHARGES);
        request.setTransactionDate(LocalDate.of(2025, 6, 10));
        return request;
    }

    private static ChargeComputation computed() {
        return new ChargeComputation("sched-1", "ZERODHA_EQ_DELIVERY_2025_04", null, null, null,
                ChargeResolution.RESOLVED, List.of(), COMPUTED_CHARGES);
    }

    private AssetEntity savedAsset() {
        ArgumentCaptor<AssetEntity> captor = ArgumentCaptor.forClass(AssetEntity.class);
        verify(portfolioRepository).save(captor.capture());
        return captor.getValue();
    }

    @Test
    void buyStockV2_whenPriced_setsCostBasisFromTheComputedTotal() {
        // Given
        when(chargeRecordingGateway.record(any(), any())).thenReturn(Optional.of(computed()));

        // When
        portfolioService.buyStockV2(userMail, "txn-1", buyRequest());

        // Then — the engine's figure, not the one the user typed
        assertCanonical(COMPUTED_CHARGES, savedAsset().getBrokerCharges());
    }

    /**
     * The trap the checklist names: the charge has to be computed before the lot is written, or the
     * cost basis saved is the stale one. Asserted by ordering, not by the value alone.
     */
    @Test
    void buyStockV2_computesTheChargeBeforeItSavesTheLot() {
        // Given
        when(chargeRecordingGateway.record(any(), any())).thenReturn(Optional.of(computed()));

        // When
        portfolioService.buyStockV2(userMail, "txn-1", buyRequest());

        // Then
        InOrder inOrder = inOrder(chargeRecordingGateway, portfolioRepository);
        inOrder.verify(chargeRecordingGateway).record(any(), any());
        inOrder.verify(portfolioRepository).save(any(AssetEntity.class));
    }

    /**
     * No card for the period, or the engine switched off, and the user's own figure is all there is.
     * Overwriting it with a zero would silently erase a cost the trade really incurred.
     */
    @Test
    void buyStockV2_whenTheEngineComputedNothing_leavesTheEnteredChargesAlone() {
        // Given
        when(chargeRecordingGateway.record(any(), any())).thenReturn(Optional.empty());

        // When
        portfolioService.buyStockV2(userMail, "txn-1", buyRequest());

        // Then
        assertCanonical(ENTERED_CHARGES, savedAsset().getBrokerCharges());
    }

    /** The engine runs once per trade: the gateway is called here, so P&L must not call it again. */
    @Test
    void buyStockV2_handsTheComputationToProfitAndLossRatherThanLettingItRecompute() {
        // Given
        when(chargeRecordingGateway.record(any(), any())).thenReturn(Optional.of(computed()));

        // When
        portfolioService.buyStockV2(userMail, "txn-1", buyRequest());

        // Then
        verify(chargeRecordingGateway, times(1)).record(any(), any());
        verify(profitAndLossService).updateProfitAndLoss(any(), any(ProfitLossContext.class), eq(Optional.of(computed())));
    }

    // ========================================
    // Request validation
    // ========================================

    /**
     * The guard returned early when the request carried no email, so everything below it — the only
     * quantity check there was — never ran. A trade with no email and no quantity was accepted.
     */
    @Test
    void addTransactionV2_whenTheRequestHasNoEmail_stillValidatesTheRest() {
        // Given
        AssetRequest request = buyRequest();
        request.setEmail(null);
        request.setQuantity(0D);

        // When / Then
        assertThrows(BadRequestException.class,
                () -> portfolioService.addTransactionV2(userMail, request));
    }

    /**
     * {@code equal(quantity, 0)} rejected zero and let everything else through. A negative buy
     * creates a negative holding; a negative sell increases one.
     */
    @Test
    void addTransactionV2_whenQuantityIsNegative_isRejected() {
        // Given
        AssetRequest request = buyRequest();
        request.setQuantity(-5D);

        // When / Then
        assertThrows(BadRequestException.class,
                () -> portfolioService.addTransactionV2(userMail, request));
    }

    /** Price was never checked at all. A negative price inverts the cost basis. */
    @Test
    void addTransactionV2_whenPriceIsNegative_isRejected() {
        // Given
        AssetRequest request = buyRequest();
        request.setPrice(-100D);

        // When / Then
        assertThrows(BadRequestException.class,
                () -> portfolioService.addTransactionV2(userMail, request));
    }

    /**
     * A future-dated trade resolves whatever rate card is open-ended today and is charged against
     * rates that may not apply when it settles — and it cannot be a real trade.
     */
    @Test
    void addTransactionV2_whenDatedInTheFuture_isRejected() {
        // Given
        AssetRequest request = buyRequest();
        request.setTransactionDate(LocalDate.now().plusDays(1));

        // When / Then
        assertThrows(BadRequestException.class,
                () -> portfolioService.addTransactionV2(userMail, request));
    }

    /** A zero price is legitimate: bonus shares and split allotments are issued free. */
    @Test
    void addTransactionV2_whenPriceIsZero_isAccepted() {
        // Given
        AssetRequest request = buyRequest();
        request.setPrice(0D);
        when(chargeRecordingGateway.record(any(), any())).thenReturn(Optional.empty());

        // When / Then
        assertDoesNotThrow(() -> portfolioService.addTransactionV2(userMail, request));
    }

    // ========================================
    // TL-6 -- the V2 sell writes itemised trade outcomes; V1 keeps its own path
    // ========================================

    private static AssetEntity sellableLot(String txnId, double quantity, double price, LocalDate buyDate) {
        AssetEntity asset = new AssetEntity();
        asset.setId("asset-" + txnId);
        asset.setEmail("test@example.com");
        asset.setStockCode("STOCK1");
        asset.setAssetType(AssetType.EQUITY);
        asset.setPrice(price);
        asset.setQuantity(quantity);
        asset.setTransactionDate(buyDate);
        asset.getBuyTransactionIds().add(txnId);
        return asset;
    }

    @Test
    void allocateSaleV2_recordsTradeOutcomesForEveryConsumedLot() {
        // Given -- a 4-unit sell across a 3-unit lot and a 5-unit lot
        List<AssetEntity> lots = new ArrayList<>(List.of(
                sellableLot("buy-1", 3.0, 100.0, LocalDate.of(2024, 1, 10)),
                sellableLot("buy-2", 5.0, 120.0, LocalDate.of(2024, 6, 10))));
        AssetRequest sell = createAssetRequest("STOCK1");
        sell.setQuantity(4.0);
        sell.setPrice(200.0);
        sell.setTransactionDate(LocalDate.of(2025, 8, 10));
        when(chargeRecordingGateway.record(any(), any())).thenReturn(Optional.empty());

        // When
        portfolioService.allocateSaleV2(userMail, "sell-1", lots, sell);

        // Then -- both lots reach the recorder, with the partially consumed one carrying its
        // original quantity so buy-side charges can be pro-rated against the right denominator
        ArgumentCaptor<List<TradeOutcomeRecorder.MatchedLot>> captor = ArgumentCaptor.captor();
        verify(tradeOutcomeRecorder).record(eq(userMail), eq(sell), eq("sell-1"), captor.capture(), any());
        List<TradeOutcomeRecorder.MatchedLot> matched = captor.getValue();
        assertEquals(2, matched.size());
        assertThat(matched.get(0).quantity()).isCloseTo(3.0, within(0.001));
        assertThat(matched.get(1).quantity()).isCloseTo(1.0, within(0.001));
        assertThat(matched.get(1).originalQuantity()).isCloseTo(5.0, within(0.001));
    }

    @Test
    void allocateSaleV2_recordsTheSaleFromTheRowsTheRecorderSaved() {
        // Given -- the recorder computes the sale's charges and net profit; the P&L must fold those rows (W-169)
        List<AssetEntity> lots = new ArrayList<>(List.of(sellableLot("buy-1", 3.0, 100.0, LocalDate.of(2024, 1, 10))));
        AssetRequest sell = createAssetRequest("STOCK1");
        sell.setQuantity(3.0);
        sell.setPrice(200.0);
        sell.setTransactionDate(LocalDate.of(2025, 8, 10));
        Optional<ChargeComputation> priced = Optional.of(computed());
        when(chargeRecordingGateway.record(any(), any())).thenReturn(priced);
        List<TradeOutcomeContext> rows = List.of(TradeOutcomeContext.builder().netProfit(290.0).build());
        when(tradeOutcomeRecorder.record(any(), any(), any(), any(), any())).thenReturn(rows);

        // When
        portfolioService.allocateSaleV2(userMail, "sell-1", lots, sell);

        // Then -- priced, then recorded, then the P&L given those very rows
        InOrder order = inOrder(chargeRecordingGateway, tradeOutcomeRecorder, profitAndLossService);
        order.verify(chargeRecordingGateway).record(eq(userMail), any(ProfitLossContext.class));
        order.verify(tradeOutcomeRecorder).record(eq(userMail), eq(sell), eq("sell-1"), any(), eq(priced));
        order.verify(profitAndLossService).recordSale(eq(userMail), any(ProfitLossContext.class), eq(priced),
                same(rows));
    }

    // ========================================
    // TL-7 -- a replay must not reach the portfolio
    // ========================================

    @Test
    void addTransactionV2_whenTheSubmissionIsAReplay_doesNotApplyTheTradeAgain() {
        // Given
        AssetRequest request = createAssetRequest("STOCK1");
        request.setTransactionType(TransactionType.BUY);
        when(transactionService.recordTransaction(any(), any(), any()))
                .thenReturn(TransactionRecord.replayOf("txn-original"));

        // When
        String result = portfolioService.addTransactionV2(userMail, request);

        // Then -- nothing touched the holding or profit and loss
        assertTrue(result.contains("already recorded"), result);
        verifyNoInteractions(portfolioRepository);
        verifyNoInteractions(profitAndLossService);
    }

    @Test
    void addTransactionV2_whenTheSubmissionIsNew_appliesItAsBefore() {
        // Given
        AssetRequest request = createAssetRequest("STOCK1");
        request.setTransactionType(TransactionType.BUY);
        when(transactionService.recordTransaction(any(), any(), any()))
                .thenReturn(TransactionRecord.created("txn-new"));

        // When
        String result = portfolioService.addTransactionV2(userMail, request);

        // Then
        assertEquals("Stock buy added to portfolio", result);
        verify(portfolioRepository).save(any(AssetEntity.class));
    }

    // ========================================
    // W-353 -- a trade names an exchange its asset type accepts (D-826, D-828)
    // ========================================

    private AssetRequest trade(AssetType assetType, String exchange) {
        AssetRequest request = createAssetRequest("STOCK1");
        request.setAssetType(assetType);
        request.setExchangeName(exchange);
        return request;
    }

    private void assertRefusedV2(AssetRequest request, String message) {
        BadRequestException refused = assertThrows(BadRequestException.class,
                () -> portfolioService.addTransactionV2(userMail, request));
        assertEquals(message, refused.getMessage());
        verify(transactionService, never()).recordTransaction(any(), any(), any());
    }

    @Test
    void addTransactionV2_whenAMutualFundNamesBmf_refusesNamingTheValue() {
        // Given -- the value prod's 178 fund trades carry
        AssetRequest request = trade(AssetType.MUTUAL_FUND, "BMF");

        // When
        BadRequestException refused = assertThrows(BadRequestException.class,
                () -> portfolioService.addTransactionV2(userMail, request));

        // Then
        assertEquals("Exchange \"BMF\" is not accepted for a trade of type MUTUAL_FUND; name one of [NSE, BSE]",
                refused.getMessage());
        verify(transactionService, never()).recordTransaction(any(), any(), any());
    }

    @Test
    void addTransactionV2_whenAnEquityNamesLowerCaseNse_refusesIt() {
        // Given / When / Then -- matched exactly, never upper-cased
        assertRefusedV2(trade(AssetType.EQUITY, "nse"),
                "Exchange \"nse\" is not accepted for a trade of type EQUITY; name one of [NSE, BSE]");
    }

    @Test
    void addTransactionV2_whenAnEquityNamesNseWithATrailingSpace_refusesIt() {
        // Given / When / Then -- never trimmed
        assertRefusedV2(trade(AssetType.EQUITY, "NSE "),
                "Exchange \"NSE \" is not accepted for a trade of type EQUITY; name one of [NSE, BSE]");
    }

    @Test
    void addTransactionV2_whenNoExchangeIsNamed_refusesIt() {
        // Given / When / Then
        assertRefusedV2(trade(AssetType.EQUITY, null), "A trade of type EQUITY must name its exchange, one of [NSE, BSE]");
    }

    @Test
    void addTransactionV2_whenNoAssetTypeIsNamed_refusesIt() {
        // Given / When / Then
        assertRefusedV2(trade(null, "NSE"), "A trade must name its asset type");
    }

    @Test
    void addTransactionV2_whenAnFdNamesNse_refusesIt() {
        // Given / When / Then
        assertRefusedV2(trade(AssetType.FD, "NSE"),
                "Exchange \"NSE\" is not accepted for a trade of type FD; name one of [OFF_EXCHANGE]");
    }

    @Test
    void addTransactionV2_whenEachTypeNamesAnExchangeItAccepts_recordsTheTrade() {
        // Given -- one accepted venue per rule of D-828
        AssetRequest goldBond = trade(AssetType.GOLD_BOND, "BSE");
        goldBond.setMaturityDate(LocalDate.of(2032, 2, 1));
        List<AssetRequest> accepted = List.of(trade(AssetType.FD, "OFF_EXCHANGE"),
                trade(AssetType.BOND, "OFF_EXCHANGE"), goldBond, trade(AssetType.MUTUAL_FUND, "BSE"));

        // When
        accepted.forEach(request -> portfolioService.addTransactionV2(userMail, request));

        // Then
        verify(transactionService, times(accepted.size())).recordTransaction(any(), any(), eq(TradeFlow.V2));
    }


}
