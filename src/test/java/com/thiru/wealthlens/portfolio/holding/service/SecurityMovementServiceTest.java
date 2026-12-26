package com.thiru.wealthlens.portfolio.holding.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementRequest;
import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementResponse;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.OpeningSource;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.LateTradeRebuild;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.instrument.service.StockRenameService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.trade.service.DeliveryTradeCorrection;
import com.thiru.wealthlens.portfolio.trade.service.PendingTradeRelease.SharesArrived;
import com.thiru.wealthlens.portfolio.trade.service.TemporaryTransactionService;
import com.thiru.wealthlens.portfolio.trade.service.TradeOutcomeService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

/** Recording a credit movement (W-540h1): its required facts, its holder, and the key it rebuilds. */
@ExtendWith(MockitoExtension.class)
class SecurityMovementServiceTest {

    private static final String EMAIL = "movements@example.com";
    private static final UserMail USER = UserMail.from(EMAIL);
    private static final LocalDate CREDIT_DATE = LocalDate.of(2026, 2, 3);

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
    private UserChargeService userChargeService;

    @Mock
    private TradeOutcomeService tradeOutcomeService;

    @Mock
    private TemporaryTransactionService temporaryTransactionService;

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private CustodyTransferRepository custodyTransferRepository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private SecurityMovementService service;
    private final AccountHolderEntity holder = new AccountHolderEntity();

    @BeforeEach
    void setUp() {
        service = new SecurityMovementService(securityMovementRepository, accountHolders, holdingRebuild,
                portfolioRepository, holdingKeyLock, stockRenameService, lateTradeRebuild, deliveryTradeCorrection, userChargeService,
                tradeOutcomeService, temporaryTransactionService, transactionRepository, custodyTransferRepository, eventPublisher, mock(InstrumentService.class),
                Clock.systemUTC());
        holder.setId("own-id");
        holder.setEmail(EMAIL);
    }

    private void rebuildSucceeds() {
        when(holdingRebuild.rebuild(eq(USER), any(HoldingKey.class)))
                .thenReturn(new HoldingRebuildResult(HoldingRebuildStatus.REBUILT, null, List.of(), null, null, List.of()));
    }

    private static SecurityMovementRequest ipoCredit(Double unitCost) {
        return new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY, "MEESHO", "Meesho", "INE0VDM01015",
                MovementDirection.CREDIT, MovementReasonCode.IPO_CREDIT, 135.0, CREDIT_DATE, unitCost, null, null, "allotment",
                null, null, null,
                null, null, null, null, null, null);
    }

    private static SecurityMovementRequest opening(Double totalCost, AcquisitionMode mode, LocalDate acquisitionDate) {
        return new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY, "MEESHO", "Meesho", "INE0VDM01015",
                MovementDirection.CREDIT, MovementReasonCode.OPENING_POSITION, 10.0, CREDIT_DATE, null, totalCost, null,
                null, null, null, null, acquisitionDate, AcquisitionDateBound.EXACT, mode, null, null, null);
    }

    @Test
    void record_whenAnOpeningFollowsAnExistingOpening_refusesNamingTheEarlierMovement() {
        // Given
        LocalDate earlier = CREDIT_DATE.minusDays(1);
        SecurityMovementEntity existing = new SecurityMovementEntity();
        existing.setId("earlier-opening");
        existing.setEmail(EMAIL);
        existing.setAccountHolderId(holder.getId());
        existing.setStockCode("MEESHO");
        existing.setBrokerName(BrokerName.ZERODHA);
        existing.setReasonCode(MovementReasonCode.OPENING_POSITION);
        existing.setMovementDate(earlier);
        when(accountHolders.resolve(eq(EMAIL), any())).thenReturn(holder);
        when(securityMovementRepository.findByEmailAndStockCode(EMAIL, "MEESHO")).thenReturn(List.of(existing));
        SecurityMovementRequest request = opening(100.0, AcquisitionMode.PURCHASE, earlier);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, request)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("movement earlier-opening on " + earlier);
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenCustodyArrivesOnTheOpeningDate_refusesNamingTheTransfer() {
        // Given
        CustodyTransferEntity incoming = new CustodyTransferEntity();
        incoming.setId("incoming-transfer");
        incoming.setEmail(EMAIL);
        incoming.setAccountHolderId(holder.getId());
        incoming.setStockCode("MEESHO");
        incoming.setFromBroker(BrokerName.FYERS);
        incoming.setToBroker(BrokerName.ZERODHA);
        incoming.setTransferDate(CREDIT_DATE);
        when(accountHolders.resolve(eq(EMAIL), any())).thenReturn(holder);
        when(custodyTransferRepository.findByEmailAndVoidedFalse(EMAIL)).thenReturn(List.of(incoming));
        SecurityMovementRequest request = opening(100.0, AcquisitionMode.PURCHASE, CREDIT_DATE);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, request)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("custody transfer incoming-transfer on " + CREDIT_DATE);
        verify(securityMovementRepository, never()).save(any());
    }

    @ParameterizedTest
    @MethodSource("openingFields")
    void record_whenAnotherReasonCarriesAnOpeningField_refusesNamingTheField(String field, MovementReasonCode reason,
            LocalDate date, AcquisitionDateBound bound, AcquisitionMode mode, OpeningSource source, Boolean costUnknown) {
        // Given
        SecurityMovementRequest request = new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY,
                "MEESHO", "Meesho", "INE0VDM01015", MovementDirection.CREDIT, reason, 10.0, CREDIT_DATE, 100.0,
                null, null, null, null, null, null, date, bound, mode, source, costUnknown, null);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, request)).isInstanceOf(BadRequestException.class)
                .hasMessage("Only OPENING_POSITION accepts " + field);
        verify(securityMovementRepository, never()).save(any());
    }

    private static Stream<Arguments> openingFields() {
        return Stream.of(
                Arguments.of("acquisitionDate", MovementReasonCode.IPO_CREDIT, CREDIT_DATE, null, null, null, null),
                Arguments.of("acquisitionDateBound", MovementReasonCode.IPO_CREDIT, null, AcquisitionDateBound.EXACT, null, null, null),
                Arguments.of("acquisitionMode", MovementReasonCode.GIFT, null, null, AcquisitionMode.PURCHASE, null, null),
                Arguments.of("openingSource", MovementReasonCode.IPO_CREDIT, null, null, null, OpeningSource.HAND, null),
                Arguments.of("costUnknown", MovementReasonCode.IPO_CREDIT, null, null, null, null, Boolean.TRUE));
    }

    @Test
    void record_whenOpeningStatesCostUnknownWithoutCost_savesWithNullCosts() {
        // Given — W-586c figure 1 / C2: costUnknown = true with no unit or total cost
        SecurityMovementRequest request = new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY,
                "INFY", "Infosys", "INE009A01021", MovementDirection.CREDIT, MovementReasonCode.OPENING_POSITION, 150.0,
                LocalDate.of(2020, 4, 1), null, null, null, null, null, null, null,
                LocalDate.of(2019, 3, 31), AcquisitionDateBound.ON_OR_BEFORE, AcquisitionMode.PURCHASE, OpeningSource.HAND,
                Boolean.TRUE, null);
        when(accountHolders.resolve(eq(EMAIL), any())).thenReturn(holder);
        rebuildSucceeds();

        // When
        SecurityMovementResponse answer = service.record(USER, request);

        // Then
        assertThat(answer.unitCost()).isNull();
        assertThat(answer.totalCost()).isNull();
        verify(securityMovementRepository).save(any(SecurityMovementEntity.class));
    }

    @Test
    void record_whenOpeningStatesCostUnknownWithAStatedCost_refusesIt() {
        // Given — W-586c figure 5: costUnknown cannot be sent beside a unit or total cost
        SecurityMovementRequest withUnit = new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY,
                "INFY", "Infosys", "INE009A01021", MovementDirection.CREDIT, MovementReasonCode.OPENING_POSITION, 150.0,
                LocalDate.of(2020, 4, 1), 1000.0, null, null, null, null, null, null,
                LocalDate.of(2019, 3, 31), AcquisitionDateBound.EXACT, AcquisitionMode.PURCHASE, OpeningSource.HAND,
                Boolean.TRUE, null);
        SecurityMovementRequest withTotal = new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY,
                "INFY", "Infosys", "INE009A01021", MovementDirection.CREDIT, MovementReasonCode.OPENING_POSITION, 150.0,
                LocalDate.of(2020, 4, 1), null, 150000.0, null, null, null, null, null,
                LocalDate.of(2019, 3, 31), AcquisitionDateBound.EXACT, AcquisitionMode.PURCHASE, OpeningSource.HAND,
                Boolean.TRUE, null);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, withUnit)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("costUnknown");
        assertThatThrownBy(() -> service.record(USER, withTotal)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("costUnknown");
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenAnOpeningHasNoStatedCost_refusesIt() {
        // Given
        SecurityMovementRequest request = opening(null, AcquisitionMode.PURCHASE, CREDIT_DATE);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, request)).isInstanceOf(BadRequestException.class)
                .hasMessage("An opening position needs its unit cost or its total cost");
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenAPurchaseOpeningHasZeroCost_refusesIt() {
        // Given
        SecurityMovementRequest request = opening(0.0, AcquisitionMode.PURCHASE, CREDIT_DATE);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, request)).isInstanceOf(BadRequestException.class)
                .hasMessage("A movement's total cost must be above zero");
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenACorporateActionOpeningHasZeroCost_recordsIt() {
        // Given — the stated bonus shares have no acquisition cost
        SecurityMovementRequest request = opening(0.0, AcquisitionMode.CORPORATE_ACTION, CREDIT_DATE);
        when(accountHolders.resolve(eq(EMAIL), any())).thenReturn(holder);
        rebuildSucceeds();

        // When
        SecurityMovementResponse answer = service.record(USER, request);

        // Then
        assertMoney(0.0, answer.totalCost());
    }

    @Test
    void record_whenAnOpeningAcquisitionDateFollowsItsMovementDate_refusesNamingTheDates() {
        // Given
        LocalDate tomorrow = CREDIT_DATE.plusDays(1);
        SecurityMovementRequest request = opening(100.0, AcquisitionMode.PURCHASE, tomorrow);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, request)).isInstanceOf(BadRequestException.class)
                .hasMessage("The acquisition date " + tomorrow + " is after the opening position date " + CREDIT_DATE);
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenAnIpoCreditStatesItsUnitCost_savesItAndRebuildsTheKey() {
        // Given
        when(accountHolders.resolve(eq(EMAIL), any())).thenReturn(holder);
        rebuildSucceeds();

        // When
        SecurityMovementResponse answer = service.record(USER, ipoCredit(167.55));

        // Then
        verify(eventPublisher).publishEvent(new SharesArrived(new HoldingKey(EMAIL, "MEESHO", BrokerName.ZERODHA, "own-id")));
        assertThat(answer.stockCode()).isEqualTo("MEESHO");
        assertThat(answer.reasonCode()).isEqualTo(MovementReasonCode.IPO_CREDIT);
        assertThat(answer.movementDate()).isEqualTo(CREDIT_DATE);
        verify(securityMovementRepository).save(any(SecurityMovementEntity.class));
        verify(holdingRebuild).rebuild(eq(USER), eq(new HoldingKey(EMAIL, "MEESHO", BrokerName.ZERODHA, "own-id")));
    }

    @Test
    void record_whenEsopCreditIsDatedAfterAnUnperformedSplit_isAccepted() {
        // Given — a split due on the credit date and not performed
        when(accountHolders.resolve(eq(EMAIL), any())).thenReturn(holder);
        rebuildSucceeds();
        com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity split =
                new com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity();
        split.setId("split-1");
        split.setStockCode("INFY");
        split.setType(com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType.STOCK_SPLIT);
        split.setRatio("2:1");
        split.setRecordDate(CREDIT_DATE);
        split.setExDate(CREDIT_DATE);
        org.mockito.Mockito.lenient().when(temporaryTransactionService.dueActions(USER, "INFY", CREDIT_DATE,
                BrokerName.ZERODHA)).thenReturn(List.of(split));
        SecurityMovementRequest esop = new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY, "INFY",
                "Infosys", "INE009A01021", MovementDirection.CREDIT, MovementReasonCode.ESOP_CREDIT, 10.0, CREDIT_DATE,
                1500.0, null, null, null, CREDIT_DATE, null, null,
                null, null, null, null, null, null);

        // When
        SecurityMovementResponse answer = service.record(USER, esop);

        // Then
        assertThat(answer.reasonCode()).isEqualTo(MovementReasonCode.ESOP_CREDIT);
    }

    @Test
    void record_whenAnEsopCreditStatesItsUnitCost_savesIt() {
        // Given
        when(accountHolders.resolve(eq(EMAIL), any())).thenReturn(holder);
        rebuildSucceeds();
        SecurityMovementRequest esop = new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY, "INFY",
                "Infosys", "INE009A01021", MovementDirection.CREDIT, MovementReasonCode.ESOP_CREDIT, 10.0, CREDIT_DATE,
                1500.0, null, null, null, CREDIT_DATE, null, null,
                null, null, null, null, null, null);

        // When
        SecurityMovementResponse answer = service.record(USER, esop);

        // Then
        verify(eventPublisher).publishEvent(new SharesArrived(new HoldingKey(EMAIL, "INFY", BrokerName.ZERODHA, "own-id")));
        assertThat(answer.reasonCode()).isEqualTo(MovementReasonCode.ESOP_CREDIT);
        assertThat(answer.unitCost()).isEqualTo(1500.0);
        assertThat(answer.allotmentOrTransferDate()).isEqualTo(CREDIT_DATE);
    }

    @Test
    void record_whenAnEsopCreditHasNoAllotmentOrTransferDate_refuses() {
        // Given
        SecurityMovementRequest esop = new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY, "INFY",
                "Infosys", "INE009A01021", MovementDirection.CREDIT, MovementReasonCode.ESOP_CREDIT, 10.0, CREDIT_DATE,
                1500.0, null, null, null, null, null, null,
                null, null, null, null, null, null);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, esop)).isInstanceOf(BadRequestException.class)
                .hasMessage("An ESOP credit needs its allotment or transfer date");
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenTheQuantityIsNotAboveZero_refusesAndSavesNothing() {
        // Given
        SecurityMovementRequest zero = new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY, "MEESHO",
                "Meesho", null, MovementDirection.CREDIT, MovementReasonCode.IPO_CREDIT, 0.0, CREDIT_DATE, 10.0, null, null, null,
                null, null, null,
                null, null, null, null, null, null);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, zero)).isInstanceOf(BadRequestException.class)
                .hasMessage("A movement's quantity must be above zero");
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenAnIpoCreditStatesNoCost_refuses() {
        // When / Then
        assertThatThrownBy(() -> service.record(USER, ipoCredit(null))).isInstanceOf(BadRequestException.class)
                .hasMessage("An IPO credit needs its unit cost or its total cost");
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenAnEsopCreditStatesNoUnitCost_refuses() {
        // Given — the exercise fair market value is the cost basis, so it is required
        SecurityMovementRequest esop = new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY, "INFY",
                "Infosys", "INE009A01021", MovementDirection.CREDIT, MovementReasonCode.ESOP_CREDIT, 10.0, CREDIT_DATE, null,
                15000.0, null, null, CREDIT_DATE, null, null,
                null, null, null, null, null, null);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, esop)).isInstanceOf(BadRequestException.class)
                .hasMessage("An ESOP credit needs the fair market value on exercise as its unit cost");
    }

    @Test
    void record_whenTheUnitCostIsNotAboveZero_refuses() {
        // When / Then
        assertThatThrownBy(() -> service.record(USER, ipoCredit(-1.0))).isInstanceOf(BadRequestException.class)
                .hasMessage("A movement's unit cost must be above zero");
    }

    @Test
    void record_whenTheMovementIsOutwardOwnAccountTransfer_refusesNamingCustodyTransfers() {
        // Given — own-account transfers use the custody-transfer route, not a movement
        SecurityMovementRequest debit = new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY, "MEESHO",
                "Meesho", null, MovementDirection.DEBIT, MovementReasonCode.OWN_ACCOUNT_TRANSFER, 10.0, CREDIT_DATE, 10.0, null,
                null, null, null, null, null,
                null, null, null, null, null, null);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, debit)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("OWN_ACCOUNT_TRANSFER").hasMessageContaining("custody-transfers");
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenTheReasonIsOwnAccountTransferCredit_refusesNamingCustodyTransfers() {
        // Given — own-account transfers are not accepted as a security movement
        SecurityMovementRequest transfer = new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY, "MEESHO",
                "Meesho", null, MovementDirection.CREDIT, MovementReasonCode.OWN_ACCOUNT_TRANSFER, 10.0, CREDIT_DATE, 10.0, null,
                null, null, null, null, null,
                null, null, null, null, null, null);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, transfer)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("OWN_ACCOUNT_TRANSFER").hasMessageContaining("custody-transfers");
    }

    @Test
    void record_whenTheRebuildRefuses_passesItsReasonOn() {
        // Given
        when(accountHolders.resolve(eq(EMAIL), any())).thenReturn(holder);
        when(holdingRebuild.rebuild(eq(USER), any(HoldingKey.class))).thenReturn(new HoldingRebuildResult(
                HoldingRebuildStatus.REFUSED_V1_FLOW, "the holding holds a trade of the removed V1 flow", List.of(), null, null, List.of()));

        // When / Then
        assertThatThrownBy(() -> service.record(USER, ipoCredit(167.55))).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("the holding holds a trade of the removed V1 flow");
    }

    @Test
    void list_whenFiltersAreGiven_keepsOnlyTheMatches() {
        // Given — two movements of one user, one of them a different stock
        SecurityMovementEntity ipo = movement("m-1", "MEESHO", MovementReasonCode.IPO_CREDIT, CREDIT_DATE);
        SecurityMovementEntity esop = movement("m-2", "INFY", MovementReasonCode.ESOP_CREDIT, CREDIT_DATE.plusDays(1));
        when(securityMovementRepository.findByEmail(EMAIL)).thenReturn(List.of(ipo, esop));

        // When
        List<SecurityMovementResponse> listed = service.list(USER, null, null, "INFY", MovementReasonCode.ESOP_CREDIT);

        // Then
        assertThat(listed).extracting(SecurityMovementResponse::stockCode).containsExactly("INFY");
    }

    @Test
    void list_whenNoFilterIsGiven_answersNewestCreditFirst() {
        // Given
        SecurityMovementEntity older = movement("m-1", "MEESHO", MovementReasonCode.IPO_CREDIT, CREDIT_DATE);
        SecurityMovementEntity newer = movement("m-2", "MEESHO", MovementReasonCode.ESOP_CREDIT, CREDIT_DATE.plusDays(1));
        when(securityMovementRepository.findByEmail(EMAIL)).thenReturn(List.of(older, newer));

        // When
        List<SecurityMovementResponse> listed = service.list(USER, null, null, null, null);

        // Then
        assertThat(listed).extracting(SecurityMovementResponse::id).containsExactly("m-2", "m-1");
    }

    @Test
    void record_whenEsopAllotmentDateIsAfterCreditDate_refusesNamingBothDates() {
        // Given — credited 3 Feb, allotted 4 Feb (W-574)
        SecurityMovementRequest esop = new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY, "INFY",
                "Infosys", "INE009A01021", MovementDirection.CREDIT, MovementReasonCode.ESOP_CREDIT, 10.0, CREDIT_DATE,
                1500.0, null, null, null, CREDIT_DATE.plusDays(1), null, null,
                null, null, null, null, null, null);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, esop)).isInstanceOf(BadRequestException.class)
                .hasMessage("The ESOP allotment or transfer date 2026-02-04 is after the credit date 2026-02-03");
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenTheSameCreditIsRecordedAgain_refusesNamingTheStoredOne() {
        // Given — the exact IPO credit is already stored unvoided
        when(accountHolders.resolve(eq(EMAIL), any())).thenReturn(holder);
        SecurityMovementEntity stored = movement("stored-id", "MEESHO", MovementReasonCode.IPO_CREDIT, CREDIT_DATE);
        stored.setQuantity(135.0);
        stored.setUnitCost(167.55);
        stored.setCharges(0.0);
        stored.setVoided(false);
        when(securityMovementRepository.findByEmailAndStockCode(EMAIL, "MEESHO")).thenReturn(List.of(stored));

        // When / Then
        assertThatThrownBy(() -> service.record(USER, ipoCredit(167.55))).isInstanceOf(BadRequestException.class)
                .hasMessage("This movement is already recorded with id: stored-id");
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenASplitWasPerformedAfterTheCreditDate_namesItInTheLedgerBeforeRebuilding() {
        // Given
        when(accountHolders.resolve(eq(EMAIL), any())).thenReturn(holder);
        rebuildSucceeds();

        // When
        service.record(USER, ipoCredit(167.55));

        // Then — the shared late-trade ledger step runs before the rebuild (W-574)
        InOrder order = inOrder(lateTradeRebuild, deliveryTradeCorrection, holdingRebuild);
        order.verify(lateTradeRebuild).namePerformedActionsAfter(USER,
                new HoldingKey(EMAIL, "MEESHO", BrokerName.ZERODHA, "own-id"), CREDIT_DATE);
        order.verify(deliveryTradeCorrection).priceSchemeSalesFrom(USER,
                new HoldingKey(EMAIL, "MEESHO", BrokerName.ZERODHA, "own-id"), CREDIT_DATE);
        order.verify(holdingRebuild).rebuild(USER, new HoldingKey(EMAIL, "MEESHO", BrokerName.ZERODHA, "own-id"));
    }

    @Test
    void voidMovement_whenOwnAndUntouched_voidsItSavesAndRebuildsTheHolding() {
        // Given
        SecurityMovementEntity stored = movement("m-1", "MEESHO", MovementReasonCode.IPO_CREDIT, CREDIT_DATE);
        stored.setVoided(false);
        when(securityMovementRepository.findById("m-1")).thenReturn(Optional.of(stored));
        rebuildSucceeds();

        // When
        SecurityMovementResponse answer = service.voidMovement(USER, "m-1", Optional.empty());

        // Then
        assertThat(answer.voided()).isTrue();
        assertThat(stored.isVoided()).isTrue();
        verify(securityMovementRepository).save(stored);
        verify(holdingRebuild).rebuild(USER, new HoldingKey(EMAIL, "MEESHO", BrokerName.ZERODHA, "own-id"));
    }

    @Test
    void voidMovement_whenAlreadyVoided_answersWithoutSavingOrRebuilding() {
        // Given
        SecurityMovementEntity stored = movement("m-1", "MEESHO", MovementReasonCode.IPO_CREDIT, CREDIT_DATE);
        stored.setVoided(true);
        when(securityMovementRepository.findById("m-1")).thenReturn(Optional.of(stored));

        // When
        SecurityMovementResponse answer = service.voidMovement(USER, "m-1", Optional.empty());

        // Then
        assertThat(answer.voided()).isTrue();
        verify(securityMovementRepository, never()).save(any());
        verify(holdingRebuild, never()).rebuild(any(), any());
    }

    @Test
    void voidMovement_whenATrackedGiftDebit_isVoidedWithItsCreditAndBothHoldingsRebuild() {
        // Given — the giver's debit and the receiver's credit of one tracked gift
        SecurityMovementEntity debit = movement("m-gift-debit", "ACME", MovementReasonCode.GIFT, CREDIT_DATE);
        debit.setVoided(false);
        debit.setDirection(MovementDirection.DEBIT);
        debit.setAccountHolderId("giver-id");
        debit.setCounterpartyHolderId("receiver-id");
        SecurityMovementEntity credit = movement("m-gift-credit", "ACME", MovementReasonCode.GIFT, CREDIT_DATE);
        credit.setVoided(false);
        credit.setDirection(MovementDirection.CREDIT);
        credit.setAccountHolderId("receiver-id");
        credit.setCounterpartyHolderId("giver-id");
        when(securityMovementRepository.findById("m-gift-debit")).thenReturn(Optional.of(debit));
        when(securityMovementRepository.findByEmail(EMAIL)).thenReturn(List.of(debit, credit));
        rebuildSucceeds();

        // When
        SecurityMovementResponse answer = service.voidMovement(USER, "m-gift-debit", Optional.empty());

        // Then — both rows are voided and both holdings rebuilt
        assertThat(answer.voided()).isTrue();
        assertThat(debit.isVoided()).isTrue();
        assertThat(credit.isVoided()).isTrue();
        verify(securityMovementRepository).save(debit);
        verify(securityMovementRepository).save(credit);
        verify(holdingRebuild).rebuild(USER, new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "giver-id"));
        verify(holdingRebuild).rebuild(USER, new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "receiver-id"));
    }

    @Test
    void voidMovement_whenATrackedGiftCredit_isVoidedWithItsDebitAndBothHoldingsRebuild() {
        // Given — the receiver's credit half of the same tracked gift
        SecurityMovementEntity debit = movement("m-gift-debit", "ACME", MovementReasonCode.GIFT, CREDIT_DATE);
        debit.setVoided(false);
        debit.setDirection(MovementDirection.DEBIT);
        debit.setAccountHolderId("giver-id");
        debit.setCounterpartyHolderId("receiver-id");
        SecurityMovementEntity credit = movement("m-gift-credit", "ACME", MovementReasonCode.GIFT, CREDIT_DATE);
        credit.setVoided(false);
        credit.setDirection(MovementDirection.CREDIT);
        credit.setAccountHolderId("receiver-id");
        credit.setCounterpartyHolderId("giver-id");
        when(securityMovementRepository.findById("m-gift-credit")).thenReturn(Optional.of(credit));
        when(securityMovementRepository.findByEmail(EMAIL)).thenReturn(List.of(debit, credit));
        rebuildSucceeds();

        // When
        SecurityMovementResponse answer = service.voidMovement(USER, "m-gift-credit", Optional.empty());

        // Then
        assertThat(answer.voided()).isTrue();
        assertThat(debit.isVoided()).isTrue();
        assertThat(credit.isVoided()).isTrue();
        verify(securityMovementRepository).save(debit);
        verify(securityMovementRepository).save(credit);
        verify(holdingRebuild).rebuild(USER, new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "giver-id"));
        verify(holdingRebuild).rebuild(USER, new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "receiver-id"));
    }

    @Test
    void voidMovement_whenAnExternalGiftHasNoCounterparty_stillVoids() {
        // Given — a gift received from outside the app, so no tracked counterparty
        SecurityMovementEntity stored = movement("m-gift", "ACME", MovementReasonCode.GIFT, CREDIT_DATE);
        stored.setVoided(false);
        stored.setDirection(MovementDirection.CREDIT);
        stored.setCounterpartyHolderId(null);
        when(securityMovementRepository.findById("m-gift")).thenReturn(Optional.of(stored));
        rebuildSucceeds();

        // When
        SecurityMovementResponse answer = service.voidMovement(USER, "m-gift", Optional.empty());

        // Then
        assertThat(answer.voided()).isTrue();
        assertThat(stored.isVoided()).isTrue();
        verify(securityMovementRepository).save(stored);
        verify(holdingRebuild).rebuild(USER, new HoldingKey(EMAIL, "ACME", BrokerName.ZERODHA, "own-id"));
    }

    @Test
    void voidMovement_whenTheRebuildRefuses_passesItsReasonOn() {
        // Given
        SecurityMovementEntity stored = movement("m-1", "MEESHO", MovementReasonCode.IPO_CREDIT, CREDIT_DATE);
        stored.setVoided(false);
        when(securityMovementRepository.findById("m-1")).thenReturn(Optional.of(stored));
        when(holdingRebuild.rebuild(eq(USER), any(HoldingKey.class))).thenReturn(new HoldingRebuildResult(
                HoldingRebuildStatus.REFUSED_NOT_REPLAYED, "the replay cannot take a sale", List.of(), null, null, List.of()));

        // When / Then
        assertThatThrownBy(() -> service.voidMovement(USER, "m-1", Optional.empty())).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("the replay cannot take a sale");
    }

    @Test
    void voidMovement_whenTheIdIsAnotherUsers_answersAsNotFound() {
        // When / Then
        when(securityMovementRepository.findById("other-id")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.voidMovement(USER, "other-id", Optional.empty())).isInstanceOf(BadRequestException.class)
                .hasMessage("No security movement found with id: other-id");
        verify(holdingRebuild, never()).rebuild(any(), any());
    }

    private static SecurityMovementEntity movement(String id, String stockCode, MovementReasonCode reason, LocalDate date) {
        SecurityMovementEntity movement = new SecurityMovementEntity();
        movement.setId(id);
        movement.setEmail(EMAIL);
        movement.setAccountHolderId("own-id");
        movement.setStockCode(stockCode);
        movement.setBrokerName(BrokerName.ZERODHA);
        movement.setAssetType(AssetType.EQUITY);
        movement.setDirection(MovementDirection.CREDIT);
        movement.setReasonCode(reason);
        movement.setQuantity(10.0);
        movement.setMovementDate(date);
        movement.setUnitCost(100.0);
        return movement;
    }

    @Test
    void deleteByEmail_whenCalled_deletesEveryMovementOfThePair() {
        // When
        service.deleteByEmail(EMAIL);

        // Then
        verify(securityMovementRepository).deleteByEmail(EMAIL);
    }

    @Test
    void record_whenNoHolderIsNamed_isTheLoginsOwn() {
        // Given
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.empty()))).thenReturn(holder);
        rebuildSucceeds();

        // When
        service.record(USER, ipoCredit(167.55));

        // Then
        verify(holdingRebuild).rebuild(eq(USER), eq(new HoldingKey(EMAIL, "MEESHO", BrokerName.ZERODHA, "own-id")));
    }
}
