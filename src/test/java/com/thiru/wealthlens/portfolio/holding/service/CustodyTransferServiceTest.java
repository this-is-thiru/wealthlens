package com.thiru.wealthlens.portfolio.holding.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.CustodyTransferRequest;
import com.thiru.wealthlens.portfolio.holding.dto.CustodyTransferResponse;
import com.thiru.wealthlens.portfolio.holding.dto.EntryRefusal;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.EntryRefusalReason;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferLotEntity;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferLotRepository;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.service.DeliveryTradeCorrection;
import com.thiru.wealthlens.portfolio.trade.service.PendingTradeRelease.SharesArrived;
import com.thiru.wealthlens.portfolio.trade.service.TradeCorporateActions;
import com.thiru.wealthlens.portfolio.trade.service.TradeOutcomeService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

/** Own-account inter-broker custody transfers: FIFO/named moves, lot facts, refusals and undo (W-525a). */
@ExtendWith(MockitoExtension.class)
class CustodyTransferServiceTest {

    private static final String EMAIL = "custody@example.com";
    private static final UserMail USER = UserMail.from(EMAIL);
    private static final String HOLDER_ID = "own-id";
    private static final LocalDate JAN_1 = LocalDate.of(2025, 1, 1);
    private static final LocalDate FEB_1 = LocalDate.of(2025, 2, 1);
    private static final LocalDate MAR_1 = LocalDate.of(2025, 3, 1);

    @Mock
    private CustodyTransferRepository custodyTransferRepository;

    @Mock
    private CustodyTransferLotRepository custodyTransferLotRepository;

    @Mock
    private PortfolioRepository portfolioRepository;

    @Mock
    private SecurityMovementRepository securityMovementRepository;

    @Mock
    private AccountHolders accountHolders;

    @Mock
    private HoldingKeyLock holdingKeyLock;

    @Mock
    private TradeCorporateActions tradeCorporateActions;

    @Mock
    private UserChargeService userChargeService;

    @Mock
    private TradeOutcomeService tradeOutcomeService;

    @Mock
    private TradeOutcomeRepository tradeOutcomeRepository;

    @Mock
    private DeliveryTradeCorrection deliveryTradeCorrection;

    @Mock
    private HoldingRebuild holdingRebuild;

    @Mock
    private InstrumentService instrumentService;

    @Spy
    private Clock clock = Clock.systemUTC();

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private CustodyTransferService service;

    private final AccountHolderEntity holder = new AccountHolderEntity();

    @BeforeEach
    void setUp() {
        holder.setId(HOLDER_ID);
        holder.setEmail(EMAIL);
    }

    private void givenHolder() {
        when(accountHolders.resolve(eq(EMAIL), any())).thenReturn(holder);
    }

    @Test
    void record_whenMovingPartlyAlongFifo_movesProRataChargesBreakupAndCopiesActions() {
        // Given — 10 ACME at ZERODHA, 4 moved to UPSTOX with FIFO
        givenHolder();
        CorporateActionEntity action = action("ca-1");
        AssetEntity source = lot("lot-1", BrokerName.ZERODHA, 10.0, JAN_1);
        source.setBrokerCharges(100.0);
        source.setMiscCharges(20.0);
        source.setBuyChargeBreakup(new LinkedHashMap<>(Map.of("BROKERAGE", 100.0)));
        source.getBuyTransactionIds().add("tx-1");
        source.getCorporateActions().add(action);
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, HOLDER_ID))
                .thenReturn(List.of(source));

        // When
        CustodyTransferResponse response = service.record(USER, request(4.0, null));

        // Then — 4 moved: 40 broker charges, 8 misc, 40 breakup; source keeps 6, 60, 12, 60
        verify(eventPublisher).publishEvent(new SharesArrived(key(BrokerName.UPSTOX)));
        verifyNoMoreInteractions(eventPublisher);
        assertThat(source.getQuantity()).isEqualTo(6.0);
        assertThat(source.getBrokerCharges()).isEqualTo(60.0);
        assertThat(source.getMiscCharges()).isEqualTo(12.0);
        assertThat(source.getBuyChargeBreakup()).containsEntry("BROKERAGE", 60.0);
        ArgumentCaptor<AssetEntity> saved = ArgumentCaptor.forClass(AssetEntity.class);
        verify(portfolioRepository, times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).filteredOn(lot -> BrokerName.UPSTOX == lot.getBrokerName())
                .singleElement().satisfies(lot -> assertThat(lot.getAvailableFrom()).isEqualTo(FEB_1));
        AssetEntity destination = saved.getAllValues().stream()
                .filter(asset -> asset.getBrokerName() == BrokerName.UPSTOX).findFirst().orElseThrow();
        assertThat(destination.getQuantity()).isEqualTo(4.0);
        assertThat(destination.getPrice()).isEqualTo(100.0);
        assertThat(destination.getTransactionDate()).isEqualTo(JAN_1);
        assertThat(destination.getBrokerCharges()).isEqualTo(40.0);
        assertThat(destination.getMiscCharges()).isEqualTo(8.0);
        assertThat(destination.getBuyChargeBreakup()).containsEntry("BROKERAGE", 40.0);
        assertThat(destination.getBuyTransactionIds()).containsExactly(destination.getId());
        assertThat(destination.getCorporateActions()).extracting(CorporateActionEntity::getId).containsExactly("ca-1");
        assertThat(destination.getSegment()).isEqualTo(TradeSegment.DELIVERY);
        assertThat(destination.getTransactionType()).isEqualTo(TransactionType.BUY);
        assertThat(response.fromBroker()).isEqualTo(BrokerName.ZERODHA);
        assertThat(response.toBroker()).isEqualTo(BrokerName.UPSTOX);
        assertThat(response.dpCharge()).isEqualTo(15.0);
        assertThat(response.lots()).singleElement().satisfies(link -> {
            assertThat(link.sourceLotId()).isEqualTo("tx-1");
            assertThat(link.movedQuantity()).isEqualTo(4.0);
            assertThat(link.originalAcquisitionDate()).isEqualTo(JAN_1);
            assertThat(link.unitCost()).isEqualTo(100.0);
            assertThat(link.allocatedBrokerCharges()).isEqualTo(40.0);
            assertThat(link.allocatedMiscCharges()).isEqualTo(8.0);
            assertThat(link.buyChargeBreakup()).containsEntry("BROKERAGE", 40.0);
            assertThat(link.acquisitionMode()).isEqualTo(AcquisitionMode.PURCHASE);
            assertThat(link.destinationLotId()).isEqualTo(destination.getId());
        });
        verify(custodyTransferRepository).save(any(CustodyTransferEntity.class));
        verify(custodyTransferLotRepository).saveAll(anyList());
    }

    @Test
    void record_whenOrdinaryLotHasItsChargesInUserCharges_splitsTheBreakdownAndNamesTheReceivedLotByItself() {
        // Given — 10 ACME with ₹100 BROKERAGE in user_charges, no breakdown on the lot; move 4
        givenHolder();
        AssetEntity source = lot("lot-1", BrokerName.ZERODHA, 10.0, JAN_1);
        source.setBrokerCharges(100.0);
        source.getBuyTransactionIds().add("buy-1");
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, HOLDER_ID))
                .thenReturn(List.of(source));
        UserChargeEntity charge = new UserChargeEntity();
        charge.setAmountByCode(new LinkedHashMap<>(Map.of("BROKERAGE", 100.0)));
        when(userChargeService.findOptionalForTransaction(EMAIL, "buy-1")).thenReturn(Optional.of(charge));
        when(tradeOutcomeService.buyChargesTakenFrom(USER, "lot-1")).thenReturn(Map.of());

        // When
        service.record(USER, request(4.0, null));

        // Then — source keeps ₹60 by code, destination gets ₹40, and the link names the source buy id
        assertThat(source.getBuyChargeBreakup()).containsEntry("BROKERAGE", 60.0);
        ArgumentCaptor<AssetEntity> saved = ArgumentCaptor.forClass(AssetEntity.class);
        verify(portfolioRepository, times(2)).save(saved.capture());
        AssetEntity destination = saved.getAllValues().stream()
                .filter(lot -> lot.getBrokerName() == BrokerName.UPSTOX).findFirst().orElseThrow();
        assertThat(destination.getBuyChargeBreakup()).containsEntry("BROKERAGE", 40.0);
        assertThat(destination.getBuyTransactionIds()).containsExactly(destination.getId());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<CustodyTransferLotEntity>> links = ArgumentCaptor.forClass(List.class);
        verify(custodyTransferLotRepository).saveAll(links.capture());
        assertThat(links.getValue()).singleElement().satisfies(link -> {
            assertThat(link.getSourceLotId()).isEqualTo("buy-1");
            assertThat(link.getBuyChargeBreakup()).containsEntry("BROKERAGE", 40.0);
        });
    }

    @Test
    void record_whenTransferDateIsBeforeAPerformedUnitChangingAction_refusesNamingIt() {
        // Given — a performed STOCK_SPLIT after the transfer date
        givenHolder();
        CorporateActionEntity split = action("split-1");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setExDate(MAR_1);
        when(tradeCorporateActions.performedActionsAfter(USER, "ACME", FEB_1.minusDays(1), BrokerName.ZERODHA))
                .thenReturn(List.of(split));

        // When / Then
        assertThatThrownBy(() -> service.record(USER, request(1.0, null))).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("STOCK_SPLIT").hasMessageContaining("split-1");
        verify(custodyTransferRepository, never()).save(any());
    }

    @Test
    void record_whenSourceLotIdsAreNamed_movesThoseLotsInNamedOrder() {
        // Given — two lots; the newer lot is named
        givenHolder();
        AssetEntity older = lot("lot-old", BrokerName.ZERODHA, 5.0, JAN_1);
        AssetEntity newer = lot("lot-new", BrokerName.ZERODHA, 5.0, FEB_1);
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, HOLDER_ID))
                .thenReturn(List.of(older, newer));
        CustodyTransferRequest request = new CustodyTransferRequest(null, BrokerName.ZERODHA, BrokerName.UPSTOX,
                AssetType.EQUITY, "ACME", "Acme Ltd", "INE000A01011", 3.0, MAR_1, 10.0, "move",
                List.of("lot-new"));

        // When
        CustodyTransferResponse response = service.record(USER, request);

        // Then — the newer lot moves 3, the older stays untouched
        assertThat(older.getQuantity()).isEqualTo(5.0);
        assertThat(newer.getQuantity()).isEqualTo(2.0);
        assertThat(response.lots()).singleElement().satisfies(link -> {
            assertThat(link.sourceLotId()).isEqualTo("lot-new");
            assertThat(link.originalAcquisitionDate()).isEqualTo(FEB_1);
        });
    }

    @Test
    void record_whenWholeLotIsMoved_deletesExhaustedSourceLot() {
        // Given — the entire 5-unit lot moves
        givenHolder();
        AssetEntity source = lot("lot-1", BrokerName.ZERODHA, 5.0, JAN_1);
        source.setBrokerCharges(50.0);
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, HOLDER_ID))
                .thenReturn(List.of(source));

        // When
        CustodyTransferResponse response = service.record(USER, request(5.0, null));

        // Then — the source is deleted and the destination keeps the whole cost
        assertThat(source.getQuantity()).isZero();
        assertThat(response.lots()).singleElement()
                .satisfies(link -> assertThat(link.movedQuantity()).isEqualTo(5.0));
        verify(portfolioRepository).deleteAllById(List.of("lot-1"));
        verify(portfolioRepository, never()).save(source);
    }

    @Test
    void record_whenBrokersAreTheSame_refuses() {
        // Given
        CustodyTransferRequest request = new CustodyTransferRequest(null, BrokerName.ZERODHA, BrokerName.ZERODHA,
                AssetType.EQUITY, "ACME", "Acme Ltd", "INE000A01011", 1.0, FEB_1, 0.0, null, null);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, request)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("two different brokers");
        verify(custodyTransferRepository, never()).save(any());
    }

    @Test
    void record_whenQuantityExceedsHeld_refusesNamingHeldAndRequested() {
        // Given — 5 held, 6 requested
        givenHolder();
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, HOLDER_ID))
                .thenReturn(List.of(lot("lot-1", BrokerName.ZERODHA, 5.0, JAN_1)));

        // When / Then
        assertThatThrownBy(() -> service.record(USER, request(6.0, null))).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("5 held").hasMessageContaining("6 requested");
        verify(custodyTransferRepository, never()).save(any());
    }

    @Test
    void record_whenSelectedLotIsAfterTransferDate_refuses() {
        // Given — the lot was acquired after the transfer date
        givenHolder();
        AssetEntity source = lot("lot-1", BrokerName.ZERODHA, 5.0, FEB_1);
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, HOLDER_ID))
                .thenReturn(List.of(source));
        CustodyTransferRequest request = new CustodyTransferRequest(null, BrokerName.ZERODHA, BrokerName.UPSTOX,
                AssetType.EQUITY, "ACME", "Acme Ltd", "INE000A01011", 1.0, JAN_1, 0.0, null, null);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, request)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("after the transfer date");
        verify(custodyTransferRepository, never()).save(any());
    }

    @Test
    void record_whenNamedSourceLotDoesNotBelongToHolding_refuses() {
        // Given
        givenHolder();
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, HOLDER_ID))
                .thenReturn(List.of(lot("lot-1", BrokerName.ZERODHA, 5.0, JAN_1)));

        // When / Then
        assertThatThrownBy(() -> service.record(USER, request(1.0, List.of("missing-lot"))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("missing-lot").hasMessageContaining("not an open DELIVERY lot");
    }

    @Test
    void record_whenAssetTypeIsNotSecurity_refuses() {
        // Given
        CustodyTransferRequest request = new CustodyTransferRequest(null, BrokerName.ZERODHA, BrokerName.UPSTOX,
                AssetType.FD, "ACME", "Acme Ltd", null, 1.0, FEB_1, 0.0, null, null);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, request)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("moves a security");
        verify(accountHolders, never()).resolve(any(), any());
    }

    @Test
    void record_whenDpChargeIsNegative_refuses() {
        // Given
        CustodyTransferRequest request = new CustodyTransferRequest(null, BrokerName.ZERODHA, BrokerName.UPSTOX,
                AssetType.EQUITY, "ACME", "Acme Ltd", "INE000A01011", 1.0, FEB_1, -1.0, null, null);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, request)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("DP charge cannot be negative");
    }

    @Test
    void record_whenPendingCorporateActionIsDue_refuses() {
        // Given — a bonus due on the transfer date and not performed
        givenHolder();
        CorporateActionEntity due = action("ca-due");
        when(tradeCorporateActions.dueActions(USER, "ACME", FEB_1, BrokerName.ZERODHA)).thenReturn(List.of(due));

        // When / Then
        assertThatThrownBy(() -> service.record(USER, request(1.0, null))).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("corporate action").hasMessageContaining("has not been performed");
        verify(portfolioRepository, never()).findByEmailAndBrokerNameAndAccountHolderId(any(), any(), any());
    }

    @Test
    void record_whenActionIsPerformedOnlyAtTheSender_refusesNamingTheReceivingBroker() {
        // Given — performed at ZERODHA, still due at UPSTOX, where nothing is held yet
        givenHolder();
        when(tradeCorporateActions.dueActions(USER, "ACME", FEB_1, BrokerName.ZERODHA)).thenReturn(List.of());
        when(tradeCorporateActions.dueActions(USER, "ACME", FEB_1, BrokerName.UPSTOX))
                .thenReturn(List.of(action("ca-due")));

        // When / Then
        assertThatThrownBy(() -> service.record(USER, request(1.0, null))).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("ca-due").hasMessageContaining("has not been performed at UPSTOX; perform it there");
    }

    @Test
    void record_whenTwoBrokersAreLocked_locksInDeterministicNameOrder() {
        // Given — from UPSTOX to ZERODHA, names sorted UPSTOX before ZERODHA
        givenHolder();
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.UPSTOX, HOLDER_ID))
                .thenReturn(List.of(lot("lot-1", BrokerName.UPSTOX, 5.0, JAN_1)));
        CustodyTransferRequest request = new CustodyTransferRequest(null, BrokerName.UPSTOX, BrokerName.ZERODHA,
                AssetType.EQUITY, "ACME", "Acme Ltd", "INE000A01011", 1.0, FEB_1, 0.0, null, null);

        // When
        service.record(USER, request);

        // Then
        InOrder locks = inOrder(holdingKeyLock);
        locks.verify(holdingKeyLock).holdFor(new HoldingKey(EMAIL, "ACME", BrokerName.UPSTOX, HOLDER_ID));
        locks.verify(holdingKeyLock).holdFor(new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, HOLDER_ID));
    }

    @Test
    void voidTransfer_whenDestinationUntouched_restoresSourceAndDeletesDestination() {
        // Given — partial move left source lot with 6, destination has 4 and nothing was sold or acted on
        CustodyTransferEntity transfer = transfer("t-1");
        CustodyTransferLotEntity link = link("l-1", "t-1", "lot-1", "dest-1", 4.0, 40.0, 8.0);
        AssetEntity source = lot("lot-1", BrokerName.ZERODHA, 6.0, JAN_1);
        source.setBrokerCharges(60.0);
        source.setMiscCharges(12.0);
        source.setBuyChargeBreakup(new LinkedHashMap<>(Map.of("BROKERAGE", 60.0)));
        AssetEntity destination = lot("dest-1", BrokerName.UPSTOX, 4.0, JAN_1);
        destination.getCorporateActions().add(action("ca-1"));
        when(custodyTransferRepository.findById("t-1")).thenReturn(Optional.of(transfer));
        when(custodyTransferLotRepository.findByTransferId("t-1")).thenReturn(List.of(link));
        when(portfolioRepository.findById("dest-1")).thenReturn(Optional.of(destination));
        when(portfolioRepository.findByEmail(EMAIL)).thenReturn(List.of(source));

        // When
        CustodyTransferResponse response = service.voidTransfer(USER, "t-1", Optional.empty());

        // Then — source restored, destination deleted, transfer voided
        assertThat(transfer.isVoided()).isTrue();
        assertThat(response.voided()).isTrue();
        assertThat(source.getQuantity()).isEqualTo(10.0);
        assertThat(source.getBrokerCharges()).isEqualTo(100.0);
        assertThat(source.getMiscCharges()).isEqualTo(20.0);
        assertThat(source.getBuyChargeBreakup()).containsEntry("BROKERAGE", 100.0);
        verify(portfolioRepository).save(source);
        verify(portfolioRepository).deleteAllById(List.of("dest-1"));
        verify(custodyTransferRepository).save(transfer);
    }

    @Test
    void voidTransfer_whenSourceLotWasDeleted_recreatesItWithOriginalIdAndFacts() {
        // Given — full move deleted source; undo recreates it from the destination copy and link facts
        CustodyTransferEntity transfer = transfer("t-1");
        CustodyTransferLotEntity link = link("l-1", "t-1", "buy-1", "dest-1", 5.0, 50.0, 10.0);
        AssetEntity destination = lot("dest-1", BrokerName.UPSTOX, 5.0, JAN_1);
        destination.getCorporateActions().add(action("ca-1"));
        destination.getBuyTransactionIds().add("dest-1");
        when(custodyTransferRepository.findById("t-1")).thenReturn(Optional.of(transfer));
        when(custodyTransferLotRepository.findByTransferId("t-1")).thenReturn(List.of(link));
        when(portfolioRepository.findById("dest-1")).thenReturn(Optional.of(destination));
        when(portfolioRepository.findByEmail(EMAIL)).thenReturn(List.of());

        // When
        service.voidTransfer(USER, "t-1", Optional.empty());

        // Then — the source returns under its buy id at ZERODHA, naming itself
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AssetEntity>> restored = ArgumentCaptor.forClass(List.class);
        verify(portfolioRepository).saveAll(restored.capture());
        assertThat(restored.getValue()).singleElement().satisfies(source -> {
            assertThat(source.getId()).isEqualTo("buy-1");
            assertThat(source.getBrokerName()).isEqualTo(BrokerName.ZERODHA);
            assertThat(source.getAccountHolderId()).isEqualTo(HOLDER_ID);
            assertThat(source.getQuantity()).isEqualTo(5.0);
            assertThat(source.getTransactionDate()).isEqualTo(JAN_1);
            assertThat(source.getPrice()).isEqualTo(100.0);
            assertThat(source.getBrokerCharges()).isEqualTo(50.0);
            assertThat(source.getMiscCharges()).isEqualTo(10.0);
            assertThat(source.getBuyTransactionIds()).containsExactly("buy-1");
            assertThat(source.getCorporateActions()).extracting(CorporateActionEntity::getId).containsExactly("ca-1");
        });
        verify(portfolioRepository).deleteAllById(List.of("dest-1"));
        verify(custodyTransferRepository).save(transfer);
    }

    @Test
    void voidTransfer_whenWholeLotMovedAfterAnEarlierSale_recreatesItsChargesAndAllocation() {
        // Given — 10 bought with ₹100, 4 sold (₹40 allocated), the 6 left moved whole
        givenHolder();
        AssetEntity source = lot("lot-1", BrokerName.ZERODHA, 6.0, JAN_1);
        source.setBrokerCharges(100.0);
        source.setAllocatedBuyCharges(40.0);
        source.setBuyChargeBreakup(new LinkedHashMap<>(Map.of("BROKERAGE", 100.0)));
        source.getBuyTransactionIds().add("buy-1");

        // When
        AssetEntity recreated = recreatedSourceAfterWholeMove(source, request(6.0, null),
                Map.of("BROKERAGE", 40.0));

        // Then — 6 units, charges ₹100, allocated ₹40, and breakdown stays the link's ₹60
        assertThat(recreated.getQuantity()).isEqualTo(6.0);
        assertThat(recreated.getBrokerCharges()).isEqualTo(100.0);
        assertThat(recreated.getAllocatedBuyCharges()).isEqualTo(40.0);
        assertThat(recreated.getBuyChargeBreakup()).containsEntry("BROKERAGE", 60.0);
    }

    @Test
    void voidTransfer_whenWholeEsopLotMoved_restoresItsAvailableFrom() {
        // Given — an ESOP lot allotted 1 Jan, credited 2 Feb, moved whole on 1 Mar
        givenHolder();
        LocalDate credited = LocalDate.of(2025, 2, 2);
        AssetEntity source = lot("esop-lot", BrokerName.ZERODHA, 10.0, JAN_1);
        source.setAvailableFrom(credited);
        source.getBuyTransactionIds().add("m-esop");
        CustodyTransferRequest request = new CustodyTransferRequest(null, BrokerName.ZERODHA, BrokerName.UPSTOX,
                AssetType.EQUITY, "ACME", "Acme Ltd", "INE000A01011", 10.0, MAR_1, 0.0, null, null);

        // When
        AssetEntity recreated = recreatedSourceAfterWholeMove(source, request, Map.of());

        // Then — available only from its credit date again
        assertThat(recreated.getAvailableFrom()).isEqualTo(credited);
    }

    private AssetEntity recreatedSourceAfterWholeMove(AssetEntity source, CustodyTransferRequest request,
                                                      Map<String, Double> takenBreakup) {
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, request.fromBroker(), HOLDER_ID))
                .thenReturn(List.of(source));
        when(tradeOutcomeService.buyChargesTakenFrom(USER, source.getId())).thenReturn(takenBreakup);
        service.record(USER, request);
        ArgumentCaptor<AssetEntity> destinationCaptor = ArgumentCaptor.forClass(AssetEntity.class);
        verify(portfolioRepository).save(destinationCaptor.capture());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<CustodyTransferLotEntity>> links = ArgumentCaptor.forClass(List.class);
        verify(custodyTransferLotRepository).saveAll(links.capture());
        ArgumentCaptor<CustodyTransferEntity> transferCaptor = ArgumentCaptor.forClass(CustodyTransferEntity.class);
        verify(custodyTransferRepository).save(transferCaptor.capture());
        AssetEntity destination = destinationCaptor.getValue();
        CustodyTransferEntity transfer = transferCaptor.getValue();
        when(custodyTransferRepository.findById(transfer.getId())).thenReturn(Optional.of(transfer));
        when(custodyTransferLotRepository.findByTransferId(transfer.getId())).thenReturn(links.getValue());
        when(portfolioRepository.findById(destination.getId())).thenReturn(Optional.of(destination));
        when(portfolioRepository.findByEmail(EMAIL)).thenReturn(List.of());
        service.voidTransfer(USER, transfer.getId(), Optional.empty());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AssetEntity>> restored = ArgumentCaptor.forClass(List.class);
        verify(portfolioRepository).saveAll(restored.capture());
        return restored.getValue().getFirst();
    }

    @Test
    void voidTransfer_whenDestinationWasSold_rebuildsBothHoldingsInsteadOfMovingTheLotBack() {
        // Given — a sale consumed the destination lot
        CustodyTransferEntity transfer = givenSoldTransfer();
        when(holdingRebuild.rebuild(eq(USER), any())).thenReturn(rebuilt(HoldingRebuildStatus.REBUILT, null));

        // When
        service.voidTransfer(USER, "t-1", Optional.empty());

        // Then
        assertThat(transfer.isVoided()).isTrue();
        verify(portfolioRepository, never()).deleteAllById(anyList());
        InOrder order = inOrder(custodyTransferRepository, deliveryTradeCorrection, holdingRebuild);
        order.verify(custodyTransferRepository).save(transfer);
        order.verify(deliveryTradeCorrection).priceSchemeSalesFrom(USER, key(BrokerName.ZERODHA), FEB_1);
        order.verify(holdingRebuild).rebuild(USER, key(BrokerName.ZERODHA));
        order.verify(deliveryTradeCorrection).priceSchemeSalesFrom(USER, key(BrokerName.UPSTOX), FEB_1);
        order.verify(holdingRebuild).rebuild(USER, key(BrokerName.UPSTOX));
    }

    @Test
    void voidTransfer_whenTheRebuildIsRefused_refusesWithItsReason() {
        // Given
        givenSoldTransfer();
        when(holdingRebuild.rebuild(eq(USER), any())).thenReturn(rebuilt(HoldingRebuildStatus.REFUSED_NOT_REPLAYED, "a sale is short"));

        // When / Then
        assertThatThrownBy(() -> service.voidTransfer(USER, "t-1", Optional.empty())).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("not undone").hasMessageContaining("a sale is short");
    }

    @Test
    void voidTransfer_whenDestinationWasActedOn_refusesAndChangesNothing() {
        // Given
        CustodyTransferEntity transfer = transfer("t-1");
        CustodyTransferLotEntity link = link("l-1", "t-1", "lot-1", "dest-1", 4.0, 40.0, 8.0);
        AssetEntity destination = lot("dest-1", BrokerName.UPSTOX, 4.0, JAN_1);
        destination.setCorporateActions(new ArrayList<>(List.of(action("ca-1"), action("ca-2"))));
        when(custodyTransferRepository.findById("t-1")).thenReturn(Optional.of(transfer));
        when(custodyTransferLotRepository.findByTransferId("t-1")).thenReturn(List.of(link));
        when(portfolioRepository.findById("dest-1")).thenReturn(Optional.of(destination));

        // When / Then
        assertThatThrownBy(() -> service.voidTransfer(USER, "t-1", Optional.empty())).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("was acted on");
        assertThat(transfer.isVoided()).isFalse();
        verify(custodyTransferRepository, never()).save(any());
    }

    @Test
    void record_whenTheReceiverSoldOnTheTransferDay_rebuildsTheReceiver() {
        // Given
        givenHolder();
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, HOLDER_ID))
                .thenReturn(List.of(lot("lot-1", BrokerName.ZERODHA, 10.0, JAN_1)));
        when(tradeOutcomeRepository.findByEmail(EMAIL)).thenReturn(List.of(saleAt(BrokerName.UPSTOX, FEB_1)));
        when(holdingRebuild.rebuild(USER, key(BrokerName.UPSTOX))).thenReturn(rebuilt(HoldingRebuildStatus.UNCHANGED, null));

        // When
        service.record(USER, request(4.0, null));

        // Then
        verify(holdingRebuild).rebuild(USER, key(BrokerName.UPSTOX));
        verify(holdingRebuild, never()).rebuild(USER, key(BrokerName.ZERODHA));
    }

    @Test
    void record_whenOnlyEarlierOrOtherSalesExist_rebuildsNothing() {
        // Given
        givenHolder();
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, HOLDER_ID))
                .thenReturn(List.of(lot("lot-1", BrokerName.ZERODHA, 10.0, JAN_1)));
        when(tradeOutcomeRepository.findByEmail(EMAIL)).thenReturn(List.of(saleAt(BrokerName.UPSTOX, JAN_1),
                saleAt(BrokerName.ZERODHA, MAR_1)));

        // When
        service.record(USER, request(4.0, null));

        // Then
        verify(holdingRebuild, never()).rebuild(any(), any());
    }

    private CustodyTransferEntity givenSoldTransfer() {
        CustodyTransferEntity transfer = transfer("t-1");
        AssetEntity destination = lot("dest-1", BrokerName.UPSTOX, 4.0, JAN_1);
        destination.getCorporateActions().add(action("ca-1"));
        destination.setSellTransactionIds(new ArrayList<>(List.of("sell-1")));
        when(custodyTransferRepository.findById("t-1")).thenReturn(Optional.of(transfer));
        when(custodyTransferLotRepository.findByTransferId("t-1"))
                .thenReturn(List.of(link("l-1", "t-1", "lot-1", "dest-1", 4.0, 40.0, 8.0)));
        when(portfolioRepository.findById("dest-1")).thenReturn(Optional.of(destination));
        return transfer;
    }

    private static HoldingKey key(BrokerName broker) {
        return new HoldingKey(EMAIL, "ACME", broker, HOLDER_ID);
    }

    private static TradeOutcomeEntity saleAt(BrokerName broker, LocalDate date) {
        TradeOutcomeEntity sale = new TradeOutcomeEntity();
        sale.setEmail(EMAIL);
        sale.setStockCode("ACME");
        sale.setBrokerName(broker);
        sale.setAccountHolderId(HOLDER_ID);
        sale.setSellDate(date);
        return sale;
    }

    private static HoldingRebuildResult rebuilt(HoldingRebuildStatus status, String reason) {
        return new HoldingRebuildResult(status, reason, List.of(), null, null, List.of());
    }

    @Test
    void voidTransfer_whenAPerformedSplitFollowedTheTransfer_refusesNamingIt() {
        // Given — a split performed at the sender after the transfer
        CustodyTransferEntity transfer = transfer("t-1");
        CustodyTransferLotEntity link = link("l-1", "t-1", "lot-1", "dest-1", 4.0, 40.0, 8.0);
        CorporateActionEntity split = action("split-1");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setExDate(MAR_1);
        when(custodyTransferRepository.findById("t-1")).thenReturn(Optional.of(transfer));
        when(custodyTransferLotRepository.findByTransferId("t-1")).thenReturn(List.of(link));
        when(tradeCorporateActions.performedActionsAfter(USER, "ACME", FEB_1, BrokerName.ZERODHA))
                .thenReturn(List.of(split));

        // When / Then
        assertThatThrownBy(() -> service.voidTransfer(USER, "t-1", Optional.empty())).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("STOCK_SPLIT").hasMessageContaining("split-1");
        assertThat(transfer.isVoided()).isFalse();
        verify(portfolioRepository, never()).deleteAllById(anyList());
    }

    @Test
    void voidTransfer_whenAlreadyUndone_refuses() {
        // Given
        CustodyTransferEntity transfer = transfer("t-1");
        transfer.setVoided(true);
        when(custodyTransferRepository.findById("t-1")).thenReturn(Optional.of(transfer));

        // When / Then
        assertThatThrownBy(() -> service.voidTransfer(USER, "t-1", Optional.empty())).isInstanceOf(BadRequestException.class)
                .hasMessage("Custody transfer t-1 is already undone");
    }

    private static CustodyTransferRequest request(double quantity, List<String> sourceLotIds) {
        return new CustodyTransferRequest(null, BrokerName.ZERODHA, BrokerName.UPSTOX, AssetType.EQUITY, "ACME",
                "Acme Ltd", "INE000A01011", quantity, FEB_1, 15.0, "move", sourceLotIds);
    }

    private static AssetEntity lot(String id, BrokerName broker, double quantity, LocalDate date) {
        AssetEntity lot = new AssetEntity();
        lot.setId(id);
        lot.setEmail(EMAIL);
        lot.setAccountHolderId(HOLDER_ID);
        lot.setStockCode("ACME");
        lot.setStockName("Acme Ltd");
        lot.setIsin("INE000A01011");
        lot.setExchangeName("NSE");
        lot.setBrokerName(broker);
        lot.setPrice(100.0);
        lot.setQuantity(quantity);
        lot.setAssetType(AssetType.EQUITY);
        lot.setTransactionDate(date);
        lot.setSegment(TradeSegment.DELIVERY);
        lot.setTransactionType(TransactionType.BUY);
        return lot;
    }

    private static CorporateActionEntity action(String id) {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setId(id);
        action.setType(CorporateActionType.BONUS);
        return action;
    }

    private static CustodyTransferEntity transfer(String id) {
        CustodyTransferEntity transfer = new CustodyTransferEntity();
        transfer.setId(id);
        transfer.setEmail(EMAIL);
        transfer.setAccountHolderId(HOLDER_ID);
        transfer.setFromBroker(BrokerName.ZERODHA);
        transfer.setToBroker(BrokerName.UPSTOX);
        transfer.setAssetType(AssetType.EQUITY);
        transfer.setStockCode("ACME");
        transfer.setStockName("Acme Ltd");
        transfer.setIsin("INE000A01011");
        transfer.setQuantity(4.0);
        transfer.setTransferDate(FEB_1);
        transfer.setDpCharge(15.0);
        transfer.setVoided(false);
        return transfer;
    }

    private static CustodyTransferLotEntity link(String id, String transferId, String sourceId, String destinationId,
                                                 double quantity, double brokerCharges, double miscCharges) {
        CustodyTransferLotEntity link = new CustodyTransferLotEntity();
        link.setId(id);
        link.setTransferId(transferId);
        link.setSourceLotId(sourceId);
        link.setDestinationLotId(destinationId);
        link.setMovedQuantity(quantity);
        link.setOriginalAcquisitionDate(JAN_1);
        link.setUnitCost(100.0);
        link.setAllocatedBrokerCharges(brokerCharges);
        link.setAllocatedMiscCharges(miscCharges);
        link.setBuyChargeBreakup(new LinkedHashMap<>(Map.of("BROKERAGE", brokerCharges)));
        link.setAcquisitionMode(AcquisitionMode.PURCHASE);
        link.setCorporateActions(new ArrayList<>(List.of(action("ca-1"))));
        return link;
    }

    static Stream<Arguments> refusedRequests() {
        return Stream.of(
                arguments(EntryRefusalReason.TWO_BROKERS_NEEDED, moved(BrokerName.ZERODHA, AssetType.EQUITY, "ACME", 4.0, FEB_1, 15.0)),
                arguments(EntryRefusalReason.QUANTITY_NOT_ABOVE_NIL, moved(BrokerName.UPSTOX, AssetType.EQUITY, "ACME", 0.0, FEB_1, 15.0)),
                arguments(EntryRefusalReason.DATE_MISSING, moved(BrokerName.UPSTOX, AssetType.EQUITY, "ACME", 4.0, null, 15.0)),
                arguments(EntryRefusalReason.CHARGES_BELOW_NIL, moved(BrokerName.UPSTOX, AssetType.EQUITY, "ACME", 4.0, FEB_1, -1.0)),
                arguments(EntryRefusalReason.STOCK_MISSING, moved(BrokerName.UPSTOX, AssetType.EQUITY, " ", 4.0, FEB_1, 15.0)),
                arguments(EntryRefusalReason.KIND_NOT_MOVED, moved(BrokerName.UPSTOX, null, "ACME", 4.0, FEB_1, 15.0)));
    }

    @ParameterizedTest
    @MethodSource("refusedRequests")
    void record_whenTheRequestIsRefused_givesTheReasonAsACode(EntryRefusalReason expected, CustodyTransferRequest request) {
        // When / Then
        assertRefused(expected, () -> service.record(USER, request));
        verify(custodyTransferRepository, never()).save(any());
    }

    @Test
    void record_whenAChosenLotCannotBeMoved_givesTheReasonAsACode() {
        // Given — one lot on hand, bought after the day of the move
        givenHolder();
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, HOLDER_ID))
                .thenReturn(List.of(lot("lot-1", BrokerName.ZERODHA, 10.0, MAR_1)));

        // When / Then
        assertRefused(EntryRefusalReason.BOUGHT_AFTER_LEAVING, () -> service.record(USER, request(4.0, null)));
        assertRefused(EntryRefusalReason.LOT_NAMED_TWICE, () -> service.record(USER, request(4.0, List.of("lot-1", "lot-1"))));
        assertRefused(EntryRefusalReason.LOT_NOT_HELD, () -> service.record(USER, request(4.0, List.of("lot-9"))));
    }

    @Test
    void record_whenACompanyEventIsNotPerformed_givesTheReasonAsACode() {
        // Given
        givenHolder();
        CorporateActionEntity bonus = action("ca-1");
        bonus.setRecordDate(FEB_1);
        bonus.setExDate(FEB_1);
        when(tradeCorporateActions.dueActions(USER, "ACME", FEB_1, BrokerName.ZERODHA)).thenReturn(List.of(bonus));

        // When / Then
        assertRefused(EntryRefusalReason.CORPORATE_ACTION_DUE, () -> service.record(USER, request(4.0, null)));
    }

    @Test
    void voidTransfer_whenItIsNotOnFile_givesTheReasonAsACode() {
        // Given
        when(custodyTransferRepository.findById("none")).thenReturn(Optional.empty());

        // When / Then
        assertRefused(EntryRefusalReason.NOT_ON_FILE, () -> service.voidTransfer(USER, "none", Optional.empty()));
    }

    private static void assertRefused(EntryRefusalReason expected, ThrowingCallable entry) {
        assertThatThrownBy(entry).extracting("facts").isEqualTo(new EntryRefusal(expected, List.of(), List.of()));
    }

    private static CustodyTransferRequest moved(BrokerName toBroker, AssetType assetType, String stockCode, double quantity,
                                                LocalDate day, double dpCharge) {
        return new CustodyTransferRequest(null, BrokerName.ZERODHA, toBroker, assetType, stockCode, "Acme Ltd", "INE000A01011",
                quantity, day, dpCharge, "move", null);
    }
}
