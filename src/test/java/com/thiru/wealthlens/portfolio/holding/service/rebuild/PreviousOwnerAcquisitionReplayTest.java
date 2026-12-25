package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.PreviousOwnerAcquisition;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Merger previous-owner acquisition derivation in {@link HoldingReplay} (W-582, D-1492): ON_EXCHANGE for a buy with
 * STT levied, ALLOTMENT for IPO/BONUS/DEMERGER, carried through a chain of mergers, else UNSTATED.
 */
class PreviousOwnerAcquisitionReplayTest {

    private static final String EMAIL = "merger-route@example.com";
    private static final String HOLDER = "holder-1";

    @Test
    void replay_whenMergerConvertsBuyWithStt_setsOnExchangeOnChildLotAndSaleRow() {
        // Given — buy with STT paid, then MERGER into MERGEDCO, then sale
        TransactionEntity buy = trade("buy-1", "OLDCO", TransactionType.BUY, 10, 100, LocalDate.of(2019, 6, 3));
        TransactionEntity sell = trade("sell-1", "MERGEDCO", TransactionType.SELL, 10, 200, LocalDate.of(2026, 8, 10));
        UserChargeEntity buyCharge = charge("buy-1", Map.of("STT", 1.0));
        ReplayedAction merger = mergerAction("ca-m1", "OLDCO", "MERGEDCO", "INE000000002", LocalDate.of(2023, 7, 1));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(
                List.of(buy, sell), Map.of("buy-1", buyCharge), List.of(merger)));

        // Then
        assertThat(replayed.rowsBySale().get("sell-1")).singleElement()
                .satisfies(row -> assertThat(row.getPreviousOwnerAcquisition()).isEqualTo(PreviousOwnerAcquisition.ON_EXCHANGE));
    }

    @Test
    void replay_whenTheBuysSttRoundedToNil_setsOnExchangeOnChildLotAndSaleRow() {
        // Given — W-653: 4 shares at ₹100 bear 0.1% of ₹400 = ₹0.40, ₹0 to the rupee, a line the charges keep
        TransactionEntity buy = trade("buy-1", "OLDCO", TransactionType.BUY, 4, 100, LocalDate.of(2019, 6, 3));
        TransactionEntity sell = trade("sell-1", "MERGEDCO", TransactionType.SELL, 4, 200, LocalDate.of(2026, 8, 10));
        UserChargeEntity buyCharge = charge("buy-1", Map.of("BROKERAGE", 0.0, "STT", 0.0));
        ReplayedAction merger = mergerAction("ca-m1", "OLDCO", "MERGEDCO", "INE000000002", LocalDate.of(2023, 7, 1));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(
                List.of(buy, sell), Map.of("buy-1", buyCharge), List.of(merger)));

        // Then
        assertThat(replayed.rowsBySale().get("sell-1")).singleElement()
                .satisfies(row -> assertThat(row.getPreviousOwnerAcquisition()).isEqualTo(PreviousOwnerAcquisition.ON_EXCHANGE));
    }

    @Test
    void replay_whenTheBuysChargesHoldNoSttLine_setsUnstatedOnChildLot() {
        // Given — charges recorded, the tax not among them: nothing says how the share was bought
        TransactionEntity buy = trade("buy-1", "OLDCO", TransactionType.BUY, 4, 100, LocalDate.of(2019, 6, 3));
        UserChargeEntity buyCharge = charge("buy-1", Map.of("BROKERAGE", 0.0));
        ReplayedAction merger = mergerAction("ca-m1", "OLDCO", "MERGEDCO", "INE000000002", LocalDate.of(2023, 7, 1));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(
                List.of(buy), Map.of("buy-1", buyCharge), List.of(merger)));

        // Then
        assertThat(replayed.lots().stream().filter(lot -> lot.getQuantity() > 0)).singleElement()
                .satisfies(lot -> assertThat(lot.getPreviousOwnerAcquisition()).isEqualTo(PreviousOwnerAcquisition.UNSTATED));
    }

    @Test
    void replay_whenMergerConvertsBuyWithoutBreakup_setsUnstatedOnChildLotAndSaleRow() {
        // Given — test 10: buy with no charge breakup → MERGER → UNSTATED
        TransactionEntity buy = trade("buy-1", "OLDCO", TransactionType.BUY, 10, 100, LocalDate.of(2019, 6, 3));
        TransactionEntity sell = trade("sell-1", "MERGEDCO", TransactionType.SELL, 10, 200, LocalDate.of(2026, 8, 10));
        ReplayedAction merger = mergerAction("ca-m1", "OLDCO", "MERGEDCO", "INE000000002", LocalDate.of(2023, 7, 1));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(
                List.of(buy, sell), Map.of(), List.of(merger)));

        // Then
        assertThat(replayed.rowsBySale().get("sell-1")).singleElement()
                .satisfies(row -> assertThat(row.getPreviousOwnerAcquisition()).isEqualTo(PreviousOwnerAcquisition.UNSTATED));
    }

    @Test
    void replay_whenMergerConvertsBonusLot_setsAllotmentOnChildLot() {
        // Given — test 10: buy with STT → BONUS → MERGER; bonus child gets ALLOTMENT, buy child gets ON_EXCHANGE
        TransactionEntity buy = trade("buy-1", "OLDCO", TransactionType.BUY, 10, 100, LocalDate.of(2019, 6, 3));
        UserChargeEntity buyCharge = charge("buy-1", Map.of("STT", 1.0));
        ReplayedAction bonus = bonusAction("ca-b1", "OLDCO", LocalDate.of(2021, 5, 1));
        ReplayedAction merger = mergerAction("ca-m1", "OLDCO", "MERGEDCO", "INE000000002", LocalDate.of(2023, 7, 1));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(
                List.of(buy), Map.of("buy-1", buyCharge), List.of(bonus, merger)));

        // Then — two held MERGEDCO lots: buy-derived ON_EXCHANGE and bonus-derived ALLOTMENT
        List<AssetEntity> open = replayed.lots().stream().filter(lot -> lot.getQuantity() > 0).toList();
        assertThat(open).hasSize(2);
        assertThat(open).extracting(AssetEntity::getPreviousOwnerAcquisition)
                .containsExactlyInAnyOrder(PreviousOwnerAcquisition.ON_EXCHANGE, PreviousOwnerAcquisition.ALLOTMENT);
    }

    @Test
    void replay_whenMergerConvertsIpoLot_setsAllotmentOnChildLot() {
        // Given — IPO_CREDIT → MERGER → ALLOTMENT
        SecurityMovementEntity ipo = new SecurityMovementEntity();
        ipo.setId("ipo-1");
        ipo.setEmail(EMAIL);
        ipo.setAccountHolderId(HOLDER);
        ipo.setBrokerName(BrokerName.ZERODHA);
        ipo.setAssetType(AssetType.EQUITY);
        ipo.setStockCode("OLDCO");
        ipo.setStockName("Old Co");
        ipo.setIsin("INE000000001");
        ipo.setDirection(MovementDirection.CREDIT);
        ipo.setReasonCode(MovementReasonCode.IPO_CREDIT);
        ipo.setQuantity(10.0);
        ipo.setMovementDate(LocalDate.of(2020, 4, 1));
        ipo.setUnitCost(100.0);
        ReplayedAction merger = mergerAction("ca-m1", "OLDCO", "MERGEDCO", "INE000000002", LocalDate.of(2023, 7, 1));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(
                List.of(), Map.of(), List.of(merger), List.of(ipo), List.of(), Map.of()));

        // Then
        List<AssetEntity> open = replayed.lots().stream().filter(lot -> lot.getQuantity() > 0).toList();
        assertThat(open).singleElement()
                .satisfies(lot -> assertThat(lot.getPreviousOwnerAcquisition()).isEqualTo(PreviousOwnerAcquisition.ALLOTMENT));
    }

    @Test
    void replay_whenMergerChainsThroughSecondMerger_carriesFirstRoute() {
        // Given — buy with STT → MERGER 1 (OLDCO → MIDCO) → MERGER 2 (MIDCO → FINALCO)
        TransactionEntity buy = trade("buy-1", "OLDCO", TransactionType.BUY, 10, 100, LocalDate.of(2019, 6, 3));
        UserChargeEntity buyCharge = charge("buy-1", Map.of("STT", 1.0));
        ReplayedAction merger1 = mergerAction("ca-m1", "OLDCO", "MIDCO", "INE000000002", LocalDate.of(2022, 7, 1));
        ReplayedAction merger2 = mergerAction("ca-m2", "MIDCO", "FINALCO", "INE000000003", LocalDate.of(2024, 7, 1));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(
                List.of(buy), Map.of("buy-1", buyCharge), List.of(merger1, merger2)));

        // Then
        List<AssetEntity> open = replayed.lots().stream().filter(lot -> lot.getQuantity() > 0).toList();
        assertThat(open).singleElement()
                .satisfies(lot -> assertThat(lot.getPreviousOwnerAcquisition()).isEqualTo(PreviousOwnerAcquisition.ON_EXCHANGE));
    }

    private static TransactionEntity trade(String id, String stockCode, TransactionType type, double qty, double price,
                                           LocalDate date) {
        TransactionEntity t = new TransactionEntity();
        t.setId(id);
        t.setEmail(EMAIL);
        t.setAccountHolderId(HOLDER);
        t.setBrokerName(BrokerName.ZERODHA);
        t.setAssetType(AssetType.EQUITY);
        t.setExchangeName("NSE");
        t.setSegment(TradeSegment.DELIVERY);
        t.setStockCode(stockCode);
        t.setStockName(stockCode);
        t.setIsin("INE000000001");
        t.setTransactionType(type);
        t.setTransactionDate(date);
        t.setQuantity(qty);
        t.setPrice(price);
        return t;
    }

    private static UserChargeEntity charge(String txnId, Map<String, Double> amounts) {
        UserChargeEntity c = new UserChargeEntity();
        c.setEmail(EMAIL);
        c.setAccountHolderId(HOLDER);
        c.setTransactionId(txnId);
        c.setResolution(ChargeResolution.RESOLVED);
        c.setAmountByCode(amounts);
        return c;
    }

    private static ReplayedAction bonusAction(String id, String stockCode, LocalDate exDate) {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setId(id);
        action.setStockCode(stockCode);
        action.setType(CorporateActionType.BONUS);
        action.setAssetType(AssetType.EQUITY);
        action.setExDate(exDate);
        action.setAllotmentDate(exDate);
        action.setRatio("1:1");
        return new ReplayedAction(action, List.of(), List.of());
    }

    private static ReplayedAction mergerAction(String id, String fromStock, String toStock, String toIsin, LocalDate exDate) {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setId(id);
        action.setStockCode(fromStock);
        action.setType(CorporateActionType.MERGER);
        action.setAssetType(AssetType.EQUITY);
        action.setExDate(exDate);
        action.setAllotmentDate(exDate);
        CorporateActionLegEntity leg = new CorporateActionLegEntity();
        leg.setKind(CorporateActionLegKind.TO_INSTRUMENT);
        leg.setTargetStockCode(toStock);
        leg.setTargetStockName(toStock);
        leg.setTargetIsin(toIsin);
        leg.setRatio("1:1");
        return new ReplayedAction(action, List.of(), List.of(leg));
    }
}
