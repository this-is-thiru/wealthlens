package com.thiru.wealthlens.portfolio.event.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.event.dto.HeldCorporateActionFilter;
import com.thiru.wealthlens.portfolio.event.dto.HeldCorporateActionResponse;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingEntry;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.shared.dto.FilterRefusal;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class HeldCorporateActionsTest {

    private static final String USER = "held-actions@example.com";
    private static final LocalDate JUNE_1 = LocalDate.of(2025, 6, 1);
    private static final LocalDateTime APPLIED = LocalDateTime.of(2025, 7, 1, 9, 30);

    @Mock
    private HoldingLedger holdingLedger;
    @Mock
    private CorporateActionRepository corporateActionRepository;
    @Mock
    private AppliedCorporateActionRepository appliedCorporateActionRepository;
    @Mock
    private CorporateActionService corporateActionService;
    @Mock
    private AccountHolders accountHolders;

    /** Today is 1 June 2025 in India, where it is already past midnight. */
    @Spy
    private final Clock clock = Clock.fixed(Instant.parse("2025-05-31T19:00:00Z"), ZoneId.of("Asia/Kolkata"));

    @InjectMocks
    private HeldCorporateActions heldCorporateActions;

    @BeforeEach
    void noLegsAndNothingApplied() {
        lenient().when(corporateActionService.legsByActionIds(any())).thenReturn(Map.of());
        lenient().when(appliedCorporateActionRepository.findByEmail(USER)).thenReturn(List.of());
    }

    @Test
    void list_whenSharesWereHeldBeforeASplit_namesItAtThatBrokerAsNotApplied() {
        // Given: 10 bought at Zerodha before the split, 10 at Upstox on its day
        recorded(split("split", JUNE_1));
        entries(trade(TransactionType.BUY, 10, JUNE_1.minusDays(1), BrokerName.ZERODHA),
                trade(TransactionType.BUY, 10, JUNE_1, BrokerName.UPSTOX));

        // When
        List<HeldCorporateActionResponse> held = list(Optional.empty());

        // Then
        assertThat(held).singleElement().satisfies(action -> {
            assertThat(action.action().id()).isEqualTo("split");
            assertThat(action.brokerName()).isEqualTo(BrokerName.ZERODHA);
            assertThat(action.appliedAt()).isNull();
        });
    }

    @Test
    void list_whenEveryShareWasSoldBeforeTheSplit_leavesItOut() {
        // Given
        recorded(split("split", JUNE_1));
        entries(trade(TransactionType.BUY, 10, JUNE_1.minusDays(9), BrokerName.ZERODHA),
                trade(TransactionType.SELL, 10, JUNE_1.minusDays(2), BrokerName.ZERODHA));

        // When / Then
        assertThat(list(Optional.empty())).isEmpty();
    }

    @Test
    void list_whenAnEarlierSplitWasApplied_keepsTheNextOneThoughTheEntriesAddUpToNothing() {
        // Given: 10 bought, split to 20, 15 sold, so 5 are left when the second split falls due while the entries add up to -5
        recorded(split("first", JUNE_1.minusDays(60)), split("second", JUNE_1));
        entries(trade(TransactionType.BUY, 10, JUNE_1.minusDays(90), BrokerName.ZERODHA),
                trade(TransactionType.SELL, 15, JUNE_1.minusDays(30), BrokerName.ZERODHA));
        when(appliedCorporateActionRepository.findByEmail(USER)).thenReturn(List.of(applied("first", APPLIED.minusDays(9)), applied("first", APPLIED)));

        // When / Then: latest record date first, and the last day the first one was applied
        assertThat(list(Optional.empty())).extracting(held -> held.action().id()).containsExactly("second", "first");
        assertThat(list(Optional.of(true))).singleElement().extracting(HeldCorporateActionResponse::appliedAt).isEqualTo(APPLIED);
        assertThat(list(Optional.of(false))).singleElement().extracting(held -> held.action().id()).isEqualTo("second");
    }

    @Test
    void list_whenTheSharesMovedBeforeTheSplit_namesTheBrokerTheyMovedTo() {
        // Given
        recorded(split("split", JUNE_1));
        CustodyTransferEntity moved = new CustodyTransferEntity();
        moved.setEmail(USER);
        moved.setStockCode("ACME");
        moved.setAccountHolderId("self");
        moved.setFromBroker(BrokerName.ZERODHA);
        moved.setToBroker(BrokerName.UPSTOX);
        moved.setQuantity(10.0);
        moved.setTransferDate(JUNE_1.minusDays(5));
        entries(trade(TransactionType.BUY, 10, JUNE_1.minusDays(9), BrokerName.ZERODHA), new HoldingEntry.Transfer(moved));

        // When / Then
        assertThat(list(Optional.empty())).singleElement().extracting(HeldCorporateActionResponse::brokerName).isEqualTo(BrokerName.UPSTOX);
    }

    @Test
    void list_whenTheActionIsOneTheAppNeverApplies_leavesItOut() {
        // Given
        CorporateActionEntity dividend = split("dividend", JUNE_1);
        dividend.setType(CorporateActionType.DIVIDEND);
        recorded(dividend);
        entries(trade(TransactionType.BUY, 10, JUNE_1.minusDays(9), BrokerName.ZERODHA));

        // When / Then
        assertThat(list(Optional.empty())).isEmpty();
    }

    @Test
    void list_whenTwoPeopleHeldTheShares_namesBothOnOneRowAndIsNarrowedByEachPart() {
        // Given: Self and Ravi at Zerodha, Ravi alone at Upstox
        recorded(split("split", JUNE_1));
        entries(tradeOf("self", BrokerName.ZERODHA), tradeOf("ravi", BrokerName.ZERODHA), tradeOf("ravi", BrokerName.UPSTOX));
        when(accountHolders.names(any())).thenReturn(Map.of("self", "Self", "ravi", "Ravi"));

        // When / Then: one row for each broker, its people by name
        assertThat(list(Optional.empty())).hasSize(2);
        assertThat(list(new HeldCorporateActionFilter(null, null, BrokerName.ZERODHA, null, null, null, null))).singleElement()
                .extracting(HeldCorporateActionResponse::holders).isEqualTo(List.of(
                        new HeldCorporateActionResponse.Holder("ravi", "Ravi"), new HeldCorporateActionResponse.Holder("self", "Self")));
        assertThat(list(new HeldCorporateActionFilter(null, null, null, "self", null, null, null))).singleElement()
                .extracting(HeldCorporateActionResponse::brokerName).isEqualTo(BrokerName.ZERODHA);
        assertThat(list(new HeldCorporateActionFilter(null, "ACME", null, "ravi", null, null, null))).hasSize(2);
        assertThat(list(new HeldCorporateActionFilter(null, "OTHER", null, null, null, null, null))).isEmpty();
    }

    @Test
    void list_whenAnActionTakesEffectAfterToday_saysItIsStillToCome() {
        // Given: one takes effect today and one tomorrow; a third gives only its record date, tomorrow
        CorporateActionEntity withoutExDate = split("record", JUNE_1.plusDays(1));
        withoutExDate.setExDate(null);
        recorded(split("today", JUNE_1), split("tomorrow", JUNE_1.plusDays(1)), withoutExDate);
        entries(trade(TransactionType.BUY, 10, JUNE_1.minusDays(9), BrokerName.ZERODHA));

        // When / Then
        assertThat(list(Optional.empty())).extracting(held -> held.action().id(), HeldCorporateActionResponse::stillToCome)
                .containsExactlyInAnyOrder(tuple("today", false), tuple("tomorrow", true), tuple("record", true));
    }

    @Test
    void list_whenNarrowedByWordsOrDays_keepsTheActionsThatHoldThem() {
        // Given: Acme Motors split on 1 June; Acme Foods became Bestco on 9 June
        CorporateActionEntity motors = split("motors", JUNE_1);
        motors.setStockName("Acme Motors");
        CorporateActionEntity foods = split("foods", JUNE_1.plusDays(8));
        foods.setStockName("Acme Foods");
        foods.setToStockCode("BESTCO");
        foods.setToStockName("Bestco Limited");
        recorded(motors, foods);
        entries(trade(TransactionType.BUY, 10, JUNE_1.minusDays(9), BrokerName.ZERODHA));

        // When / Then: every word, in any case, in any of the four names
        assertThat(idsOf(" motors  ACME ", null, null)).containsExactly("motors");
        assertThat(idsOf("bestco", null, null)).containsExactly("foods");
        assertThat(idsOf("limited", null, null)).containsExactly("foods");
        assertThat(idsOf("motors foods", null, null)).isEmpty();
        assertThat(idsOf(" ", null, null)).containsExactly("foods", "motors");
        // Both ends of the range count
        assertThat(idsOf(null, JUNE_1, JUNE_1.plusDays(7))).containsExactly("motors");
        assertThat(idsOf(null, JUNE_1.plusDays(1), JUNE_1.plusDays(8))).containsExactly("foods");
    }

    @Test
    void list_whenOnlyOneDayIsGiven_refusesNamingTheOther() {
        // When / Then
        assertThat(RefusalFacts.of(() -> idsOf(null, JUNE_1, null)))
                .isEqualTo(new FilterRefusal(FilterRefusal.Reason.DAY_MISSING, Optional.of("to"), List.of()));
    }

    @Test
    void list_whenNothingWasEverHeld_isEmpty() {
        // Given
        entries();

        // When / Then
        assertThat(list(Optional.empty())).isEmpty();
    }

    private List<HeldCorporateActionResponse> list(Optional<Boolean> applied) {
        return list(new HeldCorporateActionFilter(applied.orElse(null), null, null, null, null, null, null));
    }

    private List<HeldCorporateActionResponse> list(HeldCorporateActionFilter filter) {
        return heldCorporateActions.list(USER, filter, PageRequest.of(0, 50)).getContent();
    }

    private List<String> idsOf(String search, LocalDate from, LocalDate to) {
        return list(new HeldCorporateActionFilter(null, null, null, null, search, from, to)).stream().map(held -> held.action().id()).toList();
    }

    private void entries(HoldingEntry... entries) {
        when(holdingLedger.entriesOf(USER)).thenReturn(List.of(entries));
    }

    private void recorded(CorporateActionEntity... actions) {
        when(corporateActionRepository.findByStockCodeIn(any())).thenReturn(List.of(actions));
    }

    private static CorporateActionEntity split(String id, LocalDate exDate) {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setId(id);
        action.setStockCode("ACME");
        action.setType(CorporateActionType.STOCK_SPLIT);
        action.setExDate(exDate);
        action.setRecordDate(exDate);
        return action;
    }

    private static AppliedCorporateActionEntity applied(String actionId, LocalDateTime at) {
        return AppliedCorporateActionEntity.builder().corporateActionId(actionId).email(USER).stockCode("ACME")
                .brokerName(BrokerName.ZERODHA).appliedAt(at).build();
    }

    private static HoldingEntry tradeOf(String holderId, BrokerName broker) {
        HoldingEntry.Trade bought = (HoldingEntry.Trade) trade(TransactionType.BUY, 10, JUNE_1.minusDays(9), broker);
        bought.row().setAccountHolderId(holderId);
        return bought;
    }

    private static HoldingEntry trade(TransactionType side, double quantity, LocalDate date, BrokerName broker) {
        TransactionEntity row = new TransactionEntity();
        row.setEmail(USER);
        row.setStockCode("ACME");
        row.setAccountHolderId("self");
        row.setBrokerName(broker);
        row.setTransactionType(side);
        row.setQuantity(quantity);
        row.setTransactionDate(date);
        return new HoldingEntry.Trade(row, Optional.empty());
    }
}
