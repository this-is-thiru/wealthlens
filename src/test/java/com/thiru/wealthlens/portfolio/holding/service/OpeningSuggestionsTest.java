package com.thiru.wealthlens.portfolio.holding.service;

import static com.thiru.wealthlens.testsupport.AnySpecification.anySpecification;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline.Range;
import com.thiru.wealthlens.portfolio.holding.dto.OpeningSuggestion;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferLotRepository;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TradeAmendmentRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;

@ExtendWith(MockitoExtension.class)
class OpeningSuggestionsTest {

    private static final String USER = "u@example.com";
    private static final String HOLDER = "holder-1";
    private static final HoldingKey INFY = new HoldingKey(USER, "INFY", BrokerName.ZERODHA, HOLDER);

    @Mock
    private PendingTradeRepository pendingTradeRepository;
    @Mock
    private TransactionRepository transactionRepository;
    @Mock
    private SecurityMovementRepository securityMovementRepository;
    @Mock
    private CustodyTransferRepository custodyTransferRepository;
    @Mock
    private CustodyTransferLotRepository custodyTransferLotRepository;
    @Mock
    private InstrumentService instrumentService;

    @Mock
    private UserChargeService userChargeService;
    @Mock
    private CorporateActionRepository corporateActionRepository;
    @Mock
    private CoveredPeriods coveredPeriods;
    @Mock
    private SecurityMovementService securityMovementService;

    private OpeningSuggestions service;

    @BeforeEach
    void setUp() {
        service = new OpeningSuggestions(pendingTradeRepository, new HoldingLedger(transactionRepository, mock(TradeAmendmentRepository.class), securityMovementRepository,
                custodyTransferRepository, custodyTransferLotRepository, userChargeService, instrumentService, mock(AccountHolders.class)), corporateActionRepository,
                coveredPeriods, securityMovementService, instrumentService);
        lenient().when(coveredPeriods.blockingGaps(USER, BrokerName.ZERODHA, HOLDER)).thenReturn(List.of());
        lenient().when(transactionRepository.findAll(anySpecification(), any(Sort.class))).thenReturn(List.of());
        lenient().when(securityMovementRepository.findAll(anySpecification(), any(Sort.class))).thenReturn(List.of());
        lenient().when(custodyTransferRepository.findAll(anySpecification(), any(Sort.class))).thenReturn(List.of());
        lenient().when(corporateActionRepository.findByStockCodeAndTypeIn(
                eq("INFY"), eq(CorporateActionType.FILTERABLE_CORPORATE_ACTIONS))).thenReturn(List.of());
        lenient().when(securityMovementService.earliestRecordedEntryDate(INFY)).thenReturn(Optional.empty());
        lenient().when(instrumentService.namesOf(Set.of("INFY"))).thenReturn(Map.of("INFY", "Infosys"));
    }

    @Test
    void suggest_whenTwoHeldSalesHaveNothingBeforeThem_returnsSumAndDayBeforeFirstSale() {
        // Given
        PendingTradeEntity first = heldSale("p1", "INFY", LocalDate.of(2023, 5, 2), 50);
        PendingTradeEntity second = heldSale("p2", "INFY", LocalDate.of(2023, 6, 1), 100);
        when(pendingTradeRepository.findByEmailAndStatusInOrder(USER, PendingTradeStatus.PENDING))
                .thenReturn(List.of(first, second));

        // When
        List<OpeningSuggestion> suggestions = service.suggest(USER);

        // Then
        assertThat(suggestions).containsExactly(new OpeningSuggestion(
                "INFY", BrokerName.ZERODHA, HOLDER, LocalDate.of(2023, 5, 1),
                Optional.of(150.0), Optional.empty(), List.of("p1", "p2"), Optional.of("Infosys"), Optional.empty(), List.of()));
    }

    @Test
    void suggest_whenARecordedBuySitsBetweenHeldSales_subtractsTheBuyFromDeepestShortfall() {
        // Given
        PendingTradeEntity first = heldSale("p1", "INFY", LocalDate.of(2023, 5, 2), 50);
        PendingTradeEntity second = heldSale("p2", "INFY", LocalDate.of(2023, 6, 1), 100);
        TransactionEntity buy = recordedTrade("t1", "INFY", TransactionType.BUY, LocalDate.of(2023, 5, 20), 30);
        when(pendingTradeRepository.findByEmailAndStatusInOrder(USER, PendingTradeStatus.PENDING))
                .thenReturn(List.of(first, second));
        when(transactionRepository.findAll(anySpecification(), any(Sort.class))).thenReturn(List.of(buy));
        when(securityMovementService.earliestRecordedEntryDate(INFY)).thenReturn(Optional.of(LocalDate.of(2023, 5, 20)));

        // When
        List<OpeningSuggestion> suggestions = service.suggest(USER);

        // Then — -50, then -20, then -120
        assertThat(suggestions).containsExactly(new OpeningSuggestion(
                "INFY", BrokerName.ZERODHA, HOLDER, LocalDate.of(2023, 5, 1),
                Optional.of(120.0), Optional.empty(), List.of("p1", "p2"), Optional.of("Infosys"), Optional.empty(), List.of()));
    }

    @Test
    void suggest_whenARecordedBuyPrecedesTheFirstHeldSale_setsOpenOnBeforeThatBuy() {
        // Given
        PendingTradeEntity sale = heldSale("p1", "INFY", LocalDate.of(2023, 5, 10), 50);
        TransactionEntity earlierBuy = recordedTrade("t1", "INFY", TransactionType.BUY, LocalDate.of(2023, 4, 5), 20);
        when(pendingTradeRepository.findByEmailAndStatusInOrder(USER, PendingTradeStatus.PENDING))
                .thenReturn(List.of(sale));
        when(transactionRepository.findAll(anySpecification(), any(Sort.class))).thenReturn(List.of(earlierBuy));
        when(securityMovementService.earliestRecordedEntryDate(INFY)).thenReturn(Optional.of(LocalDate.of(2023, 4, 5)));

        // When
        List<OpeningSuggestion> suggestions = service.suggest(USER);

        // Then — D is day before the earliest recorded entry, Q = 50 - 20 = 30
        assertThat(suggestions).containsExactly(new OpeningSuggestion(
                "INFY", BrokerName.ZERODHA, HOLDER, LocalDate.of(2023, 4, 4),
                Optional.of(30.0), Optional.empty(), List.of("p1"), Optional.of("Infosys"), Optional.empty(), List.of()));
    }

    @Test
    void suggest_whenABonusFallsBetweenOpenOnAndLastHeldSale_returnsReasonWithoutQuantity() {
        // Given
        PendingTradeEntity first = heldSale("p1", "INFY", LocalDate.of(2023, 5, 2), 50);
        PendingTradeEntity second = heldSale("p2", "INFY", LocalDate.of(2023, 6, 1), 100);
        CorporateActionEntity bonus = new CorporateActionEntity();
        bonus.setId("BONUS-1");
        bonus.setStockCode("INFY");
        bonus.setType(CorporateActionType.BONUS);
        bonus.setExDate(LocalDate.of(2023, 5, 15));
        when(pendingTradeRepository.findByEmailAndStatusInOrder(USER, PendingTradeStatus.PENDING))
                .thenReturn(List.of(first, second));
        when(corporateActionRepository.findByStockCodeAndTypeIn(
                eq("INFY"), eq(CorporateActionType.FILTERABLE_CORPORATE_ACTIONS))).thenReturn(List.of(bonus));

        // When
        List<OpeningSuggestion> suggestions = service.suggest(USER);

        // Then
        assertThat(suggestions).containsExactly(new OpeningSuggestion(
                "INFY", BrokerName.ZERODHA, HOLDER, LocalDate.of(2023, 5, 1),
                Optional.empty(), Optional.of(OpeningSuggestions.CORPORATE_ACTION_REASON), List.of("p1", "p2"), Optional.of("Infosys"),
                Optional.of(OpeningSuggestion.NoQuantityReason.CORPORATE_ACTION_BETWEEN),
                List.of(new OpeningSuggestion.EventBetween("BONUS-1", CorporateActionType.BONUS, LocalDate.of(2023, 5, 15)))));
    }

    @Test
    void suggest_whenAMergerFallsBetweenOpenOnAndLastHeldSale_returnsReasonWithoutQuantity() {
        // Given
        PendingTradeEntity first = heldSale("p1", "INFY", LocalDate.of(2023, 5, 2), 50);
        PendingTradeEntity second = heldSale("p2", "INFY", LocalDate.of(2023, 6, 1), 100);
        CorporateActionEntity merger = new CorporateActionEntity();
        merger.setId("MERGER-1");
        merger.setStockCode("INFY");
        merger.setType(CorporateActionType.MERGER);
        merger.setExDate(LocalDate.of(2023, 5, 15));
        when(pendingTradeRepository.findByEmailAndStatusInOrder(USER, PendingTradeStatus.PENDING))
                .thenReturn(List.of(first, second));
        when(corporateActionRepository.findByStockCodeAndTypeIn(
                eq("INFY"), eq(CorporateActionType.FILTERABLE_CORPORATE_ACTIONS))).thenReturn(List.of(merger));

        // When
        List<OpeningSuggestion> suggestions = service.suggest(USER);

        // Then
        assertThat(suggestions).containsExactly(new OpeningSuggestion(
                "INFY", BrokerName.ZERODHA, HOLDER, LocalDate.of(2023, 5, 1),
                Optional.empty(), Optional.of(OpeningSuggestions.CORPORATE_ACTION_REASON), List.of("p1", "p2"), Optional.of("Infosys"),
                Optional.of(OpeningSuggestion.NoQuantityReason.CORPORATE_ACTION_BETWEEN),
                List.of(new OpeningSuggestion.EventBetween("MERGER-1", CorporateActionType.MERGER, LocalDate.of(2023, 5, 15)))));
    }

    @Test
    void suggest_whenSeveralEventsAreOnFile_namesThoseBetweenOldestFirst() {
        // Given — the opening is on 1 May and the last waiting sale on 1 June: the events of 1 May and 2 June are not between
        when(pendingTradeRepository.findByEmailAndStatusInOrder(USER, PendingTradeStatus.PENDING)).thenReturn(List.of(
                heldSale("p1", "INFY", LocalDate.of(2023, 5, 2), 50), heldSale("p2", "INFY", LocalDate.of(2023, 6, 1), 100)));
        when(corporateActionRepository.findByStockCodeAndTypeIn(eq("INFY"), eq(CorporateActionType.FILTERABLE_CORPORATE_ACTIONS)))
                .thenReturn(List.of(event("after", LocalDate.of(2023, 6, 2), null), event("last-day", LocalDate.of(2023, 6, 1), null),
                        event("by-record-date", null, LocalDate.of(2023, 5, 10)), event("on-the-day", LocalDate.of(2023, 5, 1), null)));
        when(instrumentService.namesOf(Set.of("INFY"))).thenReturn(Map.of());

        // When
        OpeningSuggestion suggestion = service.suggest(USER).getFirst();

        // Then
        assertThat(suggestion.eventsBetween()).extracting(OpeningSuggestion.EventBetween::corporateActionId, OpeningSuggestion.EventBetween::date)
                .containsExactly(Tuple.tuple("by-record-date", LocalDate.of(2023, 5, 10)), Tuple.tuple("last-day", LocalDate.of(2023, 6, 1)));
        assertThat(suggestion.stockName()).isEmpty();
    }

    @Test
    void suggest_whenHeldSaleIsBehindABlockingGap_returnsNoSuggestion() {
        // Given
        PendingTradeEntity sale = heldSale("p1", "INFY", LocalDate.of(2023, 6, 1), 50);
        when(pendingTradeRepository.findByEmailAndStatusInOrder(USER, PendingTradeStatus.PENDING))
                .thenReturn(List.of(sale));
        when(coveredPeriods.blockingGaps(USER, BrokerName.ZERODHA, HOLDER))
                .thenReturn(List.of(new Range(LocalDate.of(2022, 4, 1), LocalDate.of(2023, 3, 31))));

        // When
        List<OpeningSuggestion> suggestions = service.suggest(USER);

        // Then
        assertThat(suggestions).isEmpty();
    }

    @Test
    void countSuggestibleHeldSales_whenOneIsUnblockedAndOneBehindGap_countsOnlyUnblocked() {
        // Given
        PendingTradeEntity unblocked = heldSale("p1", "INFY", LocalDate.of(2022, 3, 15), 10);
        unblocked.setIdempotencyKey("k1");
        PendingTradeEntity behindGap = heldSale("p2", "INFY", LocalDate.of(2023, 6, 1), 20);
        behindGap.setIdempotencyKey("k2");
        when(pendingTradeRepository.findByEmailAndStatusInOrder(USER, PendingTradeStatus.PENDING))
                .thenReturn(List.of(unblocked, behindGap));
        when(coveredPeriods.blockingGaps(USER, BrokerName.ZERODHA, HOLDER))
                .thenReturn(List.of(new Range(LocalDate.of(2022, 4, 1), LocalDate.of(2023, 3, 31))));

        // When
        int count = service.countSuggestibleHeldSales(USER, BrokerName.ZERODHA, HOLDER, Set.of("k1", "k2"));

        // Then
        assertThat(count).isEqualTo(1);
    }

    private static CorporateActionEntity event(String id, LocalDate exDate, LocalDate recordDate) {
        CorporateActionEntity event = new CorporateActionEntity();
        event.setId(id);
        event.setStockCode("INFY");
        event.setType(CorporateActionType.BONUS);
        event.setExDate(exDate);
        event.setRecordDate(recordDate);
        return event;
    }

    private static PendingTradeEntity heldSale(String id, String stockCode, LocalDate date, double quantity) {
        PendingTradeEntity row = new PendingTradeEntity();
        row.setId(id);
        row.setEmail(USER);
        row.setStockCode(stockCode);
        row.setBrokerName(BrokerName.ZERODHA);
        row.setAccountHolderId(HOLDER);
        row.setTransactionType(TransactionType.SELL);
        row.setTransactionDate(date);
        row.setQuantity(quantity);
        row.setStatus(PendingTradeStatus.PENDING);
        row.setReasonCode(PendingReasonCode.EXCEEDS_HOLDING);
        return row;
    }

    private static TransactionEntity recordedTrade(String id, String stockCode, TransactionType type, LocalDate date,
                                                   double quantity) {
        TransactionEntity row = new TransactionEntity();
        row.setId(id);
        row.setEmail(USER);
        row.setStockCode(stockCode);
        row.setBrokerName(BrokerName.ZERODHA);
        row.setAccountHolderId(HOLDER);
        row.setTransactionType(type);
        row.setTransactionDate(date);
        row.setQuantity(quantity);
        return row;
    }
}
