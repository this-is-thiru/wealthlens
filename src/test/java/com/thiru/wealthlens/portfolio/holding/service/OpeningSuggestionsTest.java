package com.thiru.wealthlens.portfolio.holding.service;

import static org.assertj.core.api.Assertions.assertThat;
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
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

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
                custodyTransferRepository, custodyTransferLotRepository, userChargeService, instrumentService), corporateActionRepository,
                coveredPeriods, securityMovementService);
        lenient().when(coveredPeriods.blockingGaps(USER, BrokerName.ZERODHA, HOLDER)).thenReturn(List.of());
        lenient().when(transactionRepository.findRecordedInTradeOrder(USER)).thenReturn(List.of());
        lenient().when(securityMovementRepository.findByEmailAndVoidedFalse(USER)).thenReturn(List.of());
        lenient().when(custodyTransferRepository.findByEmailAndVoidedFalse(USER)).thenReturn(List.of());
        lenient().when(corporateActionRepository.findByStockCodeAndTypeIn(
                eq("INFY"), eq(CorporateActionType.FILTERABLE_CORPORATE_ACTIONS))).thenReturn(List.of());
        lenient().when(securityMovementService.earliestRecordedEntryDate(INFY)).thenReturn(Optional.empty());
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
                Optional.of(150.0), Optional.empty(), List.of("p1", "p2")));
    }

    @Test
    void suggest_whenARecordedBuySitsBetweenHeldSales_subtractsTheBuyFromDeepestShortfall() {
        // Given
        PendingTradeEntity first = heldSale("p1", "INFY", LocalDate.of(2023, 5, 2), 50);
        PendingTradeEntity second = heldSale("p2", "INFY", LocalDate.of(2023, 6, 1), 100);
        TransactionEntity buy = recordedTrade("t1", "INFY", TransactionType.BUY, LocalDate.of(2023, 5, 20), 30);
        when(pendingTradeRepository.findByEmailAndStatusInOrder(USER, PendingTradeStatus.PENDING))
                .thenReturn(List.of(first, second));
        when(transactionRepository.findRecordedInTradeOrder(USER)).thenReturn(List.of(buy));
        when(securityMovementService.earliestRecordedEntryDate(INFY)).thenReturn(Optional.of(LocalDate.of(2023, 5, 20)));

        // When
        List<OpeningSuggestion> suggestions = service.suggest(USER);

        // Then — -50, then -20, then -120
        assertThat(suggestions).containsExactly(new OpeningSuggestion(
                "INFY", BrokerName.ZERODHA, HOLDER, LocalDate.of(2023, 5, 1),
                Optional.of(120.0), Optional.empty(), List.of("p1", "p2")));
    }

    @Test
    void suggest_whenARecordedBuyPrecedesTheFirstHeldSale_setsOpenOnBeforeThatBuy() {
        // Given
        PendingTradeEntity sale = heldSale("p1", "INFY", LocalDate.of(2023, 5, 10), 50);
        TransactionEntity earlierBuy = recordedTrade("t1", "INFY", TransactionType.BUY, LocalDate.of(2023, 4, 5), 20);
        when(pendingTradeRepository.findByEmailAndStatusInOrder(USER, PendingTradeStatus.PENDING))
                .thenReturn(List.of(sale));
        when(transactionRepository.findRecordedInTradeOrder(USER)).thenReturn(List.of(earlierBuy));
        when(securityMovementService.earliestRecordedEntryDate(INFY)).thenReturn(Optional.of(LocalDate.of(2023, 4, 5)));

        // When
        List<OpeningSuggestion> suggestions = service.suggest(USER);

        // Then — D is day before the earliest recorded entry, Q = 50 - 20 = 30
        assertThat(suggestions).containsExactly(new OpeningSuggestion(
                "INFY", BrokerName.ZERODHA, HOLDER, LocalDate.of(2023, 4, 4),
                Optional.of(30.0), Optional.empty(), List.of("p1")));
    }

    @Test
    void suggest_whenABonusFallsBetweenOpenOnAndLastHeldSale_returnsReasonWithoutQuantity() {
        // Given
        PendingTradeEntity first = heldSale("p1", "INFY", LocalDate.of(2023, 5, 2), 50);
        PendingTradeEntity second = heldSale("p2", "INFY", LocalDate.of(2023, 6, 1), 100);
        CorporateActionEntity bonus = new CorporateActionEntity();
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
                Optional.empty(), Optional.of(OpeningSuggestions.CORPORATE_ACTION_REASON), List.of("p1", "p2")));
    }

    @Test
    void suggest_whenAMergerFallsBetweenOpenOnAndLastHeldSale_returnsReasonWithoutQuantity() {
        // Given
        PendingTradeEntity first = heldSale("p1", "INFY", LocalDate.of(2023, 5, 2), 50);
        PendingTradeEntity second = heldSale("p2", "INFY", LocalDate.of(2023, 6, 1), 100);
        CorporateActionEntity merger = new CorporateActionEntity();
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
                Optional.empty(), Optional.of(OpeningSuggestions.CORPORATE_ACTION_REASON), List.of("p1", "p2")));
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
