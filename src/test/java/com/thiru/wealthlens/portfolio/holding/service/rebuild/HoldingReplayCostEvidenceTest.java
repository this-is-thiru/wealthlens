package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Hand figures 1, 2, 3, 4 and 6 of W-586c: lot and sale-row cost evidence and acquisition-date bounds in replay. */
class HoldingReplayCostEvidenceTest {

    @Test
    void replay_whenUnknownCostOpeningIsSold_carriesUnknownCostAndZeroGain() {
        // Given — W-586c figure 1: opening INFY 150 on 2020-04-01, costUnknown, on or before 2019-03-31; sale 150 on 2021-06-10 at ₹1,500
        SecurityMovementEntity opening = openingMovement("open-infy", "INFY", 150.0, null, LocalDate.of(2020, 4, 1),
                LocalDate.of(2019, 3, 31), AcquisitionDateBound.ON_OR_BEFORE);
        TransactionEntity sale = trade("sell-infy", "INFY", TransactionType.SELL, 150.0, 1500.0, LocalDate.of(2021, 6, 10));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(List.of(sale), Map.of(), List.of(),
                List.of(opening), List.of()));

        // Then
        AssetEntity lot = lotNamed(replayed, "open-infy");
        assertThat(lot.getCostEvidence()).isEqualTo(CostEvidence.UNKNOWN_COST);
        assertThat(lot.getAcquisitionDateBound()).isEqualTo(AcquisitionDateBound.ON_OR_BEFORE);
        assertMoney(0.0, lot.getPrice());
        TradeOutcomeContext row = replayed.rowsBySale().get("sell-infy").getFirst();
        assertThat(row.getCostEvidence()).isEqualTo(CostEvidence.UNKNOWN_COST);
        assertThat(row.getAcquisitionDateBound()).isEqualTo(AcquisitionDateBound.ON_OR_BEFORE);
        assertThat(row.getBuyDate()).isEqualTo(LocalDate.of(2019, 3, 31));
        assertMoney(150.0, row.getSellQuantity());
        assertMoney(1500.0, row.getSellPrice());
        assertMoney(225000.0, row.getTotalSellValue());
        assertMoney(0.0, row.getTotalBuyValue());
        assertMoney(0.0, row.getNetProfit());
    }

    @Test
    void replay_whenStatedOpeningWithExactDateIsSold_computesGainWithStatedOpeningEvidence() {
        // Given — W-586c figure 2: opening TCS 100 on 2023-04-01, unit cost ₹1,000, exact 2019-05-02; sale 40 on 2024-08-01 at ₹1,800
        SecurityMovementEntity opening = openingMovement("open-tcs", "TCS", 100.0, 1000.0, LocalDate.of(2023, 4, 1),
                LocalDate.of(2019, 5, 2), AcquisitionDateBound.EXACT);
        TransactionEntity sale = trade("sell-tcs", "TCS", TransactionType.SELL, 40.0, 1800.0, LocalDate.of(2024, 8, 1));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(List.of(sale), Map.of(), List.of(),
                List.of(opening), List.of()));

        // Then
        AssetEntity lot = lotNamed(replayed, "open-tcs");
        assertThat(lot.getCostEvidence()).isEqualTo(CostEvidence.STATED_OPENING);
        assertThat(lot.getAcquisitionDateBound()).isEqualTo(AcquisitionDateBound.EXACT);
        TradeOutcomeContext row = replayed.rowsBySale().get("sell-tcs").getFirst();
        assertThat(row.getCostEvidence()).isEqualTo(CostEvidence.STATED_OPENING);
        assertThat(row.getAcquisitionDateBound()).isEqualTo(AcquisitionDateBound.EXACT);
        assertMoney(40000.0, row.getTotalBuyValue());
        assertMoney(72000.0, row.getTotalSellValue());
        assertMoney(32000.0, row.getNetProfit());
    }

    @Test
    void replay_whenStatedOpeningHasBoundedDate_carriesOnOrBeforeBoundOnLotAndRow() {
        // Given — W-586c figure 3: as figure 2, but ON_OR_BEFORE 2019-05-02
        SecurityMovementEntity opening = openingMovement("open-tcs-b", "TCS", 100.0, 1000.0, LocalDate.of(2023, 4, 1),
                LocalDate.of(2019, 5, 2), AcquisitionDateBound.ON_OR_BEFORE);
        TransactionEntity sale = trade("sell-tcs-b", "TCS", TransactionType.SELL, 40.0, 1800.0, LocalDate.of(2024, 8, 1));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(List.of(sale), Map.of(), List.of(),
                List.of(opening), List.of()));

        // Then
        assertThat(lotNamed(replayed, "open-tcs-b").getAcquisitionDateBound()).isEqualTo(AcquisitionDateBound.ON_OR_BEFORE);
        TradeOutcomeContext row = replayed.rowsBySale().get("sell-tcs-b").getFirst();
        assertThat(row.getCostEvidence()).isEqualTo(CostEvidence.STATED_OPENING);
        assertThat(row.getAcquisitionDateBound()).isEqualTo(AcquisitionDateBound.ON_OR_BEFORE);
        assertMoney(32000.0, row.getNetProfit());
    }

    @Test
    void replay_whenUnknownCostOpeningIsSplit_keepsUnknownCostAndBoundOnSplitLot() {
        // Given — W-586c figure 4: figure 1's lot split 2:1 after 2020-04-01 -> 300 shares UNKNOWN_COST, ON_OR_BEFORE 2019-03-31
        SecurityMovementEntity opening = openingMovement("open-infy", "INFY", 150.0, null, LocalDate.of(2020, 4, 1),
                LocalDate.of(2019, 3, 31), AcquisitionDateBound.ON_OR_BEFORE);
        CorporateActionEntity split = new CorporateActionEntity();
        split.setId("split-infy");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setStockCode("INFY");
        split.setRatio("2:1");
        split.setExDate(LocalDate.of(2020, 9, 1));
        split.setRecordDate(LocalDate.of(2020, 9, 1));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(List.of(), Map.of(),
                List.of(new ReplayedAction(split, List.of())), List.of(opening), List.of()));

        // Then
        AssetEntity lot = lotNamed(replayed, "open-infy");
        assertMoney(300.0, lot.getQuantity());
        assertMoney(0.0, lot.getPrice());
        assertThat(lot.getCostEvidence()).isEqualTo(CostEvidence.UNKNOWN_COST);
        assertThat(lot.getAcquisitionDateBound()).isEqualTo(AcquisitionDateBound.ON_OR_BEFORE);
        assertThat(lot.getTransactionDate()).isEqualTo(LocalDate.of(2019, 3, 31));
    }

    @Test
    void replay_whenKeyHasOnlyTrades_marksLotsAndRowsCompleteAndExact() {
        // Given — W-586c figure 6: trade-only regression
        TransactionEntity buy = trade("buy-1", "INFY", TransactionType.BUY, 10.0, 100.0, LocalDate.of(2024, 1, 10));
        TransactionEntity sale = trade("sell-1", "INFY", TransactionType.SELL, 4.0, 150.0, LocalDate.of(2024, 6, 10));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(List.of(buy, sale), Map.of(), List.of()));

        // Then
        AssetEntity lot = lotNamed(replayed, "buy-1");
        assertThat(lot.getCostEvidence()).isEqualTo(CostEvidence.COMPLETE);
        assertThat(lot.getAcquisitionDateBound()).isEqualTo(AcquisitionDateBound.EXACT);
        TradeOutcomeContext row = replayed.rowsBySale().get("sell-1").getFirst();
        assertThat(row.getCostEvidence()).isEqualTo(CostEvidence.COMPLETE);
        assertThat(row.getAcquisitionDateBound()).isEqualTo(AcquisitionDateBound.EXACT);
        assertMoney(200.0, row.getNetProfit());
    }

    private static AssetEntity lotNamed(ReplayedHolding replayed, String id) {
        return replayed.lots().stream().filter(lot -> id.equals(lot.getId())).findFirst().orElseThrow();
    }

    private static TransactionEntity trade(String id, String stockCode, TransactionType side, double quantity, double price,
                                           LocalDate date) {
        TransactionEntity trade = new TransactionEntity();
        trade.setId(id);
        trade.setEmail("replay@example.com");
        trade.setStockCode(stockCode);
        trade.setBrokerName(BrokerName.ZERODHA);
        trade.setAccountHolderId("holder-1");
        trade.setAssetType(AssetType.EQUITY);
        trade.setTransactionType(side);
        trade.setQuantity(quantity);
        trade.setPrice(price);
        trade.setTransactionDate(date);
        trade.setSegment(TradeSegment.DELIVERY);
        return trade;
    }

    private static SecurityMovementEntity openingMovement(String id, String stockCode, double quantity, Double unitCost,
                                                          LocalDate movementDate, LocalDate acquisitionDate,
                                                          AcquisitionDateBound bound) {
        SecurityMovementEntity movement = new SecurityMovementEntity();
        movement.setId(id);
        movement.setEmail("replay@example.com");
        movement.setStockCode(stockCode);
        movement.setBrokerName(BrokerName.ZERODHA);
        movement.setAccountHolderId("holder-1");
        movement.setAssetType(AssetType.EQUITY);
        movement.setDirection(MovementDirection.CREDIT);
        movement.setReasonCode(MovementReasonCode.OPENING_POSITION);
        movement.setQuantity(quantity);
        movement.setUnitCost(unitCost);
        movement.setTotalCost(null);
        movement.setMovementDate(movementDate);
        movement.setAcquisitionDate(acquisitionDate);
        movement.setAcquisitionDateBound(bound);
        movement.setAcquisitionMode(AcquisitionMode.PURCHASE);
        return movement;
    }
}
