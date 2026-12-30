package com.thiru.wealthlens.portfolio.trade.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.event.repository.CorporateActionLegRepository;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline.Range;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.holding.service.CoveredPeriods;
import com.thiru.wealthlens.portfolio.holding.service.OpeningBackfill;
import com.thiru.wealthlens.portfolio.holding.service.OpeningSuggestions;
import com.thiru.wealthlens.portfolio.holding.service.SecurityMovementService;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuildDryRun;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerCredit;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportPeriod;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportPeriod.Resolved;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportPeriod.Source;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerTrade;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerTradebook;
import com.thiru.wealthlens.portfolio.importing.dto.RefusedStock;
import com.thiru.wealthlens.portfolio.importing.dto.TradebookImportAnswer;
import com.thiru.wealthlens.portfolio.importing.service.BrokerCreditImport;
import com.thiru.wealthlens.portfolio.importing.service.BrokerImportStartService;
import com.thiru.wealthlens.portfolio.importing.service.BrokerTradebookImport;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.importing.service.parser.BrokerTradebookRegistry;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentAliasesRegistered;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.instrument.service.StockRenameService;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeReleaseResponse;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeResolutionRequest;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeResolutionResponse;
import com.thiru.wealthlens.portfolio.trade.dto.TradeRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeResolution;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeRefusalReason;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSettlement;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.trade.service.intake.SameDaySetOff;
import com.thiru.wealthlens.portfolio.trade.service.intake.TenderPairOrder;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.retry.Retryable;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

/** W-596 (D-1433): an unresolved old symbol in a broker file is held UNKNOWN_INSTRUMENT, not refused. */
@ExtendWith(MockitoExtension.class)
class UnknownInstrumentHoldTest {

    private static final UserMail USER = UserMail.from("u@example.com");
    private static final LocalDate START = LocalDate.of(2024, 1, 1);
    private static final BrokerImportPeriod UNSTATED = new BrokerImportPeriod(null, null);

    @Mock
    private BrokerTradebookRegistry registry;
    @Mock
    private InstrumentAliasService aliasService;
    @Mock
    private InstrumentService instrumentService;
    @Mock
    private BrokerImportStartService startService;
    @Mock
    private StockRenameService stockRenameService;
    @Mock
    private PortfolioService portfolioService;
    @Mock
    private TradeCollisionRetry tradeCollisionRetry;
    @Mock
    private HeldTradeService heldTradeService;
    @Mock
    private AccountHolders accountHolders;
    @Mock
    private SecurityMovementService securityMovementService;
    @Mock
    private SecurityMovementRepository securityMovementRepository;
    @Mock
    private TransactionRepository transactionRepository;
    @Mock
    private HoldingKeyLock holdingKeyLock;
    @Mock
    private TenderPairOrder tenderPairOrder;
    @Mock
    private HoldingRebuildDryRun holdingRebuildDryRun;
    @Mock
    private PendingTradeService pendingTradeService;
    @Mock
    private CorporateActionRepository corporateActionRepository;
    @Mock
    private CorporateActionLegRepository corporateActionLegRepository;

    @Mock
    private CoveredPeriods coveredPeriods;
    @Mock
    private PendingTradeRelease pendingTradeRelease;
    @Mock
    private OpeningSuggestions openingSuggestions;
    @Mock
    private OpeningBackfill openingBackfill;
    @Mock
    private BrokerCreditImport brokerCreditImport;

    private BrokerTradebookImport importer;
    private AccountHolderEntity holder;

    @BeforeEach
    void setUp() {
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        lenient().when(txManager.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        ImportFileReads reads = new ImportFileReads(corporateActionRepository);
        BrokerCreditImport creditImport = new BrokerCreditImport(aliasService, stockRenameService, heldTradeService, securityMovementService,
                securityMovementRepository, transactionRepository, holdingKeyLock);
        importer = new BrokerTradebookImport(tradeCollisionRetry, startService, aliasService, instrumentService, heldTradeService,
                accountHolders, registry, portfolioService, creditImport, holdingKeyLock, txManager, tenderPairOrder,
                new SameDaySetOff(reads, heldTradeService), reads, holdingRebuildDryRun, coveredPeriods, pendingTradeRelease, openingSuggestions);

        holder = new AccountHolderEntity();
        holder.setId("h-1");
        holder.setName("Self");
        lenient().when(accountHolders.resolve(eq(USER.getEmail()), any())).thenReturn(holder);
        lenient().when(startService.requireStart(USER, BrokerName.FYERS, "h-1")).thenReturn(START);
        lenient().when(startService.requireStart(USER, BrokerName.ZERODHA, "h-1")).thenReturn(START);
        lenient().when(heldTradeService.settledAmong(eq(USER), anyCollection())).thenAnswer(inv -> new HashSet<>());
        lenient().when(tradeCollisionRetry.attempt(any())).thenAnswer(inv -> ((Retryable<?>) inv.getArgument(0)).execute());
        lenient().when(holdingRebuildDryRun.importFamilies(eq(USER.getEmail()), any())).thenAnswer(inv -> {
            Map<HoldingKey, LocalDate> lastDates = inv.getArgument(1);
            Map<HoldingKey, List<HoldingKey>> families = new LinkedHashMap<>();
            lastDates.keySet().forEach(k -> families.put(k, List.of(k)));
            return families;
        });
        lenient().when(tenderPairOrder.order(any())).thenAnswer(inv -> {
            List<?> reqs = inv.getArgument(0);
            return java.util.stream.IntStream.range(0, reqs.size()).boxed().toList();
        });
    }

    @Test
    void importTrades_whenRowTwoHasUnregisteredSymbol_recordsRowsOneAndThreeAndHoldsRowTwo() {
        // Given — 3-row Fyers file: row 1 ACME (known), row 2 BAJAJ AUTO (unregistered), row 3 BAJAJ-AUTO (known)
        BrokerTrade r1 = fyersTrade(9, "ACME", LocalDate.of(2024, 5, 1), TransactionType.BUY, 10, 100);
        BrokerTrade r2 = fyersTrade(10, "BAJAJ AUTO", LocalDate.of(2024, 5, 2), TransactionType.BUY, 5, 8000);
        BrokerTrade r3 = fyersTrade(11, "BAJAJ-AUTO", LocalDate.of(2024, 5, 10), TransactionType.BUY, 2, 9000);
        when(registry.read(eq(BrokerName.FYERS), eq(Optional.of("NSE")), any(), eq(false)))
                .thenReturn(new BrokerTradebook(List.of(r1, r2, r3), List.of()));
        when(aliasService.stockCodeOf(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.FYERS, "ACME"))
                .thenReturn(Optional.of("ACME"));
        when(aliasService.stockCodeOf(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.FYERS, "BAJAJ AUTO"))
                .thenReturn(Optional.empty());
        when(aliasService.stockCodeOf(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.FYERS, "BAJAJ-AUTO"))
                .thenReturn(Optional.of("BAJAJ-AUTO"));
        when(portfolioService.addImportedTradeV2(eq(USER), any(), any(), any())).thenReturn("Recorded");

        // When
        String answer = importer.importTrades(USER, BrokerName.FYERS, Optional.empty(), Optional.of("NSE"), List.of(),
                new MockMultipartFile("file", "fyers.csv", "text/csv", new byte[1]), UNSTATED).summary();

        // Then — rows 1 and 3 recorded, row 2 held UNKNOWN_INSTRUMENT with stock_code = "BAJAJ AUTO"
        assertThat(answer).contains("2 recorded").contains("1 held");
        verify(coveredPeriods).record(USER.getEmail(), BrokerName.FYERS, "h-1", "fyers.csv",
                new Resolved(new Range(LocalDate.of(2024, 5, 1), LocalDate.of(2024, 5, 10)), Source.ROWS));
        ArgumentCaptor<AssetRequest> recorded = ArgumentCaptor.forClass(AssetRequest.class);
        verify(portfolioService, times(2)).addImportedTradeV2(eq(USER), recorded.capture(), any(), any());
        assertThat(recorded.getAllValues()).extracting(AssetRequest::getStockCode)
                .containsExactly("ACME", "BAJAJ-AUTO");
        ArgumentCaptor<AssetRequest> held = ArgumentCaptor.forClass(AssetRequest.class);
        verify(heldTradeService).holdUnknownInstrument(eq(USER), held.capture(), any(), eq(InstrumentAliasKind.BROKER_SYMBOL),
                eq(TradeSettlement.NETTED));
        assertThat(held.getValue().getStockCode()).isEqualTo("BAJAJ AUTO");
    }

    @Test
    void importTrades_whenCreditRowHasUnregisteredSymbol_holdsItOnItsCreditDate() {
        // Given
        BrokerCredit credit = new BrokerCredit(16, "NEWIPO", InstrumentAliasKind.BROKER_SYMBOL, "NEWIPO",
                LocalDate.of(2024, 5, 1), 15, 500, MovementReasonCode.IPO_CREDIT, AssetType.EQUITY);
        when(registry.read(eq(BrokerName.ZERODHA), eq(Optional.empty()), any(), eq(false)))
                .thenReturn(new BrokerTradebook(List.of(), List.of(credit)));
        when(aliasService.stockCodeOf(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.ZERODHA, "NEWIPO"))
                .thenReturn(Optional.empty());

        // When
        String answer = importer.importTrades(USER, BrokerName.ZERODHA, Optional.empty(), Optional.empty(), List.of("NEWIPO:2024-05-03"),
                new MockMultipartFile("file", "zerodha.xlsx", "application/octet-stream", new byte[1]), UNSTATED).summary();

        // Then
        assertThat(answer).contains("0 IPO credits recorded, 0 already recorded, 1 held until its stock is on file");
        ArgumentCaptor<AssetRequest> held = ArgumentCaptor.forClass(AssetRequest.class);
        verify(heldTradeService).holdUnknownCredit(eq(USER), held.capture(), any(), eq(InstrumentAliasKind.BROKER_SYMBOL),
                eq(MovementReasonCode.IPO_CREDIT));
        assertThat(held.getValue().getTransactionDate()).isEqualTo(LocalDate.of(2024, 5, 3));
        verifyNoInteractions(securityMovementService);
    }

    @Test
    void importTrades_whenEveryRowIsKnown_recordsAllUnchanged() {
        // Given — regression: every row known
        BrokerTrade r1 = fyersTrade(9, "ACME", LocalDate.of(2024, 5, 1), TransactionType.BUY, 10, 100);
        BrokerTrade r2 = fyersTrade(10, "BAJAJ-AUTO", LocalDate.of(2024, 5, 2), TransactionType.BUY, 5, 8000);
        when(registry.read(eq(BrokerName.FYERS), eq(Optional.of("NSE")), any(), eq(false)))
                .thenReturn(new BrokerTradebook(List.of(r1, r2), List.of()));
        when(aliasService.stockCodeOf(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.FYERS, "ACME"))
                .thenReturn(Optional.of("ACME"));
        when(aliasService.stockCodeOf(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.FYERS, "BAJAJ-AUTO"))
                .thenReturn(Optional.of("BAJAJ-AUTO"));
        when(portfolioService.addImportedTradeV2(eq(USER), any(), any(), any())).thenReturn("Recorded");

        // When
        String answer = importer.importTrades(USER, BrokerName.FYERS, Optional.empty(), Optional.of("NSE"), List.of(),
                new MockMultipartFile("file", "fyers.csv", "text/csv", new byte[1]), UNSTATED).summary();

        // Then
        assertThat(answer).contains("2 recorded").doesNotContain("held");
        var order = inOrder(coveredPeriods, portfolioService);
        order.verify(coveredPeriods).record(eq(USER.getEmail()), eq(BrokerName.FYERS), eq("h-1"), eq("fyers.csv"), any());
        order.verify(portfolioService, times(2)).addImportedTradeV2(eq(USER), any(), any(), any());
    }

    @Test
    void importTrades_whenOneStocksRowsAreRefused_namesTheStockAndCountsTheRest() {
        // Given
        BrokerTrade recorded = fyersTrade(9, "ACME", LocalDate.of(2024, 5, 1), TransactionType.BUY, 10, 100);
        BrokerTrade refused = fyersTrade(10, "BETA", LocalDate.of(2024, 5, 2), TransactionType.BUY, 5, 8000);
        when(registry.read(eq(BrokerName.FYERS), eq(Optional.of("NSE")), any(), eq(false)))
                .thenReturn(new BrokerTradebook(List.of(recorded, refused), List.of()));
        when(aliasService.stockCodeOf(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.FYERS, "ACME")).thenReturn(Optional.of("ACME"));
        when(aliasService.stockCodeOf(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.FYERS, "BETA")).thenReturn(Optional.of("BETA"));
        when(portfolioService.addImportedTradeV2(eq(USER), any(), any(), any())).thenAnswer(call -> {
            if ("BETA".equals(call.<AssetRequest>getArgument(1).getStockCode())) {
                throw TradeRefusal.of(TradeRefusalReason.SAME_DAY_SALE_WITHOUT_BUY, "the reason");
            }
            return "Recorded";
        });

        when(instrumentService.namesOf(Set.of("BETA"))).thenReturn(Map.of("BETA", "Beta Limited"));

        // When
        TradebookImportAnswer answer = importer.importTrades(USER, BrokerName.FYERS, Optional.empty(), Optional.of("NSE"), List.of(),
                new MockMultipartFile("file", "fyers.csv", "text/csv", new byte[1]), UNSTATED);

        // Then
        assertThat(answer.recorded()).isEqualTo(1);
        assertThat(answer.refusals()).singleElement().asString().startsWith("BETA: row 10: the reason");
        assertThat(answer.refusedStocks()).containsExactly(new RefusedStock("BETA", 10, 1, TradeRefusalReason.SAME_DAY_SALE_WITHOUT_BUY, "Beta Limited"));
    }

    @Test
    void resolve_whenOwnerAnswersNotATradeOnUnknownInstrument_marksNotATrade() {
        // Given — W-596 C3: owner can answer NOT_A_TRADE on UNKNOWN_INSTRUMENT
        PendingTradeEntity row = unknownRow("p-1", "BAJAJ AUTO", InstrumentAliasKind.BROKER_SYMBOL, TransactionType.BUY);
        PendingTradeEntity resolved = unknownRow("p-1", "BAJAJ AUTO", InstrumentAliasKind.BROKER_SYMBOL, TransactionType.BUY);
        resolved.setStatus(PendingTradeStatus.NOT_A_TRADE);
        resolved.setResolution(PendingTradeResolution.NOT_A_TRADE);
        when(pendingTradeService.findOwned(USER, "p-1")).thenReturn(row);
        when(pendingTradeService.resolveNonRecording("p-1", USER.getEmail(), PendingTradeResolution.NOT_A_TRADE, "skip"))
                .thenReturn(resolved);
        when(heldTradeService.waitingBehind(resolved)).thenReturn(List.of());
        PendingTradeRelease release = new PendingTradeRelease(pendingTradeService, heldTradeService, tradeCollisionRetry,
                corporateActionRepository, corporateActionLegRepository, aliasService, stockRenameService, openingBackfill,
                brokerCreditImport);

        // When
        PendingTradeResolutionResponse response = release.resolve(USER, "p-1",
                new PendingTradeResolutionRequest(PendingTradeResolution.NOT_A_TRADE, null, null, null, "skip", null));

        // Then
        assertThat(response.status()).isEqualTo(PendingTradeStatus.NOT_A_TRADE);
        assertThat(response.resolution()).isEqualTo(PendingTradeResolution.NOT_A_TRADE);
    }

    @Test
    void releaseAll_whenUnknownInstrumentNowResolves_retriesAndRecordsUnderResolvedCode() {
        // Given — W-596 C3 & C4: UNKNOWN_INSTRUMENT joins releaseAll retry reasons and checks current code
        PendingTradeEntity row = unknownRow("p-1", "BAJAJ AUTO", InstrumentAliasKind.BROKER_SYMBOL, TransactionType.BUY);
        when(pendingTradeService.openRows(USER)).thenReturn(List.of(row));
        when(aliasService.stockCodeOf(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.FYERS, "BAJAJ AUTO"))
                .thenReturn(Optional.of("BAJAJ-AUTO"));
        when(heldTradeService.resembled(USER, row)).thenReturn(Optional.empty());
        when(tradeCollisionRetry.recordHeldTrade(eq(USER), eq(row), any()))
                .thenReturn(new PortfolioService.HeldTradeAttempt("Recorded", true, Optional.empty()));
        PendingTradeRelease release = new PendingTradeRelease(pendingTradeService, heldTradeService, tradeCollisionRetry,
                corporateActionRepository, corporateActionLegRepository, aliasService, stockRenameService, openingBackfill,
                brokerCreditImport);

        // When
        PendingTradeReleaseResponse response = release.releaseAll(USER);

        // Then
        assertThat(response.recorded()).containsExactly("p-1");
        verify(heldTradeService).resolveInstrument(row, "BAJAJ-AUTO");
        verify(stockRenameService).requireCurrentCode(any());
    }

    @Test
    void releaseAll_whenInstrumentWasResolvedOnAnEarlierBlockedRelease_retriesUnderItsCode() {
        // Given — W-596 review: resolved before (kind cleared, code set) but held back then; still UNKNOWN_INSTRUMENT
        PendingTradeEntity row = unknownRow("p-3", "BAJAJ-AUTO", InstrumentAliasKind.BROKER_SYMBOL, TransactionType.BUY);
        row.setInstrumentKind(null);
        when(pendingTradeService.openRows(USER)).thenReturn(List.of(row));
        when(heldTradeService.resembled(USER, row)).thenReturn(Optional.empty());
        when(tradeCollisionRetry.recordHeldTrade(eq(USER), eq(row), any()))
                .thenReturn(new PortfolioService.HeldTradeAttempt("Recorded", true, Optional.empty()));
        PendingTradeRelease release = new PendingTradeRelease(pendingTradeService, heldTradeService, tradeCollisionRetry,
                corporateActionRepository, corporateActionLegRepository, aliasService, stockRenameService, openingBackfill,
                brokerCreditImport);

        // When
        PendingTradeReleaseResponse response = release.releaseAll(USER);

        // Then — recorded under the code it already carries; the registry is not asked again
        assertThat(response.recorded()).containsExactly("p-3");
        verifyNoInteractions(aliasService);
    }

    @Test
    void releaseAfterAliasesRegistered_whenAliasRegistered_releasesAcrossUsers() {
        // Given — W-596 C3: registering aliases retries every UNKNOWN_INSTRUMENT row whose alias now resolves
        PendingTradeEntity row = unknownRow("p-1", "BAJAJ AUTO", InstrumentAliasKind.BROKER_SYMBOL, TransactionType.BUY);
        when(pendingTradeService.openUnknownInstruments()).thenReturn(List.of(row));
        when(aliasService.stockCodeOf(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.FYERS, "BAJAJ AUTO"))
                .thenReturn(Optional.of("BAJAJ-AUTO"));
        when(heldTradeService.resembled(USER, row)).thenReturn(Optional.empty());
        when(tradeCollisionRetry.recordHeldTrade(eq(USER), eq(row), any()))
                .thenReturn(new PortfolioService.HeldTradeAttempt("Recorded", true, Optional.empty()));
        PendingTradeRelease release = new PendingTradeRelease(pendingTradeService, heldTradeService, tradeCollisionRetry,
                corporateActionRepository, corporateActionLegRepository, aliasService, stockRenameService, openingBackfill,
                brokerCreditImport);

        // When
        release.releaseAfterAliasesRegistered(new InstrumentAliasesRegistered());

        // Then
        verify(heldTradeService).resolveInstrument(row, "BAJAJ-AUTO");
        verify(tradeCollisionRetry).recordHeldTrade(eq(USER), eq(row), any());
    }

    @Test
    void releaseAll_whenReleasedSaleIsShort_staysHeldExceedsHolding() {
        // Given — W-596: a held sale whose release is short stays held EXCEEDS_HOLDING (W-586b)
        PendingTradeEntity sale = unknownRow("p-2", "BAJAJ AUTO", InstrumentAliasKind.BROKER_SYMBOL, TransactionType.SELL);
        SaleShortfall shortfall = new SaleShortfall(LocalDate.of(2024, 5, 2), 5, 0, Optional.empty());
        when(pendingTradeService.openRows(USER)).thenReturn(List.of(sale));
        when(aliasService.stockCodeOf(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.FYERS, "BAJAJ AUTO"))
                .thenReturn(Optional.of("BAJAJ-AUTO"));
        when(heldTradeService.resembled(USER, sale)).thenReturn(Optional.empty());
        when(tradeCollisionRetry.recordHeldTrade(eq(USER), eq(sale), any()))
                .thenReturn(new PortfolioService.HeldTradeAttempt(shortfall.heldReason(), false, Optional.of(shortfall)));
        PendingTradeRelease release = new PendingTradeRelease(pendingTradeService, heldTradeService, tradeCollisionRetry,
                corporateActionRepository, corporateActionLegRepository, aliasService, stockRenameService, openingBackfill,
                brokerCreditImport);

        // When
        PendingTradeReleaseResponse response = release.releaseAll(USER);

        // Then
        assertThat(response.recorded()).isEmpty();
        assertThat(response.stillPending()).containsExactly("p-2");
        verify(heldTradeService).restateExceedingSale(sale, shortfall);
    }

    @Test
    void releaseAll_whenResolvedCodeIsRetired_holdsRefusedOnRelease() {
        // Given — W-596 C4: the current-code check runs on release, on the resolved code
        PendingTradeEntity row = unknownRow("p-3", "OLDNAME", InstrumentAliasKind.BROKER_SYMBOL, TransactionType.BUY);
        when(pendingTradeService.openRows(USER)).thenReturn(List.of(row));
        when(aliasService.stockCodeOf(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.FYERS, "OLDNAME"))
                .thenReturn(Optional.of("RETIRED"));
        when(heldTradeService.resembled(USER, row)).thenReturn(Optional.empty());
        doThrow(new IllegalArgumentException("RETIRED was renamed to NEWCODE"))
                .when(stockRenameService).requireCurrentCode(any());
        PendingTradeRelease release = new PendingTradeRelease(pendingTradeService, heldTradeService, tradeCollisionRetry,
                corporateActionRepository, corporateActionLegRepository, aliasService, stockRenameService, openingBackfill,
                brokerCreditImport);

        // When
        PendingTradeReleaseResponse response = release.releaseAll(USER);

        // Then
        assertThat(response.failed()).containsKey("p-3");
        verify(heldTradeService).holdRefused("p-3", "RETIRED was renamed to NEWCODE");
    }

    private static BrokerTrade fyersTrade(int row, String symbol, LocalDate date, TransactionType side, double qty, double price) {
        return new BrokerTrade(row, symbol, InstrumentAliasKind.BROKER_SYMBOL, symbol, date, "NSE", AssetType.EQUITY,
                side, qty, price, "O" + row, LocalDateTime.of(date, java.time.LocalTime.of(10, 0)), null,
                TradeNature.DELIVERY, "CNC", TradeSettlement.NETTED);
    }

    private static PendingTradeEntity unknownRow(String id, String symbol, InstrumentAliasKind kind, TransactionType side) {
        PendingTradeEntity row = new PendingTradeEntity();
        row.setId(id);
        row.setEmail(USER.getEmail());
        row.setStatus(PendingTradeStatus.PENDING);
        row.setReasonCode(PendingReasonCode.UNKNOWN_INSTRUMENT);
        row.setReason(kind + " \"" + symbol + "\" is not registered");
        row.setSource(HeldTradeSource.BROKER_IMPORT);
        row.setTradeFlow(TradeFlow.V2);
        row.setStockCode(symbol);
        row.setInstrumentKind(kind);
        row.setBrokerName(BrokerName.FYERS);
        row.setAccountHolderId("h-1");
        row.setTransactionType(side);
        row.setQuantity(5);
        row.setPrice(8000);
        row.setTransactionDate(LocalDate.of(2024, 5, 2));
        AssetRequest req = new AssetRequest();
        req.setStockCode(symbol);
        req.setBrokerName(BrokerName.FYERS);
        req.setAccountHolderId("h-1");
        req.setTransactionType(side);
        req.setQuantity(5.0);
        req.setPrice(8000.0);
        req.setTransactionDate(LocalDate.of(2024, 5, 2));
        row.setAssetRequest(req);
        return row;
    }
}
