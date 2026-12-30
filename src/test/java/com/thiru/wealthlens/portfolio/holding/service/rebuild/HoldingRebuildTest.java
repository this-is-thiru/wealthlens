package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrectionDraft;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingDifference;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingDifferenceKind;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.service.HoldingCorrectionService;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuildDryRun.FamilyReplay;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.profitloss.service.ProfitAndLossService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class HoldingRebuildTest {

    private static final String EMAIL = "rebuild@example.com";
    private static final HoldingKey MAIN = new HoldingKey(EMAIL, "MAIN", BrokerName.ZERODHA, "holder");
    private static final HoldingKey DEMERGED = new HoldingKey(EMAIL, "SPUN", BrokerName.ZERODHA, "holder");

    @Mock
    private HoldingRebuildDryRun dryRun;

    @Mock
    private PortfolioRepository portfolioRepository;

    @Mock
    private TradeOutcomeRepository tradeOutcomeRepository;

    @Mock
    private ProfitAndLossService profitAndLossService;

    @Mock
    private HoldingCorrectionService holdingCorrectionService;

    @Mock
    private HoldingKeyLock holdingKeyLock;

    @Mock
    private InstrumentService instrumentService;

    @InjectMocks
    private HoldingRebuild holdingRebuild;

    @Test
    void rebuild_whenAChangedKeyHasNoReplayedLot_datesItsCorrectionFromItsEarliestStoredLot() {
        // Given — a demerger family: MAIN's 10 bought on 2024-01-01 replay as stored; SPUN holds a stored lot of 5 bought on
        // 2024-03-01 that no entry replays, so the replay removes it and SPUN has no replayed lot to date its correction from
        AssetEntity mainLot = lot(MAIN, 10.0, LocalDate.of(2024, 1, 1));
        AssetEntity spunLot = lot(DEMERGED, 5.0, LocalDate.of(2024, 3, 1));
        HoldingDifference spunGone = new HoldingDifference("SPUN", BrokerName.ZERODHA, "holder", HoldingDifferenceKind.LOT, "spun-buy",
                "quantity", "5.0", null, false);
        FamilyReplay family = new FamilyReplay(Set.of(MAIN, DEMERGED), Optional.empty(),
                new ReplayedHolding(List.of(mainLot), Map.of(), Map.of()), List.of(mainLot, spunLot), List.of(), List.of(spunGone),
                false, true);
        when(dryRun.familyOf(EMAIL, MAIN)).thenReturn(Optional.of(family));
        when(portfolioRepository.findByEmailAndStockCodeIn(EMAIL, Set.of("MAIN", "SPUN"))).thenReturn(List.of(mainLot));

        // When
        HoldingRebuildResult result = holdingRebuild.rebuild(UserMail.from(EMAIL), MAIN);

        // And the key is locked before the family is read (W-540m)
        InOrder lockedFirst = inOrder(holdingKeyLock, dryRun);
        lockedFirst.verify(holdingKeyLock).holdFor(MAIN);
        lockedFirst.verify(dryRun).familyOf(EMAIL, MAIN);

        // Then — rebuilt; SPUN's correction runs from its earliest entry, the stored lot's 2024-03-01: 5 held before, none after
        assertThat(result.status()).isEqualTo(HoldingRebuildStatus.REBUILT);
        ArgumentCaptor<HoldingCorrectionDraft> draft = ArgumentCaptor.forClass(HoldingCorrectionDraft.class);
        verify(holdingCorrectionService).record(eq(EMAIL), draft.capture());
        assertThat(draft.getValue().stockCode()).isEqualTo("SPUN");
        assertThat(draft.getValue().fromDate()).isEqualTo(LocalDate.of(2024, 3, 1));
        assertThat(draft.getValue().quantityBefore()).isEqualTo(5.0);
        assertThat(draft.getValue().quantityAfter()).isZero();
    }

    @Test
    void rebuild_whenAChangedKeyHasOnlyAStoredRow_datesItsCorrectionFromThatRowsBuyDate() {
        // Given — MAIN replays as stored; SPUN has neither lot on either side, only a stored sale row (bought 2023-12-15, sold
        // 2024-04-01) that no entry replays
        AssetEntity mainLot = lot(MAIN, 10.0, LocalDate.of(2024, 1, 1));
        TradeOutcomeEntity spunRow = new TradeOutcomeEntity();
        spunRow.setEmail(EMAIL);
        spunRow.setStockCode("SPUN");
        spunRow.setBrokerName(BrokerName.ZERODHA);
        spunRow.setAccountHolderId("holder");
        spunRow.setBuyDate(LocalDate.of(2023, 12, 15));
        spunRow.setSellDate(LocalDate.of(2024, 4, 1));
        spunRow.setNetProfit(50.0);
        HoldingDifference spunRowGone = new HoldingDifference("SPUN", BrokerName.ZERODHA, "holder", HoldingDifferenceKind.OUTCOME,
                "spun-sell", "rows", "1", "0", false);
        FamilyReplay family = new FamilyReplay(Set.of(MAIN, DEMERGED), Optional.empty(),
                new ReplayedHolding(List.of(mainLot), Map.of(), Map.of()), List.of(mainLot), List.of(spunRow), List.of(spunRowGone),
                false, true);
        when(dryRun.familyOf(EMAIL, MAIN)).thenReturn(Optional.of(family));
        when(portfolioRepository.findByEmailAndStockCodeIn(EMAIL, Set.of("MAIN", "SPUN"))).thenReturn(List.of(mainLot));

        // When
        holdingRebuild.rebuild(UserMail.from(EMAIL), MAIN);

        // And the key is locked before the family is read (W-540m)
        InOrder lockedFirst = inOrder(holdingKeyLock, dryRun);
        lockedFirst.verify(holdingKeyLock).holdFor(MAIN);
        lockedFirst.verify(dryRun).familyOf(EMAIL, MAIN);

        // Then — the row's buy date, 2023-12-15, is SPUN's earliest entry
        ArgumentCaptor<HoldingCorrectionDraft> draft = ArgumentCaptor.forClass(HoldingCorrectionDraft.class);
        verify(holdingCorrectionService).record(eq(EMAIL), draft.capture());
        assertThat(draft.getValue().stockCode()).isEqualTo("SPUN");
        assertThat(draft.getValue().fromDate()).isEqualTo(LocalDate.of(2023, 12, 15));
    }

    @Test
    void applyPrepared_whenALiveOpeningRebuildClosesTheSourceLot_deletesItAndSavesTheTarget() {
        // Given — a merger's first apply: the stored source lot replays closed at 0 and the target lot is new (W-573)
        AssetEntity source = lot(MAIN, 100.0, LocalDate.of(2024, 1, 1));
        AssetEntity closedSource = lot(MAIN, 0.0, LocalDate.of(2024, 1, 1));
        HoldingKey targetKey = new HoldingKey(EMAIL, "TARGET", BrokerName.ZERODHA, "holder");
        AssetEntity target = lot(targetKey, 100.0, LocalDate.of(2024, 1, 1));
        target.setId("credit-1");
        target.setPrice(2500.0);
        HoldingDifference difference = new HoldingDifference("TARGET", BrokerName.ZERODHA, "holder", HoldingDifferenceKind.LOT,
                "credit-1", "lot", "absent", "quantity 100.0", false);
        FamilyReplay family = new FamilyReplay(Set.of(MAIN, targetKey), Optional.empty(),
                new ReplayedHolding(List.of(closedSource, target), Map.of(), Map.of()), List.of(source), List.of(),
                List.of(difference), false, true);
        when(portfolioRepository.findByEmailAndStockCodeIn(EMAIL, Set.of("MAIN", "TARGET"))).thenReturn(List.of(target));
        when(tradeOutcomeRepository.findByEmailAndStockCodeIn(EMAIL, Set.of("MAIN", "TARGET"))).thenReturn(List.of());

        // When
        HoldingRebuildResult result = holdingRebuild.applyPrepared(MAIN, family, false);

        // Then — the target is saved and the closed source lot is deleted in the same transaction
        assertThat(result.status()).isEqualTo(HoldingRebuildStatus.REBUILT);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AssetEntity>> saved = ArgumentCaptor.forClass(List.class);
        verify(portfolioRepository).saveAll(saved.capture());
        assertThat(saved.getValue()).extracting(AssetEntity::getId).containsExactly("credit-1");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AssetEntity>> deleted = ArgumentCaptor.forClass(List.class);
        verify(portfolioRepository).deleteAll(deleted.capture());
        assertThat(deleted.getValue()).extracting(AssetEntity::getId).containsExactly(source.getId());
    }

    @Test
    void refusalOf_whenTheReplayRefusedMovedLots_answersRefusedMovedLots() {
        // Given — a transfer whose moved lot the replay could not take
        ReplayedHolding replayed = new ReplayedHolding(List.of(), Map.of(), Map.of(), List.of(), List.of(), Map.of(),
                Map.of("t-1", "Custody transfer t-1 moves 6.0 from lot buy-1 which holds 4.0"), List.of());
        FamilyReplay family = new FamilyReplay(Set.of(MAIN), Optional.empty(), replayed, List.of(), List.of(), List.of(),
                false, true);

        // When / Then
        assertThat(HoldingRebuild.refusalOf(family)).isPresent().get().satisfies(refusal -> {
            assertThat(refusal.status()).isEqualTo(HoldingRebuildStatus.REFUSED_MOVED_LOTS);
            assertThat(refusal.reason()).contains("t-1");
        });
    }

    private static AssetEntity lot(HoldingKey key, double quantity, LocalDate bought) {
        AssetEntity lot = new AssetEntity();
        lot.setId(key.stockCode() + "-buy");
        lot.setEmail(key.email());
        lot.setStockCode(key.stockCode());
        lot.setBrokerName(key.brokerName());
        lot.setAccountHolderId(key.accountHolderId());
        lot.setQuantity(quantity);
        lot.setPrice(100.0);
        lot.setTransactionDate(bought);
        return lot;
    }
}
