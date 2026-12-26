package com.thiru.wealthlens.portfolio.holding.service.ledger;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingAcquisition;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingEntryFilter;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingEntryKind;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferLotEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferLotRepository;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.DatePeriod;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

@ExtendWith(MockitoExtension.class)
class HoldingLedgerTest {

    private static final HoldingEntryFilter ALL_ENTRIES = new HoldingEntryFilter(null, null, null, null, null, null, null);

    private static final String USER = "ledger@example.com";
    private static final LocalDate JAN_1 = LocalDate.of(2025, 1, 1);
    private static final HoldingKey AT_ZERODHA = new HoldingKey(USER, "ACME", BrokerName.ZERODHA, "holder");
    private static final HoldingKey AT_UPSTOX = new HoldingKey(USER, "ACME", BrokerName.UPSTOX, "holder");

    @Mock
    private TransactionRepository transactionRepository;
    @Mock
    private SecurityMovementRepository securityMovementRepository;
    @Mock
    private CustodyTransferRepository custodyTransferRepository;
    @Mock
    private CustodyTransferLotRepository custodyTransferLotRepository;
    @Mock
    private UserChargeService userChargeService;

    @InjectMocks
    private HoldingLedger ledger;

    @Test
    void entriesOf_whenSharesCameEveryWay_listsAllOldestFirstAndLeavesOutAVoidedTrade() {
        // Given — one day holds a movement, a transfer and a buy; a sale is a day later, and a voided buy a day earlier
        TransactionEntity voided = trade("voided", TransactionType.BUY, JAN_1.minusDays(1));
        voided.setVoidedAt(LocalDateTime.of(2025, 2, 1, 0, 0));
        when(transactionRepository.findRecordedInTradeOrder(USER)).thenReturn(List.of(voided,
                trade("buy", TransactionType.BUY, JAN_1), trade("sale", TransactionType.SELL, JAN_1.plusDays(1))));
        when(securityMovementRepository.findByEmailAndVoidedFalse(USER))
                .thenReturn(List.of(movement("allotment", MovementReasonCode.IPO_CREDIT)));
        when(custodyTransferRepository.findByEmailAndVoidedFalse(USER)).thenReturn(List.of(transfer()));

        // When
        List<HoldingEntry> entries = ledger.entriesOf(USER);

        // Then
        assertThat(entries).extracting(HoldingEntry::id).containsExactly("allotment", "transfer", "buy", "sale");
        assertThat(ledger.newestFirst(USER, ALL_ENTRIES, PageRequest.of(1, 3)).getContent()).extracting(HoldingEntry::id)
                .containsExactly("allotment");
    }

    @Test
    void newestFirst_whenIdsAreNamed_answersThoseLiveEntriesOfTheUserAlone() {
        // Given — one of each kind, beside a voided movement, another user's transfer and a held trade
        List<String> ids = List.of("buy", "held", "allotment", "voided", "transfer", "theirs");
        TransactionEntity held = trade("held", TransactionType.BUY, JAN_1);
        held.setStatus(TransactionStatus.TEMPORARY);
        SecurityMovementEntity voided = movement("voided", MovementReasonCode.IPO_CREDIT);
        voided.setVoided(true);
        CustodyTransferEntity theirs = transfer();
        theirs.setId("theirs");
        theirs.setEmail("other@example.com");
        when(transactionRepository.findAllById(ids)).thenReturn(List.of(trade("buy", TransactionType.BUY, JAN_1.plusDays(1)), held));
        when(securityMovementRepository.findAllById(ids)).thenReturn(List.of(movement("allotment", MovementReasonCode.IPO_CREDIT), voided));
        when(custodyTransferRepository.findAllById(ids)).thenReturn(List.of(transfer(), theirs));

        // When / Then
        assertThat(ledger.newestFirst(USER, ids, ALL_ENTRIES, PageRequest.of(0, 50)).getContent()).extracting(HoldingEntry::id)
                .containsExactly("buy", "transfer", "allotment");
    }

    @Test
    void newestFirst_whenTooManyIdsAreNamed_isRefused() {
        // Given
        List<String> ids = Collections.nCopies(201, "id");

        // When / Then
        assertThatThrownBy(() -> ledger.newestFirst(USER, ids, ALL_ENTRIES, PageRequest.of(0, 50)))
                .isInstanceOf(BadRequestException.class).hasMessage("Ask for at most 200 entries at once, not 201");
    }

    @Test
    void entryOf_whenTheEntryIsAnothersOrVoidedOrHeld_isEmpty() {
        // Given
        TransactionEntity held = trade("held", TransactionType.BUY, JAN_1);
        held.setStatus(TransactionStatus.TEMPORARY);
        SecurityMovementEntity voided = movement("voided", MovementReasonCode.IPO_CREDIT);
        voided.setVoided(true);
        lenient().when(transactionRepository.findById("held")).thenReturn(Optional.of(held));
        lenient().when(securityMovementRepository.findById("voided")).thenReturn(Optional.of(voided));
        lenient().when(custodyTransferRepository.findById("transfer")).thenReturn(Optional.of(transfer()));

        // When / Then
        assertThat(ledger.entryOf(USER, "held")).isEmpty();
        assertThat(ledger.entryOf(USER, "voided")).isEmpty();
        assertThat(ledger.entryOf("other@example.com", "transfer")).isEmpty();
        assertThat(ledger.entryOf(USER, "transfer")).get().extracting(HoldingEntry::kind).isEqualTo(HoldingEntryKind.TRANSFER);
    }

    @Test
    void tradedDaysOf_whenAStockIsHeldAtTwoBrokers_answersEachHoldingsFirstAndLastDay() {
        // Given — bought and later sold at one broker, bought once at the other, with a voided trade after both
        TransactionEntity elsewhere = trade("upstox", TransactionType.BUY, JAN_1.plusDays(2));
        elsewhere.setBrokerName(BrokerName.UPSTOX);
        TransactionEntity voided = trade("voided", TransactionType.SELL, JAN_1.plusDays(30));
        voided.setVoidedAt(JAN_1.plusDays(31).atStartOfDay());
        when(transactionRepository.findRecordedInTradeOrder(USER, List.of("ACME"))).thenReturn(List.of(trade("buy", TransactionType.BUY, JAN_1),
                elsewhere, trade("sale", TransactionType.SELL, JAN_1.plusDays(9)), voided));

        // When / Then
        assertThat(ledger.tradedDaysOf(USER, List.of("ACME"))).isEqualTo(Map.of(AT_ZERODHA, new DatePeriod(JAN_1, JAN_1.plusDays(9)),
                AT_UPSTOX, new DatePeriod(JAN_1.plusDays(2), JAN_1.plusDays(2))));
        assertThat(ledger.tradedDaysOf(USER, List.of())).isEmpty();
    }

    @Test
    void acquisitionsOf_whenLotsCameThreeWays_namesEachRecordAndLeavesOutAnUnknownId() {
        // Given — a moved lot names itself, so its transfer is found through the transfer's own lots
        List<String> ids = List.of("buy", "allotment", "moved-lot", "unknown");
        CustodyTransferLotEntity moved = new CustodyTransferLotEntity();
        moved.setTransferId("transfer");
        moved.setDestinationLotId("moved-lot");
        when(custodyTransferLotRepository.findByDestinationLotIdIn(ids)).thenReturn(List.of(moved));
        when(securityMovementRepository.findAllById(ids)).thenReturn(List.of(movement("allotment", MovementReasonCode.IPO_CREDIT)));
        when(transactionRepository.findAllById(ids)).thenReturn(List.of(trade("buy", TransactionType.BUY, JAN_1)));

        // When / Then
        assertThat(ledger.acquisitionsOf(ids)).isEqualTo(Map.of(
                "buy", new HoldingAcquisition(HoldingEntryKind.TRADE, "buy"),
                "allotment", new HoldingAcquisition(HoldingEntryKind.MOVEMENT, "allotment"),
                "moved-lot", new HoldingAcquisition(HoldingEntryKind.TRANSFER, "transfer")));
    }

    @Test
    void quantityChange_whenATransferLeavesOneBrokerForAnother_isTakenFromOneAndGivenToTheOther() {
        // Given
        HoldingEntry entry = new HoldingEntry.Transfer(transfer());

        // When / Then
        assertThat(entry.quantityChange(AT_ZERODHA)).isEqualTo(-10.0);
        assertThat(entry.quantityChange(AT_UPSTOX)).isEqualTo(10.0);
        assertThat(entry.quantityChange(new HoldingKey(USER, "OTHER", BrokerName.ZERODHA, "holder"))).isZero();
        assertThat(entry.cash()).isInstanceOf(HoldingEntry.Cash.None.class);
    }

    @Test
    void quantityChange_whenATradeWasSquaredOffTheSameDay_isZero() {
        // Given
        TransactionEntity intraday = trade("intraday", TransactionType.BUY, JAN_1);
        intraday.setTradeNature(TradeNature.INTRADAY);

        // When / Then
        assertThat(new HoldingEntry.Trade(intraday, Optional.empty()).quantityChange(AT_ZERODHA)).isZero();
        assertThat(new HoldingEntry.Trade(trade("sale", TransactionType.SELL, JAN_1), Optional.empty()).quantityChange(AT_ZERODHA))
                .isEqualTo(-10.0);
    }

    @ParameterizedTest
    @EnumSource(MovementReasonCode.class)
    void cash_whenSharesCameByAMovement_isThePaidSumOnlyWhereOneIsRecorded(MovementReasonCode reason) {
        // Given — 10 shares at a stated ₹100, ₹5 of charges
        HoldingEntry entry = new HoldingEntry.Movement(movement("m", reason));

        // When / Then — an allotment paid 10 × 100 + 5 = 1,005
        switch (reason) {
            case IPO_CREDIT -> assertThat(entry.cash()).isInstanceOfSatisfying(HoldingEntry.Cash.Flow.class,
                    flow -> assertMoney(-1005.0, flow.amountRupees()));
            case OWN_ACCOUNT_TRANSFER -> assertThat(entry.cash()).isInstanceOf(HoldingEntry.Cash.None.class);
            case ESOP_CREDIT, GIFT, FAMILY_TRANSFER, OPENING_POSITION ->
                    assertThat(entry.cash()).isInstanceOf(HoldingEntry.Cash.NotRecorded.class);
        }
    }

    @ParameterizedTest
    @EnumSource(value = CorporateActionType.class, names = {"BONUS", "DEMERGER", "MERGER"})
    void cash_whenAnActionAllottedTheShares_isNone(CorporateActionType action) {
        // Given
        TransactionEntity allotted = trade("allotted", TransactionType.BUY, JAN_1);
        allotted.setCorporateActionType(action);

        // When / Then
        assertThat(new HoldingEntry.Trade(allotted, Optional.empty()).cash()).isInstanceOf(HoldingEntry.Cash.None.class);
    }

    private static TransactionEntity trade(String id, TransactionType type, LocalDate date) {
        TransactionEntity trade = new TransactionEntity();
        trade.setId(id);
        trade.setEmail(USER);
        trade.setStockCode("ACME");
        trade.setBrokerName(BrokerName.ZERODHA);
        trade.setAccountHolderId("holder");
        trade.setTransactionType(type);
        trade.setTransactionDate(date);
        trade.setQuantity(10.0);
        trade.setPrice(100.0);
        return trade;
    }

    private static SecurityMovementEntity movement(String id, MovementReasonCode reason) {
        SecurityMovementEntity movement = new SecurityMovementEntity();
        movement.setId(id);
        movement.setEmail(USER);
        movement.setStockCode("ACME");
        movement.setBrokerName(BrokerName.ZERODHA);
        movement.setAccountHolderId("holder");
        movement.setDirection(MovementDirection.CREDIT);
        movement.setReasonCode(reason);
        movement.setMovementDate(JAN_1);
        movement.setQuantity(10.0);
        movement.setTotalCost(1000.0);
        movement.setCharges(5.0);
        return movement;
    }

    private static CustodyTransferEntity transfer() {
        CustodyTransferEntity transfer = new CustodyTransferEntity();
        transfer.setId("transfer");
        transfer.setEmail(USER);
        transfer.setStockCode("ACME");
        transfer.setAccountHolderId("holder");
        transfer.setFromBroker(BrokerName.ZERODHA);
        transfer.setToBroker(BrokerName.UPSTOX);
        transfer.setTransferDate(JAN_1);
        transfer.setQuantity(10.0);
        return transfer;
    }
}
