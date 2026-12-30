package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.dto.EntryRefusal;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.holding.dto.enums.EntryRefusalReason;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.StockLastTrade;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.trade.service.DeliveryTradeCorrection;
import com.thiru.wealthlens.portfolio.trade.service.TradeCorporateActions;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** The filter that decides whether a recorded trade rebuilds its key (W-540d2c), or is refused (W-540d3c). */
@ExtendWith(MockitoExtension.class)
class LateTradeRebuildTest {

    private static final String EMAIL = "late@example.com";
    private static final String HOLDER = "holder";

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private HoldingRebuild holdingRebuild;

    @Mock
    private TradeCorporateActions tradeCorporateActions;

    @Mock
    private AppliedCorporateActionRepository appliedCorporateActionRepository;

    private static final Instant NOW = Instant.parse("2024-06-10T05:00:00Z");

    private LateTradeRebuild lateTradeRebuild;

    @BeforeEach
    void build() {
        lateTradeRebuild = new LateTradeRebuild(transactionRepository, holdingRebuild, tradeCorporateActions,
                appliedCorporateActionRepository, Clock.fixed(NOW, ZoneOffset.ofHoursMinutes(5, 30)),
                new ImportFileReads(mock(CorporateActionRepository.class)), mock(DeliveryTradeCorrection.class));
    }

    @Test
    void rebuildIfLate_whenTheTradeIsBeforeTheKeysLastTrade_rebuildsTheKey() {
        // Given — the key's last trade is 1 June; this trade is dated 1 March, before it
        when(transactionRepository.findLastTradeDates(EMAIL, BrokerName.ZERODHA, HOLDER))
                .thenReturn(List.of(new StockLastTrade("INFY", LocalDate.of(2024, 6, 1))));
        when(holdingRebuild.rebuild(UserMail.from(EMAIL), new HoldingKey(EMAIL, "INFY", BrokerName.ZERODHA, HOLDER)))
                .thenReturn(result(HoldingRebuildStatus.UNCHANGED, null));

        // When
        lateTradeRebuild.rebuildIfLate(UserMail.from(EMAIL), trade("2024-03-01"));

        // Then
        verify(holdingRebuild).rebuild(UserMail.from(EMAIL), new HoldingKey(EMAIL, "INFY", BrokerName.ZERODHA, HOLDER));
    }

    @Test
    void rebuildIfLate_whenTheRebuildRefusesMovedLots_refusesTheTradeNamingTheGift() {
        // Given — a late trade whose rebuild cannot cover a gift debit's named lot
        when(transactionRepository.findLastTradeDates(EMAIL, BrokerName.ZERODHA, HOLDER))
                .thenReturn(List.of(new StockLastTrade("INFY", LocalDate.of(2024, 6, 1))));
        when(holdingRebuild.rebuild(UserMail.from(EMAIL), KEY)).thenReturn(result(HoldingRebuildStatus.REFUSED_MOVED_LOTS,
                "Gift movement debit-1 takes 4.0 from lot buy-1 which holds 2.0"));

        // When / Then
        assertThatThrownBy(() -> lateTradeRebuild.rebuildIfLate(UserMail.from(EMAIL), trade("2024-03-01")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Gift movement debit-1")
                .hasMessageContaining("holds 2.0")
                .extracting("facts").isEqualTo(new EntryRefusal(EntryRefusalReason.SHARES_GIVEN_OR_MOVED, List.of(), List.of()));
    }

    @Test
    void rebuildIfLate_whenTheRebuildRefusesNotReplayed_letsTheTradeStand() {
        // Given — a late trade on a key the replay cannot rebuild for a reason other than moved lots
        when(transactionRepository.findLastTradeDates(EMAIL, BrokerName.ZERODHA, HOLDER))
                .thenReturn(List.of(new StockLastTrade("INFY", LocalDate.of(2024, 6, 1))));
        when(holdingRebuild.rebuild(UserMail.from(EMAIL), KEY)).thenReturn(result(HoldingRebuildStatus.REFUSED_NOT_REPLAYED,
                "the replay cannot take a sale"));

        // When
        lateTradeRebuild.rebuildIfLate(UserMail.from(EMAIL), trade("2024-03-01"));

        // Then — the trade stands as recorded (D-1338)
        verify(holdingRebuild).rebuild(UserMail.from(EMAIL), KEY);
    }

    @Test
    void rebuildIfLate_whenTheRebuildRefusesV1Flow_letsTheTradeStand() {
        // Given — a late trade on a key holding a V1 trade
        when(transactionRepository.findLastTradeDates(EMAIL, BrokerName.ZERODHA, HOLDER))
                .thenReturn(List.of(new StockLastTrade("INFY", LocalDate.of(2024, 6, 1))));
        when(holdingRebuild.rebuild(UserMail.from(EMAIL), KEY)).thenReturn(result(HoldingRebuildStatus.REFUSED_V1_FLOW,
                "the holding holds a trade of the removed V1 flow"));

        // When
        lateTradeRebuild.rebuildIfLate(UserMail.from(EMAIL), trade("2024-03-01"));

        // Then
        verify(holdingRebuild).rebuild(UserMail.from(EMAIL), KEY);
    }

    @Test
    void rebuildIfLate_whenTheTradeIsTheKeysLatest_doesNothing() {
        // Given — the trade's own date is the key's last, so it is in order
        when(transactionRepository.findLastTradeDates(EMAIL, BrokerName.ZERODHA, HOLDER))
                .thenReturn(List.of(new StockLastTrade("INFY", LocalDate.of(2024, 3, 1))));

        // When
        lateTradeRebuild.rebuildIfLate(UserMail.from(EMAIL), trade("2024-03-01"));

        // Then
        verify(holdingRebuild, never()).rebuild(any(), any());
    }

    @Test
    void rebuildIfLate_whenTheKeyHasNoTradeYet_doesNothing() {
        // Given — a first trade for the key
        when(transactionRepository.findLastTradeDates(EMAIL, BrokerName.ZERODHA, HOLDER)).thenReturn(List.of());

        // When
        lateTradeRebuild.rebuildIfLate(UserMail.from(EMAIL), trade("2024-03-01"));

        // Then
        verify(holdingRebuild, never()).rebuild(any(), any());
    }

    @Test
    void rebuildIfLate_whenOnlyAnotherStockIsLater_doesNotRebuildThisKey() {
        // Given — a later trade of a different stock of the same holder
        when(transactionRepository.findLastTradeDates(EMAIL, BrokerName.ZERODHA, HOLDER))
                .thenReturn(List.of(new StockLastTrade("TCS", LocalDate.of(2024, 6, 1))));

        // When
        lateTradeRebuild.rebuildIfLate(UserMail.from(EMAIL), trade("2024-03-01"));

        // Then
        verify(holdingRebuild, never()).rebuild(any(), any());
    }

    @Test
    void rebuildIfLate_whenTheTradeIsBeforeAPerformedSplit_namesTheHolderInTheLedgerAndRebuildsTheKey() {
        // Given — a 2:1 split recorded 1 Feb, performed; the trade is dated 15 Jan and the holder is not named for it yet
        CorporateActionEntity split = split();
        when(tradeCorporateActions.performedActionsAfter(UserMail.from(EMAIL), "INFY", LocalDate.of(2024, 1, 15),
                BrokerName.ZERODHA)).thenReturn(List.of(split));
        when(holdingRebuild.rebuild(UserMail.from(EMAIL), KEY)).thenReturn(result(HoldingRebuildStatus.REBUILT, null));

        // When
        lateTradeRebuild.rebuildIfLate(UserMail.from(EMAIL), trade("2024-01-15"));

        // Then — one ledger row for this holder, stamped with the clock's UTC time, then the key rebuilt
        ArgumentCaptor<AppliedCorporateActionEntity> saved = ArgumentCaptor.forClass(AppliedCorporateActionEntity.class);
        verify(appliedCorporateActionRepository).save(saved.capture());
        assertThat(saved.getValue().getCorporateActionId()).isEqualTo("split-1");
        assertThat(saved.getValue().getAccountHolderId()).isEqualTo(HOLDER);
        assertThat(saved.getValue().getAppliedAt()).isEqualTo(LocalDateTime.of(2024, 6, 10, 5, 0));
        verify(holdingRebuild).rebuild(UserMail.from(EMAIL), KEY);
        verify(transactionRepository, never()).findLastTradeDates(any(), any(), any());
    }

    @Test
    void rebuildIfLate_whenAHolderlessLedgerRowCoversTheSplit_writesNoSecondRow() {
        // Given — the perform named no holder (it reached no lot), which covers every holder of the broker
        CorporateActionEntity split = split();
        when(tradeCorporateActions.performedActionsAfter(any(), any(), any(), any())).thenReturn(List.of(split));
        when(appliedCorporateActionRepository.existsByCorporateActionIdAndEmailAndBrokerNameAndAccountHolderId(
                "split-1", EMAIL, BrokerName.ZERODHA, HOLDER)).thenReturn(false);
        when(appliedCorporateActionRepository.existsByCorporateActionIdAndEmailAndBrokerNameAndAccountHolderId(
                eq("split-1"), eq(EMAIL), eq(BrokerName.ZERODHA), isNull())).thenReturn(true);
        when(holdingRebuild.rebuild(UserMail.from(EMAIL), KEY)).thenReturn(result(HoldingRebuildStatus.UNCHANGED, null));

        // When
        lateTradeRebuild.rebuildIfLate(UserMail.from(EMAIL), trade("2024-01-15"));

        // Then
        verify(appliedCorporateActionRepository, never()).save(any());
        verify(holdingRebuild).rebuild(UserMail.from(EMAIL), KEY);
    }

    @Test
    void rebuildIfLate_whenTheRebuildRefusesTheKey_refusesTheTradeNamingTheSplit() {
        // Given — a V1-era key: the rebuild cannot replay it, so the lot would miss the split
        when(tradeCorporateActions.performedActionsAfter(any(), any(), any(), any())).thenReturn(List.of(split()));
        when(holdingRebuild.rebuild(UserMail.from(EMAIL), KEY)).thenReturn(result(HoldingRebuildStatus.REFUSED_V1_FLOW,
                "the holding holds a trade of the removed V1 flow"));

        // When / Then
        assertThatThrownBy(() -> lateTradeRebuild.rebuildIfLate(UserMail.from(EMAIL), trade("2024-01-15")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("INFY's STOCK_SPLIT with record date 2024-02-01 is already applied")
                .hasMessageContaining("the holding holds a trade of the removed V1 flow")
                .hasMessageContaining("a trade on 2024-01-15 recorded now would miss it")
                .extracting("facts").isEqualTo(new EntryRefusal(EntryRefusalReason.RECORDED_IN_FIRST_FLOW, List.of(),
                        List.of(new EntryRefusal.AppliedEvent(CorporateActionType.STOCK_SPLIT, Optional.of(LocalDate.of(2024, 2, 1))))));
    }

    @Test
    void rebuildLate_whenHoldOnRefusalIsTrueAndRefusedV1Flow_throwsLateRebuildRefused() {
        when(holdingRebuild.rebuild(UserMail.from(EMAIL), KEY)).thenReturn(result(HoldingRebuildStatus.REFUSED_V1_FLOW,
                "the holding holds a trade of the removed V1 flow"));

        assertThatThrownBy(() -> lateTradeRebuild.rebuildLate(UserMail.from(EMAIL), KEY, LocalDate.of(2024, 3, 1), true))
                .isInstanceOf(LateRebuildRefusedException.class)
                .satisfies(thrown -> {
                    LateRebuildRefusedException refused = (LateRebuildRefusedException) thrown;
                    assertThat(refused.key()).isEqualTo(KEY);
                    assertThat(refused.earliestLateDate()).isEqualTo(LocalDate.of(2024, 3, 1));
                    assertThat(refused.reason()).contains("V1 flow");
                });
    }

    @Test
    void rebuildLate_whenHoldOnRefusalIsTrueAndRefusedNotReplayed_throwsLateRebuildRefused() {
        when(holdingRebuild.rebuild(UserMail.from(EMAIL), KEY)).thenReturn(result(HoldingRebuildStatus.REFUSED_NOT_REPLAYED,
                "the replay cannot take a sale"));

        assertThatThrownBy(() -> lateTradeRebuild.rebuildLate(UserMail.from(EMAIL), KEY, LocalDate.of(2024, 3, 1), true))
                .isInstanceOf(LateRebuildRefusedException.class)
                .hasMessageContaining("the replay cannot take a sale");
    }

    @Test
    void rebuildLate_whenHoldOnRefusalIsTrueAndRefusedMovedLots_stillThrowsIllegalArgument() {
        when(holdingRebuild.rebuild(UserMail.from(EMAIL), KEY)).thenReturn(result(HoldingRebuildStatus.REFUSED_MOVED_LOTS,
                "Gift movement debit-1 takes 4.0 from lot buy-1 which holds 2.0"));

        assertThatThrownBy(() -> lateTradeRebuild.rebuildLate(UserMail.from(EMAIL), KEY, LocalDate.of(2024, 3, 1), true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Gift movement debit-1");
    }

    private static final HoldingKey KEY = new HoldingKey(EMAIL, "INFY", BrokerName.ZERODHA, HOLDER);

    private static CorporateActionEntity split() {
        CorporateActionEntity split = new CorporateActionEntity();
        split.setId("split-1");
        split.setStockCode("INFY");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setRecordDate(LocalDate.of(2024, 2, 1));
        return split;
    }

    private static HoldingRebuildResult result(HoldingRebuildStatus status, String reason) {
        return new HoldingRebuildResult(status, reason, List.of(), null, null, List.of());
    }

    private static AssetRequest trade(String date) {
        AssetRequest request = new AssetRequest();
        request.setEmail(EMAIL);
        request.setStockCode("INFY");
        request.setBrokerName(BrokerName.ZERODHA);
        request.setAccountHolderId(HOLDER);
        request.setTransactionDate(LocalDate.parse(date));
        return request;
    }
}
