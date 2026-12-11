package com.thiru.wealthlens.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertCanonical;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.brokercharges.dto.context.ChargeComputation;
import com.thiru.wealthlens.brokercharges.dto.enums.ChargeResolution;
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
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.service.AccountHolders;
import com.thiru.wealthlens.portfolio.service.ChargeRecordingGateway;
import com.thiru.wealthlens.portfolio.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.service.PortfolioService;
import com.thiru.wealthlens.portfolio.service.ProfitAndLossService;
import com.thiru.wealthlens.portfolio.service.StockRenameService;
import com.thiru.wealthlens.portfolio.service.TemporaryTransactionService;
import com.thiru.wealthlens.portfolio.service.TradeOutcomeRecorder;
import com.thiru.wealthlens.portfolio.service.TransactionService;
import com.thiru.wealthlens.portfolio.service.intake.CorporateActionDue;
import com.thiru.wealthlens.portfolio.service.intake.OpenHeldTradeAhead;
import com.thiru.wealthlens.portfolio.service.intake.ResemblesImport;
import com.thiru.wealthlens.portfolio.service.intake.TradeIntake;
import com.thiru.wealthlens.portfolio.service.intake.TradeValidity;
import com.thiru.wealthlens.shared.dto.RedriveResult;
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
import org.springframework.dao.DataAccessResourceFailureException;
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
    }

    private PortfolioService newService() {
        TradeValidity tradeValidity = new TradeValidity(stockRenameService, EXCHANGES, Clock.systemUTC(), instrumentAliasService);
        TradeIntake tradeIntake = new TradeIntake(List.of(new OpenHeldTradeAhead(heldTradeService), tradeValidity,
                new ResemblesImport(heldTradeService), new CorporateActionDue(temporaryTransactionService)));
        return new PortfolioService(transactionService, portfolioRepository, profitAndLossService, transactionRepository,
                temporaryTransactionService, heldTradeService, accountHolders, chargeRecordingGateway, tradeOutcomeRecorder,
                transactionManager, tradeIntake, tradeValidity);
    }

    @Test
    void uploadTransactions_whenTempTransactionsExist_throwsBadRequestException() {
        // Given: reset any prior mocks so hasTemporaryTransactions returns true
        reset(temporaryTransactionService);
        when(temporaryTransactionService.hasTemporaryTransactions(userMail)).thenReturn(true);

        // When / Then
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> portfolioService.uploadTransactions(userMail, "Q1", null));
        assertEquals("There are pending temporary transactions. Please redrive them before uploading transactions. Some transactions may be blocked due to pending corporate actions during upload.",
                ex.getMessage());
    }

    @Test
    void uploadTransactions_whenNoTempTransactions_continuesNormally() {
        // Given: reset any prior mocks so hasTemporaryTransactions returns false
        reset(temporaryTransactionService);
        when(temporaryTransactionService.hasTemporaryTransactions(userMail)).thenReturn(false);

        // When / Then — will fail later at parsing since file is null, but we only verify the temp txn check passes
        assertThrows(NullPointerException.class,
                () -> portfolioService.uploadTransactions(userMail, "Q1", null));
        verify(temporaryTransactionService).hasTemporaryTransactions(userMail);
    }

    @Test
    void redrive_allSucceed() {
        // Given: 3 temp transactions, none filtered
        List<TransactionEntity> tempTransactions = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            TransactionEntity txn = new TransactionEntity();
            txn.setId("temp-id-" + i);
            txn.setEmail(userMail.getEmail());
            txn.setAssetRequest(createAssetRequest("STOCK" + i));
            tempTransactions.add(txn);
        }

        when(temporaryTransactionService.getAllTemporaryTransactions(userMail))
                .thenReturn(tempTransactions);
        when(temporaryTransactionService.filterOutTransaction(any(), any(), eq(true)))
                .thenReturn(false);

        // When
        RedriveResult result = portfolioService.redriveTemporaryTransactions(userMail);

        // Then
        assertEquals(3, result.getSucceeded().size());
        assertTrue(result.getSucceeded().contains("temp-id-1"));
        assertTrue(result.getSucceeded().contains("temp-id-2"));
        assertTrue(result.getSucceeded().contains("temp-id-3"));
        assertTrue(result.getFailed().isEmpty());
        assertTrue(result.getStillFiltered().isEmpty());
        assertTrue(result.getFilteredOut().isEmpty());

        // each trade was recorded as its own row, so its temporary is removed, item by item (W-470, D-1293)
        verify(temporaryTransactionService).removeTemporary("temp-id-1");
        verify(temporaryTransactionService).removeTemporary("temp-id-2");
        verify(temporaryTransactionService).removeTemporary("temp-id-3");
    }

    @Test
    void redrive_allStillFiltered() {
        // Given: 3 temp transactions, all still filtered by corporate action
        List<TransactionEntity> tempTransactions = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            TransactionEntity txn = new TransactionEntity();
            txn.setId("temp-id-" + i);
            txn.setEmail(userMail.getEmail());
            txn.setAssetRequest(createAssetRequest("STOCK" + i));
            tempTransactions.add(txn);
        }

        when(temporaryTransactionService.getAllTemporaryTransactions(userMail))
                .thenReturn(tempTransactions);
        // All filtered - checkCorporateAction=true returns true
        when(temporaryTransactionService.filterOutTransaction(any(), any(), eq(true)))
                .thenReturn(true);

        // When
        RedriveResult result = portfolioService.redriveTemporaryTransactions(userMail);

        // Then
        assertTrue(result.getSucceeded().isEmpty());
        assertTrue(result.getFailed().isEmpty());
        assertEquals(3, result.getStillFiltered().size());
        assertTrue(result.getStillFiltered().contains("temp-id-1"));
        assertTrue(result.getStillFiltered().contains("temp-id-2"));
        assertTrue(result.getStillFiltered().contains("temp-id-3"));
        assertTrue(result.getFilteredOut().isEmpty());

        // Nothing was recorded, so every temporary stays
        verify(transactionRepository, never()).deleteById(any());
    }

    @Test
    void redriveTemporaryTransactions_whenATradeIsRefused_failsOnlyThatItem() {
        // Given -- two temporaries; the first breaks a trade rule (quantity 0) (W-281 C2a)
        TransactionEntity refused = new TransactionEntity();
        refused.setId("temp-refused");
        AssetRequest zero = createAssetRequest("STOCK1");
        zero.setQuantity(0.0);
        refused.setAssetRequest(zero);
        TransactionEntity fine = new TransactionEntity();
        fine.setId("temp-fine");
        fine.setAssetRequest(createAssetRequest("STOCK2"));
        when(temporaryTransactionService.getAllTemporaryTransactions(userMail)).thenReturn(List.of(refused, fine));
        when(temporaryTransactionService.filterOutTransaction(any(), any(), eq(true))).thenReturn(false);

        // When
        RedriveResult result = portfolioService.redriveTemporaryTransactions(userMail);

        // Then -- the refused one failed with the rule's reason; the other succeeded
        assertTrue(result.getFailed().get("temp-refused").startsWith("Quantity must be greater than zero"));
        assertEquals(List.of("temp-fine"), result.getSucceeded());
    }

    @Test
    void redriveTemporaryTransactions_whenAStoredTradeNamesNoStock_failsItWithTheReason() {
        // Given -- W-365: a temporary stored before the check, with no stock code
        TransactionEntity unnamed = new TransactionEntity();
        unnamed.setId("temp-unnamed");
        unnamed.setAssetRequest(createAssetRequest(null));
        when(temporaryTransactionService.getAllTemporaryTransactions(userMail)).thenReturn(List.of(unnamed));
        when(temporaryTransactionService.filterOutTransaction(any(), any(), eq(true))).thenReturn(false);

        // When
        RedriveResult result = portfolioService.redriveTemporaryTransactions(userMail);

        // Then -- reported, not applied
        assertEquals("A trade must name its stock code", result.getFailed().get("temp-unnamed"));
        assertTrue(result.getSucceeded().isEmpty());
        verify(transactionService, never()).recordTransaction(any(), any(), any());
    }

    @Test
    void redriveTemporaryTransactions_whenTheDatabaseFails_abortsTheRedrive() {
        // Given -- one temporary, and the transaction store failing (W-281 C2a)
        TransactionEntity waiting = new TransactionEntity();
        waiting.setId("temp-1");
        waiting.setAssetRequest(createAssetRequest("STOCK1"));
        when(temporaryTransactionService.getAllTemporaryTransactions(userMail)).thenReturn(List.of(waiting));
        when(temporaryTransactionService.filterOutTransaction(any(), any(), eq(true))).thenReturn(false);
        DataAccessResourceFailureException down = new DataAccessResourceFailureException("database unreachable");
        when(transactionService.recordTransaction(any(), any(), any())).thenThrow(down);

        // When / Then -- not reported as one item's failure: the redrive itself fails, so its transaction rolls back
        DataAccessResourceFailureException thrown = assertThrows(DataAccessResourceFailureException.class,
                () -> portfolioService.redriveTemporaryTransactions(userMail));
        assertSame(down, thrown);
        verify(transactionRepository, never()).deleteById(any());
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
                () -> portfolioService.addTransactionV2(userMail, request, new ArrayList<>()));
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
                () -> portfolioService.addTransactionV2(userMail, request, new ArrayList<>()));
    }

    /** Price was never checked at all. A negative price inverts the cost basis. */
    @Test
    void addTransactionV2_whenPriceIsNegative_isRejected() {
        // Given
        AssetRequest request = buyRequest();
        request.setPrice(-100D);

        // When / Then
        assertThrows(BadRequestException.class,
                () -> portfolioService.addTransactionV2(userMail, request, new ArrayList<>()));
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
                () -> portfolioService.addTransactionV2(userMail, request, new ArrayList<>()));
    }

    /** A zero price is legitimate: bonus shares and split allotments are issued free. */
    @Test
    void addTransactionV2_whenPriceIsZero_isAccepted() {
        // Given
        AssetRequest request = buyRequest();
        request.setPrice(0D);
        when(temporaryTransactionService.filterOutTransaction(any(), any(), any(TradeFlow.class))).thenReturn(null);
        when(chargeRecordingGateway.record(any(), any())).thenReturn(Optional.empty());

        // When / Then
        assertDoesNotThrow(() -> portfolioService.addTransactionV2(userMail, request, new ArrayList<>()));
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
        String result = portfolioService.addTransactionV2(userMail, request, new ArrayList<>());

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
        String result = portfolioService.addTransactionV2(userMail, request, new ArrayList<>());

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
                () -> portfolioService.addTransactionV2(userMail, request, new ArrayList<>()));
        assertEquals(message, refused.getMessage());
        verify(transactionService, never()).recordTransaction(any(), any(), any());
    }

    @Test
    void addTransactionV2_whenAMutualFundNamesBmf_refusesNamingTheValue() {
        // Given -- the value prod's 178 fund trades carry
        AssetRequest request = trade(AssetType.MUTUAL_FUND, "BMF");

        // When
        BadRequestException refused = assertThrows(BadRequestException.class,
                () -> portfolioService.addTransactionV2(userMail, request, new ArrayList<>()));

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
        accepted.forEach(request -> portfolioService.addTransactionV2(userMail, request, new ArrayList<>()));

        // Then
        verify(transactionService, times(accepted.size())).recordTransaction(any(), any(), eq(TradeFlow.V2));
    }

    @Test
    void redriveTemporaryTransactions_whenAHeldFundNamesBmf_failsOnlyThatItem() {
        // Given -- a trade held before W-353 with the old workaround, and one with a listed venue
        TransactionEntity held = new TransactionEntity();
        held.setId("temp-bmf");
        held.setAssetRequest(trade(AssetType.MUTUAL_FUND, "BMF"));
        TransactionEntity fine = new TransactionEntity();
        fine.setId("temp-fine");
        fine.setAssetRequest(createAssetRequest("STOCK2"));
        when(temporaryTransactionService.getAllTemporaryTransactions(userMail)).thenReturn(List.of(held, fine));
        when(temporaryTransactionService.filterOutTransaction(any(), any(), eq(true))).thenReturn(false);

        // When
        RedriveResult result = portfolioService.redriveTemporaryTransactions(userMail);

        // Then
        assertEquals("Exchange \"BMF\" is not accepted for a trade of type MUTUAL_FUND; name one of [NSE, BSE]",
                result.getFailed().get("temp-bmf"));
        assertEquals(List.of("temp-fine"), result.getSucceeded());
    }

}
