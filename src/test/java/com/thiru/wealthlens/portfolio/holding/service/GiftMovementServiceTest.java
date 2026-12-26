package com.thiru.wealthlens.portfolio.holding.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementRequest;
import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementResponse;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingEntries;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingReplay;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.LateTradeRebuild;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.ReplayedHolding;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.instrument.service.StockRenameService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.trade.service.DeliveryTradeCorrection;
import com.thiru.wealthlens.portfolio.trade.service.TemporaryTransactionService;
import com.thiru.wealthlens.portfolio.trade.service.TradeOutcomeService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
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

/** Gift and family-transfer movements (W-526): external credits, tracked giver debits, ESOP refusal and replay guards. */
@ExtendWith(MockitoExtension.class)
class GiftMovementServiceTest {

    private static final String EMAIL = "gift@example.com";
    private static final UserMail USER = UserMail.from(EMAIL);
    private static final String ISIN = "INE000A01011";
    private static final LocalDate PREVIOUS_DATE = LocalDate.of(2020, 1, 15);
    private static final LocalDate JAN_1 = LocalDate.of(2025, 1, 1);
    private static final LocalDate JAN_15 = LocalDate.of(2025, 1, 15);
    private static final LocalDate FEB_1 = LocalDate.of(2025, 2, 1);
    private static final LocalDate FEB_10 = LocalDate.of(2025, 2, 10);

    @Mock
    private SecurityMovementRepository securityMovementRepository;

    @Mock
    private AccountHolders accountHolders;

    @Mock
    private HoldingRebuild holdingRebuild;

    @Mock
    private PortfolioRepository portfolioRepository;

    @Mock
    private HoldingKeyLock holdingKeyLock;

    @Mock
    private StockRenameService stockRenameService;

    @Mock
    private LateTradeRebuild lateTradeRebuild;

    @Mock
    private DeliveryTradeCorrection deliveryTradeCorrection;

    @Mock
    private TemporaryTransactionService temporaryTransactionService;

    @Mock
    private UserChargeService userChargeService;

    @Mock
    private TradeOutcomeService tradeOutcomeService;

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private CustodyTransferRepository custodyTransferRepository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private SecurityMovementService service;
    private final AccountHolderEntity own = holder("own-id");
    private final AccountHolderEntity giver = holder("giver-id");
    private final AccountHolderEntity receiver = holder("receiver-id");

    @BeforeEach
    void setUp() {
        service = new SecurityMovementService(securityMovementRepository, accountHolders, holdingRebuild,
                portfolioRepository, holdingKeyLock, stockRenameService, lateTradeRebuild, deliveryTradeCorrection, userChargeService,
                tradeOutcomeService, temporaryTransactionService, transactionRepository, custodyTransferRepository, eventPublisher, mock(InstrumentService.class),
                Clock.systemUTC());
    }

    private static AccountHolderEntity holder(String id) {
        AccountHolderEntity holder = new AccountHolderEntity();
        holder.setId(id);
        holder.setEmail(EMAIL);
        return holder;
    }

    private void rebound(HoldingKey key) {
        when(holdingRebuild.rebuild(eq(USER), eq(key)))
                .thenReturn(new HoldingRebuildResult(HoldingRebuildStatus.REBUILT, null, List.of(), null, null, List.of()));
    }

    private static SecurityMovementRequest externalGift(Double unitCost, LocalDate previousDate, LocalDate movementDate) {
        return new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY, "ACME", "Acme Ltd", ISIN,
                MovementDirection.CREDIT, MovementReasonCode.GIFT, 10.0, movementDate, unitCost, null, null, "gift received",
                null, previousDate, null,
                null, null, null, null, null, null);
    }

    private static SecurityMovementRequest trackedGift(MovementDirection direction, String accountHolderId,
                                                       String counterpartyHolderId, double quantity, LocalDate movementDate) {
        return new SecurityMovementRequest(accountHolderId, BrokerName.ZERODHA, AssetType.EQUITY, "ACME", "Acme Ltd", ISIN,
                direction, MovementReasonCode.GIFT, quantity, movementDate, null, null, null, "gift", null, null,
                counterpartyHolderId,
                null, null, null, null, null, null);
    }

    @Test
    void record_whenExternalGiftCreditHasPreviousOwnerFacts_savesItAndRebuildsReceiver() {
        // Given
        when(accountHolders.resolve(eq(EMAIL), any())).thenReturn(own);
        rebound(new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "own-id"));

        // When
        SecurityMovementResponse response = service.record(USER, externalGift(250.0, PREVIOUS_DATE, FEB_1));

        // Then
        ArgumentCaptor<SecurityMovementEntity> saved = ArgumentCaptor.forClass(SecurityMovementEntity.class);
        verify(securityMovementRepository).save(saved.capture());
        SecurityMovementEntity movement = saved.getValue();
        assertThat(movement.getReasonCode()).isEqualTo(MovementReasonCode.GIFT);
        assertThat(movement.getDirection()).isEqualTo(MovementDirection.CREDIT);
        assertThat(movement.getPreviousOwnerAcquisitionDate()).isEqualTo(PREVIOUS_DATE);
        assertThat(movement.getCounterpartyHolderId()).isNull();
        assertMoney(250.0, movement.getUnitCost());
        assertThat(response.previousOwnerAcquisitionDate()).isEqualTo(PREVIOUS_DATE);
        verify(holdingRebuild).rebuild(USER, new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "own-id"));
    }

    @Test
    void record_whenExternalGiftCreditIsDatedAfterAnUnperformedSplit_isAccepted() {
        // Given — a split due on the gift date but not performed; an outside gift arrives after it
        when(accountHolders.resolve(eq(EMAIL), any())).thenReturn(own);
        rebound(new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "own-id"));
        CorporateActionEntity split = new CorporateActionEntity();
        split.setId("split-1");
        split.setStockCode("ACME");
        split.setType(com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType.STOCK_SPLIT);
        split.setRatio("2:1");
        split.setRecordDate(FEB_1);
        split.setExDate(FEB_1);
        lenient().when(temporaryTransactionService.dueActions(USER, "ACME", FEB_1, BrokerName.ZERODHA))
                .thenReturn(List.of(split));

        // When
        SecurityMovementResponse response = service.record(USER, externalGift(250.0, PREVIOUS_DATE, FEB_1));

        // Then
        assertThat(response.reasonCode()).isEqualTo(MovementReasonCode.GIFT);
        assertThat(response.movementDate()).isEqualTo(FEB_1);
        verify(securityMovementRepository).save(any(SecurityMovementEntity.class));
    }

    @Test
    void record_whenExternalFamilyTransferHasNoPreviousOwnerDate_refuses() {
        // Given
        SecurityMovementRequest request = new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY, "ACME",
                "Acme Ltd", ISIN, MovementDirection.CREDIT, MovementReasonCode.FAMILY_TRANSFER, 10.0, FEB_1, 250.0, null,
                null, null, null, null, null,
                null, null, null, null, null, null);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, request)).isInstanceOf(BadRequestException.class)
                .hasMessage("A FAMILY_TRANSFER gift needs the previous owner's acquisition date");
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenExternalGiftStatesNoCost_refuses() {
        // When / Then
        assertThatThrownBy(() -> service.record(USER, externalGift(null, PREVIOUS_DATE, FEB_1)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("A GIFT gift credit needs the previous owner's unit cost or total cost");
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenPreviousOwnerDateIsAfterGiftDate_refuses() {
        // When / Then
        assertThatThrownBy(() -> service.record(USER, externalGift(250.0, FEB_10, FEB_1)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("after the movement date");
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenTrackedGiverDebitsLots_reducesGiverFifoAndRecordsPairedRows() {
        // Given — giver holds 10 ACME bought 1 Jan; gives 4 with receiver tracked
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.of("giver-id")))).thenReturn(giver);
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.of("receiver-id")))).thenReturn(receiver);
        AssetEntity source = sourceLot("lot-1", 10.0, JAN_1);
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, "giver-id"))
                .thenReturn(List.of(source));
        rebound(new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "giver-id"));
        rebound(new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "receiver-id"));

        // When
        SecurityMovementResponse response = service.record(USER,
                trackedGift(MovementDirection.DEBIT, "giver-id", "receiver-id", 4.0, FEB_1));

        // Then — giver keeps 6, no sale row; debit and credit rows pair the move
        assertThat(response.direction()).isEqualTo(MovementDirection.DEBIT);
        assertThat(response.counterpartyHolderId()).isEqualTo("receiver-id");
        assertMoney(6.0, source.getQuantity());
        verify(portfolioRepository).save(source);
        ArgumentCaptor<SecurityMovementEntity> saved = ArgumentCaptor.forClass(SecurityMovementEntity.class);
        verify(securityMovementRepository, times(2)).save(saved.capture());
        SecurityMovementEntity debit = saved.getAllValues().stream()
                .filter(row -> row.getDirection() == MovementDirection.DEBIT).findFirst().orElseThrow();
        SecurityMovementEntity credit = saved.getAllValues().stream()
                .filter(row -> row.getDirection() == MovementDirection.CREDIT).findFirst().orElseThrow();
        assertThat(debit.getAccountHolderId()).isEqualTo("giver-id");
        assertThat(debit.getCounterpartyHolderId()).isEqualTo("receiver-id");
        assertMoney(4.0, debit.getQuantity());
        assertThat(credit.getAccountHolderId()).isEqualTo("receiver-id");
        assertThat(credit.getCounterpartyHolderId()).isEqualTo("giver-id");
        assertThat(credit.getReasonCode()).isEqualTo(MovementReasonCode.GIFT);
        assertMoney(4.0, credit.getQuantity());
        assertMoney(100.0, credit.getUnitCost());
        assertThat(credit.getPreviousOwnerAcquisitionDate()).isEqualTo(JAN_1);
        assertThat(credit.getMovementDate()).isEqualTo(FEB_1);
        verify(holdingRebuild).rebuild(USER, new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "giver-id"));
        verify(holdingRebuild).rebuild(USER, new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "receiver-id"));
        verify(deliveryTradeCorrection).priceSchemeSalesFrom(USER, new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "giver-id"), FEB_1);
        verify(deliveryTradeCorrection).priceSchemeSalesFrom(USER, new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "receiver-id"), FEB_1);
        InOrder locks = inOrder(holdingKeyLock);
        locks.verify(holdingKeyLock).holdFor(new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "giver-id"));
        locks.verify(holdingKeyLock).holdFor(new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "receiver-id"));
    }

    @Test
    void record_whenTrackedCreditNamesGiver_reducesGiverAndReturnsReceiverCredit() {
        // Given — receiver in accountHolderId, giver in counterpartyHolderId
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.of("receiver-id")))).thenReturn(receiver);
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.of("giver-id")))).thenReturn(giver);
        AssetEntity source = sourceLot("lot-1", 5.0, JAN_1);
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, "giver-id"))
                .thenReturn(List.of(source));
        rebound(new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "giver-id"));
        rebound(new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "receiver-id"));

        // When
        SecurityMovementResponse response = service.record(USER,
                trackedGift(MovementDirection.CREDIT, "receiver-id", "giver-id", 2.0, FEB_1));

        // Then
        assertThat(response.direction()).isEqualTo(MovementDirection.CREDIT);
        assertThat(response.accountHolderId()).isEqualTo("receiver-id");
        assertThat(response.previousOwnerAcquisitionDate()).isEqualTo(JAN_1);
        assertMoney(3.0, source.getQuantity());
    }

    @Test
    void record_whenGiftingAnEsopLot_recordsTheGiftCarryingDonorCostAndDate() {
        // Given — W-581 figure 1: 10 ESOP shares gifted 2025-06-01; recorded without Java refusal, carrying donor's cost and date
        LocalDate giftDate = LocalDate.of(2025, 6, 1);
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.of("giver-id")))).thenReturn(giver);
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.of("receiver-id")))).thenReturn(receiver);
        AssetEntity source = sourceLot("lot-1", 10.0, JAN_1);
        source.getBuyTransactionIds().add("m-esop");
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, "giver-id"))
                .thenReturn(List.of(source));
        when(securityMovementRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        rebound(new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "giver-id"));
        rebound(new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "receiver-id"));

        // When
        SecurityMovementResponse response = service.record(USER,
                trackedGift(MovementDirection.DEBIT, "giver-id", "receiver-id", 10.0, giftDate));

        // Then
        assertThat(response.direction()).isEqualTo(MovementDirection.DEBIT);
        assertThat(response.reasonCode()).isEqualTo(MovementReasonCode.GIFT);
        assertMoney(10.0, response.quantity());
        ArgumentCaptor<SecurityMovementEntity> saved = ArgumentCaptor.forClass(SecurityMovementEntity.class);
        verify(securityMovementRepository, times(2)).save(saved.capture());
        SecurityMovementEntity credit = saved.getAllValues().stream()
                .filter(m -> m.getDirection() == MovementDirection.CREDIT).findFirst().orElseThrow();
        assertThat(credit.getAccountHolderId()).isEqualTo("receiver-id");
        assertThat(credit.getPreviousOwnerAcquisitionDate()).isEqualTo(JAN_1);
        assertMoney(source.getPrice(), credit.getUnitCost());
        assertThat(credit.getCounterpartyLotId()).isEqualTo("m-esop");
    }

    @Test
    void record_whenGiverAndReceiverAreTheSameHolder_refusesNamingCustodyTransfers() {
        // Given
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.empty()))).thenReturn(own);
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.of("own-id")))).thenReturn(own);

        // When / Then
        assertThatThrownBy(() -> service.record(USER,
                trackedGift(MovementDirection.DEBIT, null, "own-id", 1.0, FEB_1)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("custody-transfers");
        verify(holdingKeyLock, never()).holdFor(any());
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenGiftQuantityExceedsHeld_refusesNamingHeldAndRequested() {
        // Given
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.of("giver-id")))).thenReturn(giver);
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.of("receiver-id")))).thenReturn(receiver);
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, "giver-id"))
                .thenReturn(List.of(sourceLot("lot-1", 2.0, JAN_1)));

        // When / Then
        assertThatThrownBy(() -> service.record(USER,
                trackedGift(MovementDirection.DEBIT, "giver-id", "receiver-id", 5.0, FEB_1)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("2 held").hasMessageContaining("5 requested");
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenGiftDatePrecedesTheLotAcquisition_refuses() {
        // Given — the only lot was acquired after the gift date
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.of("giver-id")))).thenReturn(giver);
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.of("receiver-id")))).thenReturn(receiver);
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, "giver-id"))
                .thenReturn(List.of(sourceLot("lot-1", 10.0, FEB_10)));

        // When / Then
        assertThatThrownBy(() -> service.record(USER,
                trackedGift(MovementDirection.DEBIT, "giver-id", "receiver-id", 1.0, FEB_1)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("before the lot's acquisition date");
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenTrackedGiftTakesHalfOfALotWithCharges_splitsChargesAndBreakdownBetweenBothHolders() {
        // Given — giver holds 100 ACME bought 1 Jan with ₹100 BROKERAGE; gives 50
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.of("giver-id")))).thenReturn(giver);
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.of("receiver-id")))).thenReturn(receiver);
        AssetEntity source = sourceLot("lot-1", 100.0, JAN_1);
        source.getBuyTransactionIds().add("buy-1");
        source.setBrokerCharges(100.0);
        source.setMiscCharges(20.0);
        source.setBuyChargeBreakup(new LinkedHashMap<>(Map.of("BROKERAGE", 100.0)));
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, "giver-id"))
                .thenReturn(List.of(source));
        rebound(new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "giver-id"));
        rebound(new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "receiver-id"));

        // When
        service.record(USER, trackedGift(MovementDirection.DEBIT, "giver-id", "receiver-id", 50.0, FEB_1));

        // Then — the giver keeps 50 with ₹50 and the receiver's credit carries ₹50 by code
        assertMoney(50.0, source.getQuantity());
        assertMoney(50.0, source.getBrokerCharges());
        assertMoney(10.0, source.getMiscCharges());
        assertThat(source.getBuyChargeBreakup()).containsEntry("BROKERAGE", 50.0);
        ArgumentCaptor<SecurityMovementEntity> saved = ArgumentCaptor.forClass(SecurityMovementEntity.class);
        verify(securityMovementRepository, times(2)).save(saved.capture());
        SecurityMovementEntity debit = saved.getAllValues().stream()
                .filter(row -> row.getDirection() == MovementDirection.DEBIT).findFirst().orElseThrow();
        SecurityMovementEntity credit = saved.getAllValues().stream()
                .filter(row -> row.getDirection() == MovementDirection.CREDIT).findFirst().orElseThrow();
        assertMoney(50.0, credit.getCharges());
        assertMoney(10.0, credit.getMiscCharges());
        assertThat(credit.getBuyChargeBreakup()).containsEntry("BROKERAGE", 50.0);
        assertThat(credit.getCounterpartyLotId()).isEqualTo("buy-1");
        assertThat(credit.getCounterpartyMovementId()).isEqualTo(debit.getId());
    }

    @Test
    void record_whenWholeLotIsGifted_carriesAllTheChargesAndBreakdown() {
        // Given — 100 shares with ₹100 BROKERAGE, given whole
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.of("giver-id")))).thenReturn(giver);
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.of("receiver-id")))).thenReturn(receiver);
        AssetEntity source = sourceLot("lot-1", 100.0, JAN_1);
        source.getBuyTransactionIds().add("buy-1");
        source.setBrokerCharges(100.0);
        source.setBuyChargeBreakup(new LinkedHashMap<>(Map.of("BROKERAGE", 100.0)));
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, "giver-id"))
                .thenReturn(List.of(source));
        rebound(new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "giver-id"));
        rebound(new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "receiver-id"));

        // When
        service.record(USER, trackedGift(MovementDirection.DEBIT, "giver-id", "receiver-id", 100.0, FEB_1));

        // Then — the exhausted lot goes and the credit carries ₹100 in total and by code
        verify(portfolioRepository).deleteAllById(List.of("lot-1"));
        ArgumentCaptor<SecurityMovementEntity> saved = ArgumentCaptor.forClass(SecurityMovementEntity.class);
        verify(securityMovementRepository, times(2)).save(saved.capture());
        SecurityMovementEntity credit = saved.getAllValues().stream()
                .filter(row -> row.getDirection() == MovementDirection.CREDIT).findFirst().orElseThrow();
        assertMoney(100.0, credit.getCharges());
        assertThat(credit.getBuyChargeBreakup()).containsEntry("BROKERAGE", 100.0);
    }

    @Test
    void record_whenATrackedGiftIsDueDuringACorporateAction_refusesNamingTheSplit() {
        // Given — a 2:1 split due on the gift date and not performed
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.of("giver-id")))).thenReturn(giver);
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.of("receiver-id")))).thenReturn(receiver);
        CorporateActionEntity split = new CorporateActionEntity();
        split.setId("split-1");
        split.setStockCode("ACME");
        split.setType(com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType.STOCK_SPLIT);
        split.setRatio("2:1");
        split.setRecordDate(FEB_1);
        split.setExDate(FEB_1);
        when(temporaryTransactionService.dueActions(USER, "ACME", FEB_1, BrokerName.ZERODHA))
                .thenReturn(List.of(split));

        // When / Then
        assertThatThrownBy(() -> service.record(USER,
                trackedGift(MovementDirection.DEBIT, "giver-id", "receiver-id", 4.0, FEB_1)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("STOCK_SPLIT").hasMessageContaining("split-1");
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void replay_whenSalePrecedesGiftCredit_refusesTheSale() {
        // Given — a gift credited 1 Feb, previous owner acquired 1 Jan; sale attempted 15 Jan at the receiver
        SecurityMovementEntity gift = giftCredit("m-gift", "receiver-id", 4.0, PREVIOUS_DATE, FEB_1);
        TransactionEntity sale = sell("sell-1", "receiver-id", 1.0, JAN_15);
        HoldingEntries entries = new HoldingEntries(List.of(sale), Map.of(), List.of(), List.of(gift), List.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — the lot's acquisition date is the prior owner's, but it is unavailable until the gift date
        assertThat(replayed.refusedSales()).containsKey("sell-1");
        AssetEntity lot = replayed.lots().getFirst();
        assertThat(lot.getTransactionDate()).isEqualTo(PREVIOUS_DATE);
        assertMoney(4.0, lot.getQuantity());
    }

    @Test
    void replay_whenGiftIsSoldAfterTheGiftDate_carriesGiftModeAndPriorOwnerDate() {
        // Given — sale on 10 Feb after the 1 Feb credit
        SecurityMovementEntity gift = giftCredit("m-gift", "receiver-id", 4.0, PREVIOUS_DATE, FEB_1);
        TransactionEntity sale = sell("sell-1", "receiver-id", 2.0, FEB_10);
        HoldingEntries entries = new HoldingEntries(List.of(sale), Map.of(), List.of(), List.of(gift), List.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — 2 × ₹100 = ₹200 bought, 2 × ₹150 = ₹300 sold, ₹100 net, GIFT with the prior owner's date
        assertThat(replayed.refusedSales()).isEmpty();
        var row = replayed.rowsBySale().get("sell-1").getFirst();
        assertThat(row.getAcquisitionMode()).isEqualTo(AcquisitionMode.GIFT);
        assertThat(row.getBuyDate()).isEqualTo(PREVIOUS_DATE);
        assertMoney(200.0, row.getTotalBuyValue());
        assertMoney(300.0, row.getTotalSellValue());
        assertMoney(100.0, row.getNetProfit());
    }

    @Test
    void replay_whenGiverDebitMovementReplays_reducesLotsWithoutATradeOutcome() {
        // Given — giver bought 10 on 1 Jan, debit gift of 4 on 1 Feb
        TransactionEntity buy = trade("buy-1", TransactionType.BUY, 10.0, JAN_1);
        SecurityMovementEntity debit = giftCredit("m-gift-debit", "giver-id", 4.0, null, FEB_1);
        debit.setDirection(MovementDirection.DEBIT);
        debit.setAccountHolderId("giver-id");
        debit.setCounterpartyHolderId("receiver-id");
        HoldingEntries entries = new HoldingEntries(List.of(buy), Map.of(), List.of(), List.of(debit), List.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — no sale row and 6 units remain
        assertThat(replayed.rowsBySale()).isEmpty();
        assertMoney(6.0, replayed.lots().getFirst().getQuantity());
    }

    private static AssetEntity sourceLot(String id, double quantity, LocalDate date) {
        AssetEntity lot = new AssetEntity();
        lot.setId(id);
        lot.setEmail(EMAIL);
        lot.setAccountHolderId("giver-id");
        lot.setStockCode("ACME");
        lot.setStockName("Acme Ltd");
        lot.setIsin(ISIN);
        lot.setBrokerName(BrokerName.ZERODHA);
        lot.setAssetType(AssetType.EQUITY);
        lot.setQuantity(quantity);
        lot.setPrice(100.0);
        lot.setTransactionDate(date);
        lot.setSegment(TradeSegment.DELIVERY);
        return lot;
    }

    private static SecurityMovementEntity giftCredit(String id, String holderId, double quantity, LocalDate previousDate,
                                                     LocalDate movementDate) {
        SecurityMovementEntity movement = new SecurityMovementEntity();
        movement.setId(id);
        movement.setEmail(EMAIL);
        movement.setAccountHolderId(holderId);
        movement.setBrokerName(BrokerName.ZERODHA);
        movement.setAssetType(AssetType.EQUITY);
        movement.setStockCode("ACME");
        movement.setStockName("Acme Ltd");
        movement.setIsin(ISIN);
        movement.setDirection(MovementDirection.CREDIT);
        movement.setReasonCode(MovementReasonCode.GIFT);
        movement.setQuantity(quantity);
        movement.setMovementDate(movementDate);
        movement.setPreviousOwnerAcquisitionDate(previousDate);
        movement.setUnitCost(100.0);
        movement.setCharges(0.0);
        movement.setVoided(false);
        return movement;
    }

    private static TransactionEntity sell(String id, String holderId, double quantity, LocalDate date) {
        TransactionEntity sale = trade(id, TransactionType.SELL, quantity, date);
        sale.setAccountHolderId(holderId);
        sale.setPrice(150.0);
        return sale;
    }

    private static TransactionEntity trade(String id, TransactionType side, double quantity, LocalDate date) {
        TransactionEntity trade = new TransactionEntity();
        trade.setId(id);
        trade.setEmail(EMAIL);
        trade.setStockCode("ACME");
        trade.setStockName("Acme Ltd");
        trade.setIsin(ISIN);
        trade.setBrokerName(BrokerName.ZERODHA);
        trade.setAccountHolderId("giver-id");
        trade.setAssetType(AssetType.EQUITY);
        trade.setTransactionType(side);
        trade.setQuantity(quantity);
        trade.setPrice(100.0);
        trade.setTransactionDate(date);
        trade.setSegment(TradeSegment.DELIVERY);
        return trade;
    }
}
