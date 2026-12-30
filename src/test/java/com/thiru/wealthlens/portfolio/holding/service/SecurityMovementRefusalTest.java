package com.thiru.wealthlens.portfolio.holding.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.EntryRefusal;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.holding.dto.OpeningCostRequest;
import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementRequest;
import com.thiru.wealthlens.portfolio.holding.dto.enums.EntryRefusalReason;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.LateTradeRebuild;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.instrument.service.StockRenameService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.trade.service.DeliveryTradeCorrection;
import com.thiru.wealthlens.portfolio.trade.service.TradeCorporateActions;
import com.thiru.wealthlens.portfolio.trade.service.TradeOutcomeService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.json.JsonMapper;

/** Every refusal of a security movement gives its reason as a code beside the sentence (W-842). */
@ExtendWith(MockitoExtension.class)
class SecurityMovementRefusalTest {

    private static final String EMAIL = "movement-refusal@example.com";
    private static final UserMail USER = UserMail.from(EMAIL);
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
    private UserChargeService userChargeService;

    @Mock
    private TradeOutcomeService tradeOutcomeService;

    @Mock
    private TradeCorporateActions tradeCorporateActions;

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private CustodyTransferRepository custodyTransferRepository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private InstrumentService instrumentService;

    @Spy
    private Clock clock = Clock.systemUTC();

    @InjectMocks
    private SecurityMovementService service;

    static Stream<Arguments> refusedRequests() {
        return Stream.of(
                arguments(EntryRefusalReason.REASON_NOT_TAKEN, allotted("reasonCode", "OWN_ACCOUNT_TRANSFER")),
                arguments(EntryRefusalReason.REASON_NOT_TAKEN, allotted("direction", "DEBIT")),
                arguments(EntryRefusalReason.ISIN_MISSING, allotted("isin", null)),
                arguments(EntryRefusalReason.DATE_MISSING, allotted("movementDate", null)),
                arguments(EntryRefusalReason.QUANTITY_NOT_ABOVE_NIL, allotted("quantity", 0)),
                arguments(EntryRefusalReason.CHARGES_BELOW_NIL, allotted("charges", -1)),
                arguments(EntryRefusalReason.COST_MISSING, allotted("unitCost", null)),
                arguments(EntryRefusalReason.COST_NOT_ABOVE_NIL, allotted("unitCost", -1)),
                arguments(EntryRefusalReason.COST_NOT_ABOVE_NIL, allotted("totalCost", 0)),
                arguments(EntryRefusalReason.OPENING_FACTS_NOT_EXPECTED, allotted("costUnknown", false)),
                arguments(EntryRefusalReason.PREVIOUS_OWNER_NOT_EXPECTED, allotted("previousOwnerAcquisition", "ALLOTMENT")),
                arguments(EntryRefusalReason.COST_MISSING, employeeShares("unitCost", null)),
                arguments(EntryRefusalReason.ALLOTMENT_DATE_MISSING, employeeShares("allotmentOrTransferDate", null)),
                arguments(EntryRefusalReason.ALLOTTED_AFTER_CREDIT, employeeShares("allotmentOrTransferDate", "2025-02-10")),
                arguments(EntryRefusalReason.COST_MISSING, opening("unitCost", null)),
                arguments(EntryRefusalReason.COST_NOT_EXPECTED, opening("costUnknown", true)),
                arguments(EntryRefusalReason.OPENING_FACTS_MISSING, opening("acquisitionMode", null)),
                arguments(EntryRefusalReason.ACQUIRED_AFTER_OPENING, opening("acquisitionDate", "2025-02-10")),
                arguments(EntryRefusalReason.OTHER_HOLDER_NOT_EXPECTED, opening("counterpartyHolderId", "ravi-id")),
                arguments(EntryRefusalReason.COST_MISSING, giftFromOutside("unitCost", null)),
                arguments(EntryRefusalReason.PREVIOUS_OWNER_DATE_MISSING, giftFromOutside("previousOwnerAcquisitionDate", null)),
                arguments(EntryRefusalReason.PREVIOUS_OWNER_AFTER_RECEIPT, giftFromOutside("previousOwnerAcquisitionDate", "2025-02-10")),
                arguments(EntryRefusalReason.RECEIVER_MISSING, giftToRavi("counterpartyHolderId", null)),
                arguments(EntryRefusalReason.SAME_HOLDER, giftToRavi("counterpartyHolderId", "own-id")),
                arguments(EntryRefusalReason.BROKER_MISSING, giftToRavi("brokerName", null)));
    }

    @ParameterizedTest
    @MethodSource("refusedRequests")
    void record_whenTheRequestIsRefused_givesTheReasonAsACode(EntryRefusalReason expected, SecurityMovementRequest request) {
        // Given
        givenHolders();

        // When / Then
        assertRefused(expected, () -> service.record(USER, request));
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenTheSameCreditIsOnFile_saysAlreadyRecorded() {
        // Given
        givenHolders();
        when(securityMovementRepository.findByEmailAndStockCode(EMAIL, "ACME"))
                .thenReturn(List.of(stored(MovementReasonCode.IPO_CREDIT, MovementDirection.CREDIT)));

        // When / Then
        assertRefused(EntryRefusalReason.ALREADY_RECORDED, () -> service.record(USER, allotted("notes", "again")));
    }

    @Test
    void record_whenAnEarlierTradeIsOnFile_refusesTheOpeningPosition() {
        // Given
        givenHolders();
        TransactionEntity trade = new TransactionEntity();
        trade.setId("trade-1");
        trade.setTransactionDate(LocalDate.of(2025, 1, 1));
        when(transactionRepository.findRecordedThrough(eq(EMAIL), eq("ACME"), eq(BrokerName.ZERODHA), eq("own-id"), eq(FEB_1), any()))
                .thenReturn(List.of(trade));

        // When / Then
        assertRefused(EntryRefusalReason.EARLIER_ENTRY_RECORDED, () -> service.record(USER, opening("notes", "held before")));
    }

    @Test
    void record_whenACompanyEventIsNotPerformed_refusesTheGiftNamingIt() {
        // Given
        givenHolders();
        CorporateActionEntity split = new CorporateActionEntity();
        split.setId("split-1");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setRecordDate(FEB_1);
        split.setExDate(FEB_1);
        when(tradeCorporateActions.dueActions(USER, "ACME", FEB_1, BrokerName.ZERODHA)).thenReturn(List.of(split));

        // When / Then
        assertRefused(EntryRefusalReason.CORPORATE_ACTION_DUE, () -> service.record(USER, giftToRavi("notes", "for Ravi")));
    }

    @Test
    void record_whenTheSharesWereBoughtAfterTheGift_saysSo() {
        // Given
        givenHolders();
        AssetEntity lot = new AssetEntity();
        lot.setId("lot-1");
        lot.setStockCode("ACME");
        lot.setAssetType(AssetType.EQUITY);
        lot.setSegment(TradeSegment.DELIVERY);
        lot.setQuantity(10.0);
        lot.setTransactionDate(FEB_10);
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.ZERODHA, "own-id")).thenReturn(List.of(lot));

        // When / Then
        assertRefused(EntryRefusalReason.BOUGHT_AFTER_LEAVING, () -> service.record(USER, giftToRavi("notes", "for Ravi")));
    }

    @Test
    void record_whenAnEventAppliedSinceCannotBeTaken_namesTheEventAndItsDate() {
        // Given — a split recorded on 10 February is applied, and the holding cannot be worked out again for a credit of 1 February
        givenHolders();
        CorporateActionEntity split = new CorporateActionEntity();
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setRecordDate(FEB_10);
        when(lateTradeRebuild.namePerformedActionsAfter(any(), any(), any())).thenReturn(List.of(split));
        when(holdingRebuild.rebuild(any(), any())).thenReturn(new HoldingRebuildResult(HoldingRebuildStatus.REFUSED_NOT_REPLAYED,
                "the split's ratio is not on file", List.of(), null, null, List.of()));

        // When / Then
        assertThatThrownBy(() -> service.record(USER, allotted("notes", "late"))).extracting("facts")
                .isEqualTo(new EntryRefusal(EntryRefusalReason.HISTORY_NOT_REPLAYED, List.of(),
                        List.of(new EntryRefusal.AppliedEvent(CorporateActionType.STOCK_SPLIT, Optional.of(FEB_10)))));
    }

    @Test
    void voidMovement_whenItIsNotOnFile_saysSo() {
        // When / Then
        assertRefused(EntryRefusalReason.NOT_ON_FILE, () -> service.voidMovement(USER, "none", Optional.empty()));
    }

    @Test
    void voidMovement_whenAGiftsOtherHalfIsNotOnFile_saysSo() {
        // Given — a gift made with no credit, one received with no debit, and one naming a debit that is gone
        SecurityMovementEntity made = stored(MovementReasonCode.GIFT, MovementDirection.DEBIT);
        SecurityMovementEntity received = stored(MovementReasonCode.GIFT, MovementDirection.CREDIT);
        SecurityMovementEntity linked = stored(MovementReasonCode.GIFT, MovementDirection.CREDIT);
        linked.setCounterpartyMovementId("gone");
        for (SecurityMovementEntity half : List.of(made, received, linked)) {
            half.setCounterpartyHolderId("ravi-id");
        }
        when(securityMovementRepository.findById("made")).thenReturn(Optional.of(made));
        when(securityMovementRepository.findById("received")).thenReturn(Optional.of(received));
        when(securityMovementRepository.findById("linked")).thenReturn(Optional.of(linked));
        when(securityMovementRepository.findById("gone")).thenReturn(Optional.empty());

        // When / Then
        for (String id : List.of("made", "received", "linked")) {
            assertRefused(EntryRefusalReason.GIFT_HALF_MISSING, () -> service.voidMovement(USER, id, Optional.empty()));
        }
    }

    @Test
    void stateOpeningCost_whenRefused_givesTheReasonAsACode() {
        // Given
        when(securityMovementRepository.findById("none")).thenReturn(Optional.empty());
        when(securityMovementRepository.findById("allotted"))
                .thenReturn(Optional.of(stored(MovementReasonCode.IPO_CREDIT, MovementDirection.CREDIT)));
        when(securityMovementRepository.findById("opening"))
                .thenReturn(Optional.of(stored(MovementReasonCode.OPENING_POSITION, MovementDirection.CREDIT)));

        // When / Then
        assertRefused(EntryRefusalReason.NOT_ON_FILE, () -> service.stateOpeningCost(USER, "none", new OpeningCostRequest(100.0, null)));
        assertRefused(EntryRefusalReason.NOT_AN_OPENING,
                () -> service.stateOpeningCost(USER, "allotted", new OpeningCostRequest(100.0, null)));
        assertRefused(EntryRefusalReason.UNIT_OR_TOTAL_COST,
                () -> service.stateOpeningCost(USER, "opening", new OpeningCostRequest(100.0, 1000.0)));
        assertRefused(EntryRefusalReason.COST_NOT_ABOVE_NIL,
                () -> service.stateOpeningCost(USER, "opening", new OpeningCostRequest(0.0, null)));
    }

    private static void assertRefused(EntryRefusalReason expected, ThrowingCallable entry) {
        assertThatThrownBy(entry).extracting("facts").isEqualTo(new EntryRefusal(expected, List.of(), List.of()));
    }

    private void givenHolders() {
        lenient().when(accountHolders.resolve(eq(EMAIL), any())).thenAnswer(call -> {
            Optional<String> named = call.getArgument(1);
            AccountHolderEntity holder = new AccountHolderEntity();
            holder.setId(named.orElse("own-id"));
            return holder;
        });
    }

    private static SecurityMovementEntity stored(MovementReasonCode reason, MovementDirection direction) {
        SecurityMovementEntity movement = new SecurityMovementEntity();
        movement.setId("stored");
        movement.setEmail(EMAIL);
        movement.setAccountHolderId("own-id");
        movement.setStockCode("ACME");
        movement.setBrokerName(BrokerName.ZERODHA);
        movement.setAssetType(AssetType.EQUITY);
        movement.setDirection(direction);
        movement.setReasonCode(reason);
        movement.setQuantity(10.0);
        movement.setMovementDate(FEB_1);
        movement.setUnitCost(100.0);
        movement.setCharges(0.0);
        return movement;
    }

    private static SecurityMovementRequest allotted(String field, Object value) {
        return request(Map.of("reasonCode", "IPO_CREDIT", "unitCost", 100), field, value);
    }

    private static SecurityMovementRequest employeeShares(String field, Object value) {
        return request(Map.of("reasonCode", "ESOP_CREDIT", "unitCost", 100, "allotmentOrTransferDate", "2025-02-01"), field, value);
    }

    private static SecurityMovementRequest opening(String field, Object value) {
        return request(Map.of("reasonCode", "OPENING_POSITION", "unitCost", 100, "acquisitionDate", "2025-01-01",
                "acquisitionDateBound", "EXACT", "acquisitionMode", "PURCHASE"), field, value);
    }

    private static SecurityMovementRequest giftFromOutside(String field, Object value) {
        return request(Map.of("reasonCode", "GIFT", "unitCost", 100, "previousOwnerAcquisitionDate", "2020-01-15"), field, value);
    }

    private static SecurityMovementRequest giftToRavi(String field, Object value) {
        return request(Map.of("reasonCode", "GIFT", "direction", "DEBIT", "counterpartyHolderId", "ravi-id"), field, value);
    }

    /** Ten ACME shares credited at Zerodha on 1 February 2025, with the facts given and then the one under test. */
    private static SecurityMovementRequest request(Map<String, Object> facts, String field, Object value) {
        Map<String, Object> body = new HashMap<>(Map.of("brokerName", "ZERODHA", "assetType", "EQUITY", "stockCode", "ACME",
                "isin", "INE000A01011", "direction", "CREDIT", "quantity", 10, "movementDate", "2025-02-01"));
        body.putAll(facts);
        body.put(field, value);
        return new JsonMapper().convertValue(body, SecurityMovementRequest.class);
    }
}
