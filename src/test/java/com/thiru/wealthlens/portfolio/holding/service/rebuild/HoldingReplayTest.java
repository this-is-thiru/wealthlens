package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeLine;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.portfolio.event.entity.model.DemergerDetail;
import com.thiru.wealthlens.portfolio.holding.dto.CoverageTimeline.Range;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Expected figures worked by hand in plans/W-540d1.md (tag docs-history-m6) (Numbers): each row's buy value is price × quantity plus its share of the
 * buy charge; its sell value is price × quantity less its share of the sell charge.
 */
class HoldingReplayTest {

    private static final LocalDate APR_1 = LocalDate.of(2024, 4, 1);
    private static final LocalDate APR_2 = LocalDate.of(2024, 4, 2);
    private static final LocalDate APR_3 = LocalDate.of(2024, 4, 3);
    private static final LocalDate APR_5 = LocalDate.of(2024, 4, 5);
    private static final LocalDate JAN_1 = LocalDate.of(2024, 1, 1);
    private static final LocalDate JAN_15 = LocalDate.of(2024, 1, 15);
    private static final LocalDate FEB_1 = LocalDate.of(2024, 2, 1);
    private static final LocalDate FEB_2 = LocalDate.of(2024, 2, 2);
    private static final LocalDate FEB_3 = LocalDate.of(2024, 2, 3);
    private static final LocalDate FEB_4 = LocalDate.of(2024, 2, 4);
    private static final LocalDate FEB_5 = LocalDate.of(2024, 2, 5);
    private static final LocalDate FEB_10 = LocalDate.of(2024, 2, 10);
    private static final LocalDate FEB_15 = LocalDate.of(2024, 2, 15);
    private static final LocalDate MAR_1 = LocalDate.of(2024, 3, 1);

    @Test
    void replay_whenCoverageHasAStatedGap_refusesTheSaleAndNamesTheGap() {
        // Given
        TransactionEntity buy = trade("buy-1", TransactionType.BUY, 100, 100, LocalDate.parse("2024-05-10"), TradeSegment.DELIVERY);
        TransactionEntity sale = trade("sell-1", TransactionType.SELL, 40, 150, LocalDate.parse("2025-06-10"), TradeSegment.DELIVERY);
        Range gap = new Range(LocalDate.parse("2024-10-01"), LocalDate.parse("2025-05-31"));

        // When
        var blocked = HoldingReplay.replay(new HoldingEntries(List.of(buy, sale), Map.of(), List.of(),
                List.of(), List.of(), Map.of(HoldingKey.of(sale), List.of(gap))));
        var covered = HoldingReplay.replay(new HoldingEntries(List.of(buy, sale), Map.of(), List.of()));

        // Then
        assertThat(blocked.refusedSales()).containsEntry("sell-1",
                "0 held on 2025-06-10, 40 sold; lots before the uncovered gap 2024-10-01 – 2025-05-31 are not counted");
        assertThat(covered.rowsBySale().get("sell-1")).hasSize(1);
        assertMoney(40, covered.rowsBySale().get("sell-1").getFirst().getSellQuantity());
    }

    @Test
    void replay_whenSaleIsABuyback_consumesTheRecordedQuantity() {
        // Given
        TransactionEntity buy = trade("buy-1", TransactionType.BUY, 10, 100, JAN_1, TradeSegment.DELIVERY);
        TransactionEntity sale = trade("sell-1", TransactionType.SELL, 4, 150, FEB_1, TradeSegment.DELIVERY);
        sale.setCorporateActionType(CorporateActionType.BUYBACK);

        // When
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(List.of(buy, sale), Map.of(), List.of()));

        // Then — four sold, six remain
        assertThat(replayed.rowsBySale()).containsKey("sell-1");
        assertRow(replayed.rowsBySale().get("sell-1").getFirst(), 4, 0, 0, 400, 600, 200);
        assertMoney(6, replayed.lots().getFirst().getQuantity());
    }

    @Test
    void compare_whenStoredOutcomeLacksTheBuybackAction_reportsTheDifference() {
        // Given — the stored outcome predates the disposal-action column
        TransactionEntity buy = trade("buy-1", TransactionType.BUY, 4, 100, JAN_1, TradeSegment.DELIVERY);
        TransactionEntity sale = trade("sell-1", TransactionType.SELL, 4, 150, FEB_1, TradeSegment.DELIVERY);
        sale.setCorporateActionType(CorporateActionType.BUYBACK);
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(List.of(buy, sale), Map.of(), List.of()));
        var stored = TJsonMapper.copy(
                replayed.rowsBySale().get("sell-1").getFirst(),
                TradeOutcomeEntity.class);
        stored.setDisposalCorporateAction(null);

        // When
        var differences = HoldingComparison.compare(HoldingKey.of(sale), replayed, List.of(), List.of(stored), false);

        // Then
        assertThat(differences).anySatisfy(difference -> {
            assertThat(difference.field()).isEqualTo("disposalCorporateAction");
            assertThat(difference.replayed()).isEqualTo("BUYBACK");
        });
    }

    @Test
    void replay_whenSaleIsABuyback_carriesTheDisposalAction() {
        // Given
        TransactionEntity buy = trade("buy-1", TransactionType.BUY, 4, 100, JAN_1, TradeSegment.DELIVERY);
        TransactionEntity sale = trade("sell-1", TransactionType.SELL, 4, 150, FEB_1, TradeSegment.DELIVERY);
        sale.setCorporateActionType(CorporateActionType.BUYBACK);

        // When
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(List.of(buy, sale), Map.of(), List.of()));

        // Then
        assertEquals(CorporateActionType.BUYBACK,
                replayed.rowsBySale().get("sell-1").getFirst().getDisposalCorporateAction());
    }

    @Test
    void replay_whenAnIpoCreditIsCreditedBeforeASale_takesItForTheSaleFromTheCreditDateAndCost() {
        // Given — the credit is listed after the sale but dated before it, so the replay orders it first (W-540h1)
        TransactionEntity sale = trade("sell-1", TransactionType.SELL, 4, 150, FEB_1, TradeSegment.DELIVERY);
        SecurityMovementEntity credit = movement("m-ipo", MovementReasonCode.IPO_CREDIT, 10, 100, JAN_1);
        HoldingEntries entries = new HoldingEntries(List.of(sale), Map.of(), List.of(), List.of(credit), List.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — 4 × ₹100 = ₹400 bought on the credit date, 4 × ₹150 = ₹600 sold, ₹200 net, acquired by the IPO
        assertTrue(replayed.refusedSales().isEmpty());
        TradeOutcomeContext row = replayed.rowsBySale().get("sell-1").getFirst();
        assertRow(row, 4, 0.00, 0.00, 400.00, 600.00, 200.00);
        assertEquals(JAN_1, row.getBuyDate());
        assertEquals(AcquisitionMode.IPO, row.getAcquisitionMode());
    }

    @Test
    void replay_whenAnEsopCreditIsSold_usesTheStatedCost() {
        // Given — the fair market value on exercise is the cost basis (W-540h1)
        TransactionEntity sale = trade("sell-1", TransactionType.SELL, 2, 2000, FEB_1, TradeSegment.DELIVERY);
        SecurityMovementEntity credit = movement("m-esop", MovementReasonCode.ESOP_CREDIT, 10, 1500, JAN_1);
        credit.setAllotmentOrTransferDate(JAN_1);

        // When
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(List.of(sale), Map.of(), List.of(), List.of(credit), List.of()));

        // Then — 2 × ₹1,500 = ₹3,000 bought, 2 × ₹2,000 = ₹4,000 sold, ₹1,000 net, acquired under the ESOP
        TradeOutcomeContext row = replayed.rowsBySale().get("sell-1").getFirst();
        assertRow(row, 2, 0.00, 0.00, 3000.00, 4000.00, 1000.00);
        assertEquals(AcquisitionMode.ESOP, row.getAcquisitionMode());
    }

    @Test
    void replay_whenEsopAllotmentPrecedesCredit_keepsAcquisitionDateButCannotSellBeforeCredit() {
        // Given
        SecurityMovementEntity credit = movement("m-esop", MovementReasonCode.ESOP_CREDIT, 10, 1500, FEB_2);
        credit.setAllotmentOrTransferDate(JAN_1);
        TransactionEntity sale = trade("sell-1", TransactionType.SELL, 2, 2000, FEB_1, TradeSegment.DELIVERY);

        // When
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(List.of(sale), Map.of(), List.of(), List.of(credit), List.of()));

        // Then
        assertThat(replayed.refusedSales()).containsKey("sell-1");
        assertEquals(JAN_1, lotNamed(replayed, "m-esop").getTransactionDate());
    }

    @Test
    void replay_whenEsopHasNoAllotmentOrTransferDate_refuses() {
        // Given
        SecurityMovementEntity credit = movement("m-esop", MovementReasonCode.ESOP_CREDIT, 10, 1500, FEB_2);

        // When / Then
        assertThrows(IllegalArgumentException.class,
                () -> HoldingReplay.replay(new HoldingEntries(List.of(), Map.of(), List.of(), List.of(credit), List.of())));
    }

    @Test
    void replay_whenTheSameEntriesAreReplayedTwice_makesTheSameLotsAndRows() {
        // Given
        TransactionEntity sale = trade("sell-1", TransactionType.SELL, 4, 150, FEB_1, TradeSegment.DELIVERY);
        SecurityMovementEntity credit = movement("m-ipo", MovementReasonCode.IPO_CREDIT, 10, 100, JAN_1);
        HoldingEntries entries = new HoldingEntries(List.of(sale), Map.of(), List.of(), List.of(credit), List.of());

        // When
        ReplayedHolding first = HoldingReplay.replay(entries);
        ReplayedHolding second = HoldingReplay.replay(entries);

        // Then
        assertEquals(first.lots(), second.lots());
        assertEquals(first.rowsBySale(), second.rowsBySale());
        assertMoney(6.0, first.lots().getFirst().getQuantity());
    }

    @Test
    void replay_whenTwoBuysAndTwoSales_givesTheHandWorkedRows() {
        // Given
        TransactionEntity buyA = trade("buy-a", TransactionType.BUY, 10, 100, APR_1, TradeSegment.DELIVERY);
        TransactionEntity buyB = trade("buy-b", TransactionType.BUY, 5, 120, APR_2, TradeSegment.DELIVERY);
        TransactionEntity sellOne = trade("sell-1", TransactionType.SELL, 12, 130, APR_3, TradeSegment.DELIVERY);
        TransactionEntity sellTwo = trade("sell-2", TransactionType.SELL, 3, 110, APR_5, TradeSegment.DELIVERY);
        HoldingEntries entries = new HoldingEntries(List.of(buyA, buyB, sellOne, sellTwo), Map.of(
                "buy-a", charge("buy-a", "BROKERAGE", 10.00),
                "buy-b", charge("buy-b", "BROKERAGE", 6.00),
                "sell-1", charge("sell-1", "STT", 15.60)), List.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        List<TradeOutcomeContext> first = replayed.rowsBySale().get("sell-1");
        assertEquals(2, first.size());
        assertRow(first.get(0), 10, 10.00, 13.00, 1010.00, 1287.00, 277.00);
        assertRow(first.get(1), 2, 2.40, 2.60, 242.40, 257.40, 15.00);
        List<TradeOutcomeContext> second = replayed.rowsBySale().get("sell-2");
        assertEquals(1, second.size());
        assertRow(second.getFirst(), 3, 3.60, 0.00, 363.60, 330.00, -33.60);
        assertTrue(replayed.lots().stream().allMatch(lot -> lot.getQuantity() == 0.0), "every lot sold out");
        assertTrue(replayed.refusedSales().isEmpty());
    }

    @Test
    void replay_whenASaleExceedsWhatIsHeldOnItsDay_refusesItAndLeavesTheLots() {
        // Given: 10 + 5 = 15 held on 2 Apr
        HoldingEntries entries = new HoldingEntries(List.of(
                trade("buy-a", TransactionType.BUY, 10, 100, APR_1, TradeSegment.DELIVERY),
                trade("buy-b", TransactionType.BUY, 5, 120, APR_2, TradeSegment.DELIVERY),
                trade("sell-1", TransactionType.SELL, 16, 130, APR_2, TradeSegment.DELIVERY)), Map.of(), List.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        assertTrue(replayed.refusedSales().containsKey("sell-1"));
        assertTrue(replayed.rowsBySale().isEmpty());
        assertEquals(List.of(10.0, 5.0), replayed.lots().stream().map(AssetEntity::getQuantity).toList());
    }

    @Test
    void replay_whenTheOnlyLotIsBoughtAfterTheSale_refusesTheSale() {
        // Given
        HoldingEntries entries = new HoldingEntries(List.of(
                trade("sell-1", TransactionType.SELL, 1, 130, APR_2, TradeSegment.DELIVERY),
                trade("buy-a", TransactionType.BUY, 10, 100, APR_3, TradeSegment.DELIVERY)), Map.of(), List.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        assertTrue(replayed.refusedSales().containsKey("sell-1"));
    }

    @Test
    void replay_whenTheSaleIsIntraday_takesNoDeliveryLot() {
        // Given
        HoldingEntries entries = new HoldingEntries(List.of(
                trade("buy-a", TransactionType.BUY, 10, 100, APR_1, TradeSegment.DELIVERY),
                trade("sell-1", TransactionType.SELL, 5, 130, APR_1, TradeSegment.INTRADAY)), Map.of(), List.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        assertTrue(replayed.refusedSales().containsKey("sell-1"));
        assertMoney(10.0, replayed.lots().getFirst().getQuantity());
    }

    @Test
    void replay_whenTheBuyHasNoRecordedCharge_theLotCostsTheChargeEntered() {
        // Given
        TransactionEntity buy = trade("buy-a", TransactionType.BUY, 10, 100, APR_1, TradeSegment.DELIVERY);
        buy.setBrokerCharges(7.00);

        // When
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(List.of(buy), Map.of(), List.of()));

        // Then
        assertMoney(7.00, replayed.lots().getFirst().getBrokerCharges());
        assertEquals("buy-a", replayed.lots().getFirst().getId());
    }

    @Test
    void replay_whenASplitWasPerformedBeforeTheSale_sellsTheSplitShares() {
        // Given: plans/W-540d1b.md (tag docs-history-m6) Numbers, row 1 (W-540.md §B5 "Late split", performed in time)
        TransactionEntity buy = trade("buy-a", TransactionType.BUY, 10, 1000, JAN_1, TradeSegment.DELIVERY);
        TransactionEntity sale = trade("sell-1", TransactionType.SELL, 6, 520, MAR_1, TradeSegment.DELIVERY);
        ReplayedAction split = new ReplayedAction(action("split-1", CorporateActionType.STOCK_SPLIT, "2:1", null), List.of());
        HoldingEntries entries = new HoldingEntries(List.of(buy, sale), Map.of("buy-a", charge("buy-a", "BROKERAGE", 10.00)),
                List.of(split));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then: 10 at ₹1,000 became 20 at ₹500; 6 sold carry 10.00 × 6/20 = 3.00; 3,120 − (3,000 + 3.00) = 117.00
        TradeOutcomeContext row = replayed.rowsBySale().get("sell-1").getFirst();
        assertRow(row, 6, 3.00, 0.00, 3003.00, 3120.00, 117.00);
        assertMoney(1000.00, row.getOriginalBuyPrice());
        assertMoney(500.00, row.getCorporateActionAdjustedBuyPrice());
        AssetEntity lot = replayed.lots().getFirst();
        assertMoney(14.0, lot.getQuantity());
        assertMoney(500.00, lot.getPrice());
        assertMoney(3.00, lot.getAllocatedBuyCharges());
    }

    @Test
    void replay_whenABonusWasAllotted_countsWholeSharesAndSellsTheBonusLotLast() {
        // Given: plans/W-540d1b.md (tag docs-history-m6) Numbers, row 2: (7 + 4) whole shares × 1 / 2 = 5 bonus shares, allotted 3 Feb
        TransactionEntity first = trade("buy-a", TransactionType.BUY, 7, 300, JAN_1, TradeSegment.DELIVERY);
        TransactionEntity second = trade("buy-b", TransactionType.BUY, 4.5, 300, JAN_15, TradeSegment.DELIVERY);
        CorporateActionEntity bonus = action("bonus-1", CorporateActionType.BONUS, "1:2", FEB_3);
        TransactionEntity allotment = allotment("allot-1", 5, FEB_3, bonus);
        TransactionEntity sale = trade("sell-1", TransactionType.SELL, 12, 310, MAR_1, TradeSegment.DELIVERY);
        HoldingEntries entries = new HoldingEntries(List.of(first, second, allotment, sale), Map.of(),
                List.of(new ReplayedAction(bonus, List.of(allotment))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then: 7 → net 70.00; 4.5 → net 45.00; 0.5 of the bonus at ₹0 → net 155.00, held 3 Feb – 1 Mar 2024 = 27 days
        List<TradeOutcomeContext> rows = replayed.rowsBySale().get("sell-1");
        assertEquals(3, rows.size());
        assertRow(rows.get(0), 7, 0.00, 0.00, 2100.00, 2170.00, 70.00);
        assertRow(rows.get(1), 4.5, 0.00, 0.00, 1350.00, 1395.00, 45.00);
        assertRow(rows.get(2), 0.5, 0.00, 0.00, 0.00, 155.00, 155.00);
        assertEquals(27L, rows.get(2).getHoldingPeriodDays());
        assertMoney(0.00, rows.get(2).getOriginalBuyPrice());
        AssetEntity bonusLot = replayed.lots().stream().filter(lot -> "allot-1".equals(lot.getId())).findFirst().orElseThrow();
        assertMoney(4.5, bonusLot.getQuantity());
        assertEquals(FEB_3, bonusLot.getTransactionDate());
        assertEquals(3, replayed.lots().size(), "the allotment is the bonus's record, not a buy of its own");
    }

    @Test
    void replay_whenABuyFallsBetweenTheRecordDateAndTheAllotment_sellsItBeforeTheBonusLot() {
        // Given: plans/W-540d1b.md (tag docs-history-m6) Numbers, row 3: the bonus lot is made on 1 Feb but dated 3 Feb, after the 2 Feb buy
        TransactionEntity held = trade("buy-a", TransactionType.BUY, 10, 100, JAN_1, TradeSegment.DELIVERY);
        TransactionEntity between = trade("buy-b", TransactionType.BUY, 2, 150, FEB_2, TradeSegment.DELIVERY);
        CorporateActionEntity bonus = action("bonus-1", CorporateActionType.BONUS, "1:1", FEB_3);
        TransactionEntity allotment = allotment("allot-1", 10, FEB_3, bonus);
        TransactionEntity sale = trade("sell-1", TransactionType.SELL, 12, 200, FEB_4, TradeSegment.DELIVERY);
        HoldingEntries entries = new HoldingEntries(List.of(held, between, allotment, sale), Map.of(),
                List.of(new ReplayedAction(bonus, List.of(allotment))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then: 10 from 1 Jan, then 2 from 2 Feb; the bonus lot keeps all 10
        List<TradeOutcomeContext> rows = replayed.rowsBySale().get("sell-1");
        assertEquals(List.of(JAN_1, FEB_2), rows.stream().map(TradeOutcomeContext::getBuyDate).toList());
        assertMoney(150.00, rows.get(1).getOriginalBuyPrice());
        assertMoney(10.0, replayed.lots().stream().filter(lot -> "allot-1".equals(lot.getId())).findFirst().orElseThrow()
                .getQuantity());
    }

    @Test
    void replay_whenTheBonusHasNoAllotmentTransaction_namesItsLotAfterTheAction() {
        // Given
        TransactionEntity held = trade("buy-a", TransactionType.BUY, 4, 100, JAN_1, TradeSegment.DELIVERY);
        CorporateActionEntity bonus = action("bonus-1", CorporateActionType.BONUS, "1:2", FEB_3);
        HoldingEntries entries = new HoldingEntries(List.of(held), Map.of(), List.of(new ReplayedAction(bonus, List.of())));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then: 4 × 1 / 2 = 2, under a name no stored lot has, so the comparison cannot pair it
        AssetEntity bonusLot = replayed.lots().get(1);
        assertEquals("bonus bonus-1", bonusLot.getId());
        assertMoney(2.0, bonusLot.getQuantity());
    }

    @Test
    void replay_whenNoLotPredatesTheExDate_leavesTheLaterBuyAlone() {
        // Given: the buy on the ex-date has the post-split quantity
        TransactionEntity buy = trade("buy-a", TransactionType.BUY, 10, 1000, FEB_1, TradeSegment.DELIVERY);
        ReplayedAction split = new ReplayedAction(action("split-1", CorporateActionType.STOCK_SPLIT, "2:1", null), List.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(new HoldingEntries(List.of(buy), Map.of(), List.of(split)));

        // Then
        assertMoney(10.0, replayed.lots().getFirst().getQuantity());
        assertMoney(1000.00, replayed.lots().getFirst().getPrice());
    }

    @Test
    void replay_whenTheActionIsNotOneItReplays_refusesIt() {
        // Given
        TransactionEntity buy = trade("buy-a", TransactionType.BUY, 10, 1000, JAN_1, TradeSegment.DELIVERY);
        ReplayedAction rename = new ReplayedAction(action("rename-1", CorporateActionType.NAME_OR_SYMBOL_CHANGE, null, null), List.of());
        HoldingEntries entries = new HoldingEntries(List.of(buy), Map.of(), List.of(rename));

        // When / Then
        assertThrows(IllegalArgumentException.class, () -> HoldingReplay.replay(entries));
    }

    @Test
    void replay_whenADemergerWasPerformed_replaysTheParentMainAndChildHoldingsTogether() {
        // Given: plans/W-540d1b.md (tag docs-history-m6) (W-540d1b2) Numbers; PAR becomes MAIN, CHD allotted 5 Feb
        TransactionEntity buyA = stock(trade("buy-a", TransactionType.BUY, 10, 1000, JAN_1, TradeSegment.DELIVERY), "PAR");
        TransactionEntity buyB = stock(trade("buy-b", TransactionType.BUY, 5, 1200, JAN_15, TradeSegment.DELIVERY), "PAR");
        TransactionEntity early = stock(trade("sell-par", TransactionType.SELL, 4, 1100, LocalDate.of(2024, 1, 20),
                TradeSegment.DELIVERY), "PAR");
        CorporateActionEntity demerger = demerger();
        TransactionEntity allotA = stock(allotment("allot-a", 3, FEB_5, demerger), "CHD");
        allotA.setPrice(400);
        TransactionEntity allotB = stock(allotment("allot-b", 2, FEB_5, demerger), "CHD");
        allotB.setPrice(480);
        TransactionEntity sellChild = stock(trade("sell-chd", TransactionType.SELL, 3, 450, MAR_1, TradeSegment.DELIVERY), "CHD");
        TransactionEntity sellMain = stock(trade("sell-main", TransactionType.SELL, 6, 900, MAR_1, TradeSegment.DELIVERY), "MAIN");
        HoldingEntries entries = new HoldingEntries(List.of(buyA, buyB, early, allotA, allotB, sellChild, sellMain),
                Map.of("buy-a", charge("buy-a", "BROKERAGE", 10.00), "buy-b", charge("buy-b", "BROKERAGE", 6.00)),
                List.of(new ReplayedAction(demerger, List.of(allotA, allotB))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then: child A 3 at ₹400 with ₹1.20 → 1,350.00 − 1,201.20 = 148.80, held 1 Jan – 1 Mar 2024 = 60 days
        TradeOutcomeContext child = replayed.rowsBySale().get("sell-chd").getFirst();
        assertRow(child, 3, 1.20, 0.00, 1201.20, 1350.00, 148.80);
        assertMoney(400.00, child.getOriginalBuyPrice());
        assertEquals(60L, child.getHoldingPeriodDays());
        // and parent A, 6 left at ₹800 with (8.80 − 4.00) = 4.80 → 5,400.00 − 4,804.80 = 595.20
        assertRow(replayed.rowsBySale().get("sell-main").getFirst(), 6, 4.80, 0.00, 4804.80, 5400.00, 595.20);
        AssetEntity mainB = lotNamed(replayed, "buy-b");
        assertEquals("MAIN", mainB.getStockCode());
        assertMoney(960.00, mainB.getPrice());
        assertMoney(4.80, mainB.getBrokerCharges());
        AssetEntity childB = lotNamed(replayed, "allot-b");
        assertMoney(2.0, childB.getQuantity());
        assertMoney(480.00, childB.getPrice());
        assertMoney(1.20, childB.getBrokerCharges());
        assertTrue(replayed.refusedSales().isEmpty(), replayed.refusedSales()::toString);
    }

    @Test
    void replay_whenAChildHasNoAllotmentOfItsQuantity_namesItAfterTheActionAndItsPlace() {
        // Given: 2 held, 1 new for every 2, and no allotment transaction stored
        TransactionEntity buy = stock(trade("buy-a", TransactionType.BUY, 2, 1000, JAN_1, TradeSegment.DELIVERY), "PAR");
        HoldingEntries entries = new HoldingEntries(List.of(buy), Map.of(), List.of(new ReplayedAction(demerger(), List.of())));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        assertEquals(List.of("buy-a", "demerger demerger-1 0"), replayed.lots().stream().map(AssetEntity::getId).toList());
    }

    @Test
    void replay_whenADemergerCreatesAChildLot_carriesAvailableFromItsCreditDate() {
        // Given — 10 PAR bought 1 Jan, demerged with its child credited 5 Feb
        TransactionEntity buy = stock(trade("buy-a", TransactionType.BUY, 10, 1000, JAN_1, TradeSegment.DELIVERY), "PAR");
        HoldingEntries entries = new HoldingEntries(List.of(buy), Map.of(), List.of(new ReplayedAction(demerger(), List.of())));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — the child inherits the parent's acquisition date but is available only from its credit date
        assertEquals(FEB_5, lotNamed(replayed, "demerger demerger-1 0").getAvailableFrom());
    }

    @Test
    void replay_whenAMergerCreatesAConvertedLot_carriesAvailableFromItsCreditDate() {
        // Given — 10 OLDCO bought 1 Jan, merged 1:1 into NEWCO on 1 Feb
        TransactionEntity buy = stock(trade("buy-a", TransactionType.BUY, 10, 1000, JAN_1, TradeSegment.DELIVERY), "OLDCO");
        CorporateActionEntity merger = conversion("merger-1", CorporateActionType.MERGER, "OLDCO");
        HoldingEntries entries = new HoldingEntries(List.of(buy), Map.of(),
                List.of(new ReplayedAction(merger, List.of(), List.of(instrumentLeg("NEWCO", "1:1", "100")))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        assertEquals(FEB_1, lotNamed(replayed, "merger merger-1 0").getAvailableFrom());
    }

    @Test
    void replay_whenTwoEqualParentsWereDemerged_keepsEachCreditOnItsParent() {
        // Given: parents A = 2 (1 Jan) and B = 2 (15 Jan), 1:2; each credit carries its parent's lot id
        TransactionEntity buyA = stock(trade("buy-a", TransactionType.BUY, 2, 1000, JAN_1, TradeSegment.DELIVERY), "PAR");
        TransactionEntity buyB = stock(trade("buy-b", TransactionType.BUY, 2, 1000, JAN_15, TradeSegment.DELIVERY), "PAR");
        CorporateActionEntity demerger = demerger();
        TransactionEntity creditA = stock(allotment("credit-a", 1, FEB_5, demerger), "CHD");
        creditA.setSourceLotId("buy-a");
        TransactionEntity creditB = stock(allotment("credit-b", 1, FEB_5, demerger), "CHD");
        creditB.setSourceLotId("buy-b");
        HoldingEntries entries = new HoldingEntries(List.of(buyA, buyB), Map.of(),
                List.of(new ReplayedAction(demerger, List.of(creditA, creditB))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        assertEquals(List.of("buy-a", "buy-b", "credit-a", "credit-b"),
                replayed.lots().stream().map(AssetEntity::getId).toList());
        assertEquals(List.of("buy-a", "buy-b"),
                replayed.conversionCredits().stream().map(ReplayedHolding.ConversionCredit::sourceLotId).toList());
        assertEquals(List.of(Optional.of("credit-a"), Optional.of("credit-b")),
                replayed.conversionCredits().stream().map(ReplayedHolding.ConversionCredit::existingTransactionId).toList());
    }

    @Test
    void replay_whenAnEarlierSplitDoublesTheParents_keepsTheCreditIds() {
        // Given: parents A = 2 and B = 2; a 2:1 split before the demerger doubles them to 4 each
        TransactionEntity buyA = stock(trade("buy-a", TransactionType.BUY, 2, 1000, JAN_1, TradeSegment.DELIVERY), "PAR");
        TransactionEntity buyB = stock(trade("buy-b", TransactionType.BUY, 2, 1000, JAN_15, TradeSegment.DELIVERY), "PAR");
        CorporateActionEntity split = action("split-1", CorporateActionType.STOCK_SPLIT, "2:1", null);
        split.setStockCode("PAR");
        split.setExDate(LocalDate.of(2024, 1, 20));
        split.setRecordDate(LocalDate.of(2024, 1, 20));
        CorporateActionEntity demerger = demerger();
        TransactionEntity creditA = stock(allotment("credit-a", 2, FEB_5, demerger), "CHD");
        creditA.setSourceLotId("buy-a");
        TransactionEntity creditB = stock(allotment("credit-b", 2, FEB_5, demerger), "CHD");
        creditB.setSourceLotId("buy-b");
        HoldingEntries entries = new HoldingEntries(List.of(buyA, buyB), Map.of(),
                List.of(new ReplayedAction(split, List.of()), new ReplayedAction(demerger, List.of(creditA, creditB))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then: 4 + 4 parents → children 2 + 2, each keeping its credit id
        assertEquals(List.of("buy-a", "buy-b", "credit-a", "credit-b"),
                replayed.lots().stream().map(AssetEntity::getId).toList());
        assertMoney(2.0, lotNamed(replayed, "credit-a").getQuantity());
        assertMoney(2.0, lotNamed(replayed, "credit-b").getQuantity());
    }

    @Test
    void replay_whenUnlinkedEqualCreditsCannotBeTold_refusesNamingThem() {
        // Given: parents 2 and 2 on the same day; two credits of 1 each with no source and no stored child lots
        TransactionEntity buyA = stock(trade("buy-a", TransactionType.BUY, 2, 1000, JAN_1, TradeSegment.DELIVERY), "PAR");
        TransactionEntity buyB = stock(trade("buy-b", TransactionType.BUY, 2, 1000, JAN_1, TradeSegment.DELIVERY), "PAR");
        CorporateActionEntity demerger = demerger();
        TransactionEntity creditX = stock(allotment("credit-x", 1, FEB_5, demerger), "CHD");
        TransactionEntity creditY = stock(allotment("credit-y", 1, FEB_5, demerger), "CHD");
        HoldingEntries entries = new HoldingEntries(List.of(buyA, buyB), Map.of(),
                List.of(new ReplayedAction(demerger, List.of(creditX, creditY))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        assertTrue(replayed.refusedActions().containsValue(
                        "demerger demerger-1 credits [credit-x, credit-y] cannot be matched to a parent lot"),
                replayed.refusedActions()::toString);
    }

    @Test
    void replay_whenOneUnlinkedCreditMeetsOneChild_adoptsIt() {
        // Given: one parent of 4 at 1:2; one credit of 2 with no source
        TransactionEntity buy = stock(trade("buy-a", TransactionType.BUY, 4, 1000, JAN_1, TradeSegment.DELIVERY), "PAR");
        CorporateActionEntity demerger = demerger();
        TransactionEntity credit = stock(allotment("credit", 2, FEB_5, demerger), "CHD");
        HoldingEntries entries = new HoldingEntries(List.of(buy), Map.of(),
                List.of(new ReplayedAction(demerger, List.of(credit))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then: the sole unlinked credit is adopted, its parent recorded
        assertEquals(List.of("buy-a", "credit"), replayed.lots().stream().map(AssetEntity::getId).toList());
        ReplayedHolding.ConversionCredit adopted = replayed.conversionCredits().getFirst();
        assertEquals("buy-a", adopted.sourceLotId());
        assertEquals(Optional.of("credit"), adopted.existingTransactionId());
    }

    @Test
    void replay_whenADemergedChildIsPartlySold_keepsTheCreditAsAllotted() {
        // Given — a parent of 4 at ₹100, a 1:2 demerger at 20 %, then 1 child share sold
        TransactionEntity parent = stock(trade("buy-a", TransactionType.BUY, 4, 100, JAN_1, TradeSegment.DELIVERY), "PAR");
        CorporateActionEntity demerger = demerger();
        TransactionEntity credit = stock(allotment("credit", 2, FEB_5, demerger), "CHD");
        credit.setSourceLotId("buy-a");
        TransactionEntity sale = stock(trade("sell-child", TransactionType.SELL, 1, 50, MAR_1, TradeSegment.DELIVERY), "CHD");
        HoldingEntries entries = new HoldingEntries(List.of(parent, credit, sale), Map.of(),
                List.of(new ReplayedAction(demerger, List.of(credit))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — the credit keeps the 2 shares as allotted, at 100 × 20/100 × 2/1 = 40, not the sold-down 1
        ReplayedHolding.ConversionCredit captured = replayed.conversionCredits().getFirst();
        assertThat(captured.quantity()).isCloseTo(2.0, within(1e-6));
        assertMoney(40, captured.price());
    }

    @Test
    void replay_whenSharesAreSoldAndBoughtOnTheExDate_awardsOnlyTheOpeningHolding() {
        // Given
        TransactionEntity before = trade("buy-before", TransactionType.BUY, 4, 100, JAN_1, TradeSegment.DELIVERY);
        TransactionEntity sale = trade("sell-on-ex", TransactionType.SELL, 4, 110, FEB_1, TradeSegment.DELIVERY);
        TransactionEntity sameDay = trade("buy-on-ex", TransactionType.BUY, 2, 120, FEB_1, TradeSegment.DELIVERY);
        CorporateActionEntity bonus = action("bonus-ex-date", CorporateActionType.BONUS, "1:1", FEB_3);
        bonus.setRecordDate(FEB_2);
        HoldingEntries entries = new HoldingEntries(List.of(before, sale, sameDay), Map.of(),
                List.of(new ReplayedAction(bonus, List.of())));

        // When
        ReplayedHolding result = HoldingReplay.replay(entries);

        // Then
        AssetEntity bonusLot = lotNamed(result, "bonus bonus-ex-date");
        assertMoney(4.0, bonusLot.getQuantity());
        assertEquals(FEB_3, bonusLot.getTransactionDate());
        assertMoney(2.0, lotNamed(result, "buy-on-ex").getQuantity());
        assertTrue(result.refusedSales().isEmpty());
    }

    @Test
    void replay_whenRecordAndExDateOrdersDiffer_appliesTheSplitBeforeTheBonusAndSale() {
        // Given
        TransactionEntity holding = trade("buy-before", TransactionType.BUY, 4, 100, JAN_1, TradeSegment.DELIVERY);
        TransactionEntity sale = trade("sell-after-split", TransactionType.SELL, 6, 70, FEB_2, TradeSegment.DELIVERY);
        CorporateActionEntity split = action("split-ex-date", CorporateActionType.STOCK_SPLIT, "2:1", null);
        split.setRecordDate(FEB_4);
        CorporateActionEntity bonus = action("bonus-ex-date", CorporateActionType.BONUS, "1:1", FEB_3);
        bonus.setExDate(FEB_2);
        bonus.setRecordDate(FEB_2);
        HoldingEntries entries = new HoldingEntries(List.of(holding, sale), Map.of(),
                List.of(new ReplayedAction(bonus, List.of()), new ReplayedAction(split, List.of())));

        // When
        ReplayedHolding result = HoldingReplay.replay(entries);

        // Then
        assertTrue(result.refusedSales().isEmpty(), result.refusedSales()::toString);
        assertMoney(8.0, lotNamed(result, "bonus bonus-ex-date").getQuantity());
        assertMoney(2.0, lotNamed(result, "buy-before").getQuantity());
        assertMoney(120.0, result.rowsBySale().get("sell-after-split").getFirst().getNetProfit());
    }

    @Test
    void replay_whenTwoActionsShareAnExDate_usesTheRecordedPriority() {
        // Given
        TransactionEntity holding = trade("buy-before", TransactionType.BUY, 4, 100, JAN_1, TradeSegment.DELIVERY);
        CorporateActionEntity split = action("z-split", CorporateActionType.STOCK_SPLIT, "2:1", null);
        split.setPriority(1);
        CorporateActionEntity bonus = action("a-bonus", CorporateActionType.BONUS, "1:1", FEB_3);
        bonus.setPriority(2);
        HoldingEntries entries = new HoldingEntries(List.of(holding), Map.of(),
                List.of(new ReplayedAction(bonus, List.of()), new ReplayedAction(split, List.of())));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        assertMoney(8.0, lotNamed(replayed, "bonus a-bonus").getQuantity());
    }

    @Test
    void replay_whenTheChildCreditsLater_refusesAnEarlierSaleAndKeepsTheParentBuyDate() {
        // Given
        TransactionEntity parent = stock(trade("buy-before", TransactionType.BUY, 4, 1000, JAN_1, TradeSegment.DELIVERY), "PAR");
        CorporateActionEntity demerger = demerger();
        TransactionEntity early = stock(trade("sell-early", TransactionType.SELL, 1, 450, FEB_3, TradeSegment.DELIVERY), "CHD");
        TransactionEntity credited = stock(allotment("credit", 2, FEB_4, demerger), "CHD");
        TransactionEntity onCredit = stock(trade("sell-on-credit", TransactionType.SELL, 1, 450, FEB_4, TradeSegment.DELIVERY), "CHD");
        HoldingEntries entries = new HoldingEntries(List.of(parent, early, credited, onCredit), Map.of(),
                List.of(new ReplayedAction(demerger, List.of(credited))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        assertTrue(replayed.refusedSales().containsKey("sell-early"));
        TradeOutcomeContext row = replayed.rowsBySale().get("sell-on-credit").getFirst();
        assertEquals(JAN_1, row.getBuyDate());
        assertMoney(50.0, row.getNetProfit());
        assertMoney(1.0, lotNamed(replayed, "credit").getQuantity());
    }

    @Test
    void replay_whenTheChildIsCreditedOnTheNextActionsExDate_excludesItFromThatOpeningHolding() {
        // Given
        TransactionEntity parent = stock(trade("buy-before", TransactionType.BUY, 4, 1000, JAN_1, TradeSegment.DELIVERY), "PAR");
        CorporateActionEntity demerger = demerger();
        CorporateActionEntity bonus = action("child-bonus", CorporateActionType.BONUS, "1:1", MAR_1);
        bonus.setStockCode("CHD");
        bonus.setExDate(FEB_5);
        bonus.setRecordDate(FEB_5);
        HoldingEntries entries = new HoldingEntries(List.of(parent), Map.of(),
                List.of(new ReplayedAction(demerger, List.of()), new ReplayedAction(bonus, List.of())));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        assertEquals(List.of("buy-before", "demerger demerger-1 0"), replayed.lots().stream().map(AssetEntity::getId).toList());
    }

    @Test
    void replay_whenNoAllotmentDateIsRecorded_usesTheExDateForTheChildCredit() {
        // Given
        TransactionEntity parent = stock(trade("buy-before", TransactionType.BUY, 4, 1000, JAN_1, TradeSegment.DELIVERY), "PAR");
        CorporateActionEntity demerger = demerger();
        demerger.setRecordDate(FEB_2);
        demerger.setAllotmentDate(null);
        TransactionEntity sale = stock(trade("sell", TransactionType.SELL, 1, 450, FEB_1, TradeSegment.DELIVERY), "CHD");
        HoldingEntries entries = new HoldingEntries(List.of(parent, sale), Map.of(),
                List.of(new ReplayedAction(demerger, List.of())));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        assertTrue(replayed.refusedSales().isEmpty(), replayed.refusedSales()::toString);
        assertMoney(50.0, replayed.rowsBySale().get("sell").getFirst().getNetProfit());
    }

    @Test
    void replay_whenBonusSharesAreLaterSold_capturesTheOriginalCreditAndItsIdentity() {
        // Given
        TransactionEntity buy = trade("buy-before", TransactionType.BUY, 4, 100, JAN_1, TradeSegment.DELIVERY);
        TransactionEntity sale = trade("sell-original", TransactionType.SELL, 4, 110, FEB_1, TradeSegment.DELIVERY);
        CorporateActionEntity bonus = action("bonus", CorporateActionType.BONUS, "1:1", FEB_3);
        TransactionEntity oldCredit = allotment("old-credit", 2, FEB_3, bonus);
        TransactionEntity sellCredit = trade("sell-credit", TransactionType.SELL, 1, 120, FEB_4, TradeSegment.DELIVERY);
        HoldingEntries entries = new HoldingEntries(List.of(buy, sale, oldCredit, sellCredit), Map.of(),
                List.of(new ReplayedAction(bonus, List.of(oldCredit))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        ReplayedHolding.BonusCredit credit = replayed.bonusCredits().getFirst();
        assertEquals(4, credit.quantity());
        assertEquals(Optional.of("old-credit"), credit.existingTransactionId());
        assertEquals(FEB_3, credit.creditDate());
        assertEquals(HoldingKey.of(buy), credit.key());
        assertMoney(3.0, lotNamed(replayed, "old-credit").getQuantity());
        assertMoney(2.0, oldCredit.getQuantity());
    }

    @Test
    void replay_whenAMergerConvertsTheEntitledLots_makesTargetLotsWithTheSourceDateAndCost() {
        // Given — 10 OLDCO at ₹1,000 with ₹10 charge become 10 NEWCO at ₹1,000 on the ex-date (W-540i1)
        TransactionEntity buy = stock(trade("buy-a", TransactionType.BUY, 10, 1000, JAN_1, TradeSegment.DELIVERY), "OLDCO");
        CorporateActionEntity merger = conversion("merger-1", CorporateActionType.MERGER, "OLDCO");
        HoldingEntries entries = new HoldingEntries(List.of(buy), Map.of("buy-a", charge("buy-a", "BROKERAGE", 10.00)),
                List.of(new ReplayedAction(merger, List.of(), List.of(instrumentLeg("NEWCO", "1:1", "100")))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — the source is closed and the target keeps its acquisition date, cost and charge
        assertEquals(List.of("buy-a", "merger merger-1 0"), replayed.lots().stream().map(AssetEntity::getId).toList());
        AssetEntity target = lotNamed(replayed, "merger merger-1 0");
        assertEquals("NEWCO", target.getStockCode());
        assertMoney(10.0, target.getQuantity());
        assertMoney(1000.00, target.getPrice());
        assertMoney(10.00, target.getBrokerCharges());
        assertEquals(JAN_1, target.getTransactionDate());
        assertMoney(0.0, lotNamed(replayed, "buy-a").getQuantity());
        ReplayedHolding.ConversionCredit credit = replayed.conversionCredits().getFirst();
        assertEquals("buy-a", credit.sourceLotId());
        assertMoney(10.0, credit.quantity());
    }

    @Test
    void replay_whenAnEquityMergerLeavesAFraction_takesWholeUnitsOnly() {
        // Given — 5 OLDCO at ₹1,000, one new share for every two held: floor(2.5) = 2 at ₹2,000 (W-540i1)
        TransactionEntity buy = stock(trade("buy-a", TransactionType.BUY, 5, 1000, JAN_1, TradeSegment.DELIVERY), "OLDCO");
        CorporateActionEntity merger = conversion("merger-1", CorporateActionType.MERGER, "OLDCO");
        HoldingEntries entries = new HoldingEntries(List.of(buy), Map.of(),
                List.of(new ReplayedAction(merger, List.of(), List.of(instrumentLeg("NEWCO", "1:2", "100")))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        AssetEntity target = lotNamed(replayed, "merger merger-1 0");
        assertMoney(2.0, target.getQuantity());
        assertMoney(2000.00, target.getPrice());
    }

    @Test
    void replay_whenASchemeMergerConvertsAFundLot_keepsFractionalUnits() {
        // Given — 7 units at ₹100 merge 3:2 into 10.5 units at ₹66.67, keeping the ₹700 cost (W-540i1)
        TransactionEntity buy = stock(trade("buy-a", TransactionType.BUY, 7, 100, JAN_1, TradeSegment.DELIVERY), "OLDSCHEME");
        buy.setAssetType(AssetType.MUTUAL_FUND);
        CorporateActionEntity merger = conversion("scheme-1", CorporateActionType.SCHEME_MERGER, "OLDSCHEME");
        HoldingEntries entries = new HoldingEntries(List.of(buy), Map.of(),
                List.of(new ReplayedAction(merger, List.of(), List.of(instrumentLeg("NEWSCHEME", "3:2", "100")))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        AssetEntity target = lotNamed(replayed, "scheme_merger scheme-1 0");
        assertMoney(10.5, target.getQuantity());
        assertMoney(66.67, target.getPrice());
        assertMoney(700.00, target.getQuantity() * target.getPrice());
        assertEquals(JAN_1, target.getTransactionDate());
    }

    @Test
    void replay_whenAConsolidationWithCashConsolidates_keepsTheCostAndClosesTheSource() {
        // Given — 4 shares at ₹1,000 consolidate 1:2 into 2 at ₹2,000, ₹25 paid per unit (W-540i1)
        TransactionEntity buy = stock(trade("buy-a", TransactionType.BUY, 4, 1000, JAN_1, TradeSegment.DELIVERY), "OLDCO");
        CorporateActionEntity consolidation = conversion("consolidation-1", CorporateActionType.CONSOLIDATION_WITH_CASH, "OLDCO");
        HoldingEntries entries = new HoldingEntries(List.of(buy), Map.of(),
                List.of(new ReplayedAction(consolidation, List.of(),
                        List.of(instrumentLeg("OLDCO", "1:2", "100"), cashLeg("25")))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        AssetEntity target = lotNamed(replayed, "consolidation_with_cash consolidation-1 0");
        assertMoney(2.0, target.getQuantity());
        assertMoney(2000.00, target.getPrice());
        assertEquals(JAN_1, target.getTransactionDate());
        assertMoney(0.0, lotNamed(replayed, "buy-a").getQuantity());
    }

    @Test
    void replay_whenASegregatedPortfolioSplitsALot_splitsByCostShare() {
        // Given — 100 units at ₹10 with ₹20 charges, 90 % to the main scheme and 10 % to the side pocket (W-540i1)
        TransactionEntity buy = stock(trade("buy-a", TransactionType.BUY, 100, 10, JAN_1, TradeSegment.DELIVERY), "SCHEME");
        buy.setAssetType(AssetType.MUTUAL_FUND);
        CorporateActionEntity segregated = conversion("segregated-1", CorporateActionType.SEGREGATED_PORTFOLIO, "SCHEME");
        HoldingEntries entries = new HoldingEntries(List.of(buy), Map.of("buy-a", charge("buy-a", "BROKERAGE", 20.00)),
                List.of(new ReplayedAction(segregated, List.of(),
                        List.of(instrumentLeg("MAINSCHEME", "1:1", "90"), instrumentLeg("SIDEPOCKET", "1:1", "10")))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — each leg holds the same 100 units; the cost and charges split 90:10 by the price, the acquisition date kept
        AssetEntity main = lotNamed(replayed, "segregated_portfolio segregated-1 0");
        AssetEntity pocket = lotNamed(replayed, "segregated_portfolio segregated-1 1");
        assertEquals("MAINSCHEME", main.getStockCode());
        assertMoney(100.0, main.getQuantity());
        assertMoney(9.0, main.getPrice());
        assertMoney(18.00, main.getBrokerCharges());
        assertEquals("SIDEPOCKET", pocket.getStockCode());
        assertMoney(100.0, pocket.getQuantity());
        assertMoney(1.0, pocket.getPrice());
        assertMoney(2.00, pocket.getBrokerCharges());
        assertMoney(1000.00, main.getQuantity() * main.getPrice() + pocket.getQuantity() * pocket.getPrice());
        assertEquals(JAN_1, pocket.getTransactionDate());
        assertEquals(List.of("buy-a", "buy-a"),
                replayed.conversionCredits().stream().map(ReplayedHolding.ConversionCredit::sourceLotId).toList());
        assertMoney(0.0, lotNamed(replayed, "buy-a").getQuantity());
    }

    @Test
    void replay_whenTenLotsOfOneMergeTenForOne_givesOneShareAtTheCombinedPrice() {
        // Given — ten lots of 1 @ ₹100 merge ten old for one new: the running total earns one share, not zero (W-573)
        List<TransactionEntity> buys = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            buys.add(stock(trade("buy-" + i, TransactionType.BUY, 1, 100, JAN_1, TradeSegment.DELIVERY), "OLDCO"));
        }
        CorporateActionEntity merger = conversion("merger-1", CorporateActionType.MERGER, "OLDCO");
        HoldingEntries entries = new HoldingEntries(buys, Map.of(),
                List.of(new ReplayedAction(merger, List.of(), List.of(instrumentLeg("NEWCO", "1:10", "100")))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — floor(10 × 1/10) = 1 share at 100 × 10/1 = ₹1,000
        AssetEntity target = lotNamed(replayed, "merger merger-1 0");
        assertMoney(1.0, target.getQuantity());
        assertMoney(1000.00, target.getPrice());
        assertEquals(1, replayed.conversionCredits().size());
    }

    @Test
    void replay_whenMergedSharesAreMadeOfSeveralLotsParts_keepsTheWholeCost() {
        // Given — 4 at ₹100, 1 at ₹80 and 4 at ₹120 = ₹960, one new for every three held (W-540q5)
        List<TransactionEntity> buys = List.of(
                stock(trade("buy-a", TransactionType.BUY, 4, 100, JAN_1, TradeSegment.DELIVERY), "OLDCO"),
                stock(trade("buy-b", TransactionType.BUY, 1, 80, JAN_1, TradeSegment.DELIVERY), "OLDCO"),
                stock(trade("buy-c", TransactionType.BUY, 4, 120, JAN_15, TradeSegment.DELIVERY), "OLDCO"));
        CorporateActionEntity merger = conversion("merger-1", CorporateActionType.MERGER, "OLDCO");
        HoldingEntries entries = new HoldingEntries(buys, Map.of(),
                List.of(new ReplayedAction(merger, List.of(), List.of(instrumentLeg("NEWCO", "1:3", "100")))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — 1 at ₹300, then 2 for 100 + 80 + 480 = ₹660, ₹330 each: 300 + 660 = ₹960
        assertMoney(300.00, lotNamed(replayed, "merger merger-1 0").getPrice());
        assertMoney(330.00, lotNamed(replayed, "merger merger-1 1").getPrice());
        assertMoney(2.0, lotNamed(replayed, "merger merger-1 1").getQuantity());
    }

    @Test
    void replay_whenTwoLotsOfFiveMergeTwoForOne_givesFiveShares() {
        // Given — two lots of 5 @ ₹100 merge two old for one new: rounding on the running total earns 2 + 3, not 2 + 2 (W-573)
        TransactionEntity first = stock(trade("buy-a", TransactionType.BUY, 5, 100, JAN_1, TradeSegment.DELIVERY), "OLDCO");
        TransactionEntity second = stock(trade("buy-b", TransactionType.BUY, 5, 100, JAN_15, TradeSegment.DELIVERY), "OLDCO");
        CorporateActionEntity merger = conversion("merger-1", CorporateActionType.MERGER, "OLDCO");
        HoldingEntries entries = new HoldingEntries(List.of(first, second), Map.of(),
                List.of(new ReplayedAction(merger, List.of(), List.of(instrumentLeg("NEWCO", "1:2", "100")))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — floor(5 × 1/2) = 2, floor(10 × 1/2) − 2 = 3; 5 shares in all
        assertEquals(List.of(2.0, 3.0),
                replayed.conversionCredits().stream().map(ReplayedHolding.ConversionCredit::quantity).toList());
        assertMoney(5.0, replayed.lots().stream().filter(lot -> "NEWCO".equals(lot.getStockCode()))
                .mapToDouble(AssetEntity::getQuantity).sum());
    }

    @Test
    void replay_whenASoldLotConverts_carriesOnlyTheRemainingChargesAndBreakup() {
        // Given — buy 100 @ ₹10 with ₹100 BROKERAGE, sell 50, merge 1:1, sell 50 (W-573)
        TransactionEntity buy = stock(trade("buy-a", TransactionType.BUY, 100, 10, JAN_1, TradeSegment.DELIVERY), "OLDCO");
        TransactionEntity firstSale = stock(trade("sell-1", TransactionType.SELL, 50, 20, JAN_15, TradeSegment.DELIVERY), "OLDCO");
        TransactionEntity secondSale = stock(trade("sell-2", TransactionType.SELL, 50, 20, FEB_2, TradeSegment.DELIVERY), "NEWCO");
        CorporateActionEntity merger = conversion("merger-1", CorporateActionType.MERGER, "OLDCO");
        HoldingEntries entries = new HoldingEntries(List.of(buy, firstSale, secondSale),
                Map.of("buy-a", charge("buy-a", "BROKERAGE", 100.00)),
                List.of(new ReplayedAction(merger, List.of(), List.of(instrumentLeg("NEWCO", "1:1", "100")))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — the first sale deducts ₹50; the converted lot carries the remaining ₹50 and its code; the second deducts ₹50
        assertRow(replayed.rowsBySale().get("sell-1").getFirst(), 50, 50.00, 0.00, 550.00, 1000.00, 450.00);
        AssetEntity target = lotNamed(replayed, "merger merger-1 0");
        assertMoney(50.00, target.getBrokerCharges());
        assertMoney(50.00, target.getBuyChargeBreakup().get("BROKERAGE"));
        List<TradeOutcomeContext> second = replayed.rowsBySale().get("sell-2");
        assertEquals(1, second.size());
        assertRow(second.getFirst(), 50, 50.00, 0.00, 550.00, 1000.00, 450.00);
        assertMoney(50.00, second.getFirst().getBuyChargeBreakup().get("BROKERAGE"));
    }

    @Test
    void replay_whenTenOneUnitLotsWithChargesMergeTenForOne_keepsAllTenRupeesOfCharges() {
        // Given — ten lots of 1 @ ₹100, each with ₹1 BROKERAGE, ten old for one new (W-573 review)
        List<TransactionEntity> buys = new ArrayList<>();
        Map<String, UserChargeEntity> charges = new LinkedHashMap<>();
        for (int i = 0; i < 10; i++) {
            String id = "buy-" + i;
            buys.add(stock(trade(id, TransactionType.BUY, 1, 100, JAN_1, TradeSegment.DELIVERY), "OLDCO"));
            charges.put(id, charge(id, "BROKERAGE", 1.00));
        }
        CorporateActionEntity merger = conversion("merger-1", CorporateActionType.MERGER, "OLDCO");
        HoldingEntries entries = new HoldingEntries(buys, charges,
                List.of(new ReplayedAction(merger, List.of(), List.of(instrumentLeg("NEWCO", "1:10", "100")))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — the nine lots earning no whole share carry their charges to the tenth's one share: ₹10 in all
        AssetEntity target = lotNamed(replayed, "merger merger-1 0");
        assertMoney(1.0, target.getQuantity());
        assertMoney(1000.00, target.getPrice());
        assertMoney(10.00, target.getBrokerCharges());
        assertMoney(10.00, target.getBuyChargeBreakup().get("BROKERAGE"));
    }

    @Test
    void replay_whenTheOnlyLotAfterTheAllotmentEarnsNoShare_dropsItsCharges() {
        // Given — lots of 10 @ ₹100 with ₹10 and 1 @ ₹100 with ₹1, ten old for one new: the second earns no whole share
        TransactionEntity big = stock(trade("buy-a", TransactionType.BUY, 10, 100, JAN_1, TradeSegment.DELIVERY), "OLDCO");
        TransactionEntity small = stock(trade("buy-b", TransactionType.BUY, 1, 100, JAN_15, TradeSegment.DELIVERY), "OLDCO");
        CorporateActionEntity merger = conversion("merger-1", CorporateActionType.MERGER, "OLDCO");
        HoldingEntries entries = new HoldingEntries(List.of(big, small),
                Map.of("buy-a", charge("buy-a", "BROKERAGE", 10.00), "buy-b", charge("buy-b", "BROKERAGE", 1.00)),
                List.of(new ReplayedAction(merger, List.of(), List.of(instrumentLeg("NEWCO", "1:10", "100")))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — the one share keeps the ₹10 of the lot that earned it; the trailing ₹1 is not carried
        AssetEntity target = lotNamed(replayed, "merger merger-1 0");
        assertMoney(1.0, target.getQuantity());
        assertMoney(10.00, target.getBrokerCharges());
        assertMoney(10.00, target.getBuyChargeBreakup().get("BROKERAGE"));
    }

    @Test
    void replay_whenAConversionLegNamesTargetIsin_keepsItOnTheLotOverTheStoredCreditsIsin() {
        // Given — a 1:1 merger into NEWCO whose leg states INE000000001, the stored credit carrying the registry's INE000000002
        TransactionEntity buy = stock(trade("buy-a", TransactionType.BUY, 10, 1000, JAN_1, TradeSegment.DELIVERY), "OLDCO");
        CorporateActionEntity merger = conversion("merger-1", CorporateActionType.MERGER, "OLDCO");
        CorporateActionLegEntity leg = instrumentLeg("NEWCO", "1:1", "100");
        leg.setTargetIsin("INE000000001");
        TransactionEntity credit = stock(allotment("allot-1", 10, FEB_1, merger), "NEWCO");
        credit.setSourceLotId("buy-a");
        credit.setIsin("INE000000002");
        HoldingEntries entries = new HoldingEntries(List.of(buy), Map.of(),
                List.of(new ReplayedAction(merger, List.of(credit), List.of(leg))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        assertEquals("INE000000001", lotNamed(replayed, "allot-1").getIsin());
    }

    @Test
    void replay_whenAMergerWasAlreadyApplied_namesTheTargetLotByItsStoredAllotment() {
        // Given — the target lot's allotment transaction is stored, linked to the source buy (W-540i1)
        TransactionEntity buy = stock(trade("buy-a", TransactionType.BUY, 10, 1000, JAN_1, TradeSegment.DELIVERY), "OLDCO");
        CorporateActionEntity merger = conversion("merger-1", CorporateActionType.MERGER, "OLDCO");
        TransactionEntity allotment = stock(allotment("allot-1", 10, FEB_1, merger), "NEWCO");
        allotment.setSourceLotId("buy-a");
        allotment.setPrice(1000);
        HoldingEntries entries = new HoldingEntries(List.of(buy), Map.of(),
                List.of(new ReplayedAction(merger, List.of(allotment), List.of(instrumentLeg("NEWCO", "1:1", "100")))));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        assertEquals(List.of("buy-a", "allot-1"), replayed.lots().stream().map(AssetEntity::getId).toList());
        assertEquals(Optional.of("allot-1"), replayed.conversionCredits().getFirst().existingTransactionId());
    }

    @Test
    void replay_whenAConversionIsReplayedTwice_makesTheSameLotsAndCredits() {
        // Given
        TransactionEntity buy = stock(trade("buy-a", TransactionType.BUY, 10, 1000, JAN_1, TradeSegment.DELIVERY), "OLDCO");
        CorporateActionEntity merger = conversion("merger-1", CorporateActionType.MERGER, "OLDCO");
        HoldingEntries entries = new HoldingEntries(List.of(buy), Map.of(),
                List.of(new ReplayedAction(merger, List.of(), List.of(instrumentLeg("NEWCO", "1:1", "100")))));

        // When
        ReplayedHolding first = HoldingReplay.replay(entries);
        ReplayedHolding second = HoldingReplay.replay(entries);

        // Then
        assertEquals(first.lots(), second.lots());
        assertEquals(first.conversionCredits(), second.conversionCredits());
    }

    @Test
    void replay_whenRightsSoldBeforeLapse_closesOnlyTheRemainingEntitlement() {
        // Given: 10 parent shares credit 2 entitlements, one sold before the lapse.
        TransactionEntity buy = stock(trade("buy-a", TransactionType.BUY, 10, 100, JAN_1, TradeSegment.DELIVERY), "OLDCO");
        TransactionEntity sale = stock(trade("sell-re", TransactionType.SELL, 1, 10, FEB_2, TradeSegment.DELIVERY), "OLDCO-RE");
        CorporateActionEntity rights = conversion("rights-1", CorporateActionType.RIGHTS_ENTITLEMENT, "OLDCO");
        CorporateActionEntity lapse = conversion("lapse-1", CorporateActionType.RIGHTS_ENTITLEMENT_LAPSE, "OLDCO-RE");
        lapse.setExDate(FEB_3);
        HoldingEntries entries = new HoldingEntries(List.of(buy, sale), Map.of(), List.of(
                new ReplayedAction(rights, List.of(), List.of(instrumentLeg("OLDCO-RE", "1:5", "0"))),
                new ReplayedAction(lapse, List.of())));

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        assertTrue(replayed.refusedSales().isEmpty());
        assertMoney(10, lotNamed(replayed, "buy-a").getQuantity());
        assertMoney(0, lotNamed(replayed, "rights_entitlement rights-1 0").getQuantity());
        assertEquals(1, replayed.rowsBySale().get("sell-re").size());
    }

    @Test
    void replay_whenBonusesFallOnAndAfterTheOpeningDate_appliesOnlyTheLaterBonus() {
        // Given — 10 shares stated on 1 Feb, with 1:1 bonuses on 1 Feb and 2 Feb
        SecurityMovementEntity opening = movement("opening", MovementReasonCode.OPENING_POSITION, 10, 100, FEB_1);
        opening.setAcquisitionDate(JAN_1);
        opening.setAcquisitionMode(AcquisitionMode.PURCHASE);
        CorporateActionEntity onOpeningDate = action("on-opening-date", CorporateActionType.BONUS, "1:1", FEB_1);
        CorporateActionEntity afterOpeningDate = action("after-opening-date", CorporateActionType.BONUS, "1:1", FEB_2);
        afterOpeningDate.setExDate(FEB_2);
        afterOpeningDate.setRecordDate(FEB_2);
        HoldingEntries entries = new HoldingEntries(List.of(), Map.of(),
                List.of(new ReplayedAction(onOpeningDate, List.of()), new ReplayedAction(afterOpeningDate, List.of())),
                List.of(opening), List.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — 10 original shares and 10 from the second bonus
        assertThat(replayed.refusedActions()).isEmpty();
        assertThat(replayed.lots()).hasSize(2);
        AssetEntity lot = lotNamed(replayed, "opening");
        assertThat(lot.getQuantity()).isEqualTo(10.0);
        assertEquals(JAN_1, lot.getTransactionDate());
        assertEquals(FEB_1, lot.getAvailableFrom());
        assertThat(replayed.bonusCredits()).singleElement().satisfies(credit -> {
            assertEquals(FEB_2, credit.creditDate());
            assertThat(credit.quantity()).isEqualTo(10);
        });
    }

    @Test
    void replay_whenASaleFollowsAnOpeningAndALaterBuy_takesTheOpeningWithItsStatedAcquisition() {
        // Given — 10 shares at ₹100 stated on 1 Feb, 10 bought for ₹300 on 2 Feb, and 4 sold for ₹150 on 3 Feb
        SecurityMovementEntity opening = movement("opening", MovementReasonCode.OPENING_POSITION, 10, 100, FEB_1);
        opening.setAcquisitionDate(JAN_1);
        opening.setAcquisitionMode(AcquisitionMode.GIFT);
        TransactionEntity buy = trade("later-buy", TransactionType.BUY, 10, 300, FEB_2, TradeSegment.DELIVERY);
        TransactionEntity sale = trade("sale", TransactionType.SELL, 4, 150, FEB_3, TradeSegment.DELIVERY);
        HoldingEntries entries = new HoldingEntries(List.of(buy, sale), Map.of(), List.of(), List.of(opening), List.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — the opening supplied all 4 shares, gaining 4 × (₹150 − ₹100) = ₹200
        assertThat(replayed.refusedSales()).isEmpty();
        assertThat(replayed.rowsBySale().get("sale")).singleElement().satisfies(row -> {
            assertEquals("opening", row.getSourceBuyLotId());
            assertEquals(JAN_1, row.getBuyDate());
            assertEquals(AcquisitionMode.GIFT, row.getAcquisitionMode());
            assertMoney(200, row.getNetProfit());
        });
        assertThat(lotNamed(replayed, "opening").getQuantity()).isEqualTo(6.0);
        assertThat(lotNamed(replayed, "later-buy").getQuantity()).isEqualTo(10.0);
    }

    @Test
    void replay_whenEsopAllotmentPrecedesCreditAndOwnSharesWereBought_takesTheOwnLot() {
        // Given — ESOP allotted 1 Jan but credited 2 Feb; own shares bought 15 Jan; sale on 1 Feb (W-574)
        SecurityMovementEntity esop = movement("m-esop", MovementReasonCode.ESOP_CREDIT, 10, 1500, FEB_2);
        esop.setAllotmentOrTransferDate(JAN_1);
        TransactionEntity own = trade("buy-own", TransactionType.BUY, 10, 100, JAN_15, TradeSegment.DELIVERY);
        TransactionEntity sale = trade("sell-1", TransactionType.SELL, 4, 150, FEB_1, TradeSegment.DELIVERY);
        HoldingEntries entries = new HoldingEntries(List.of(own, sale), Map.of(), List.of(), List.of(esop), List.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — the sale takes the own lot; the ESOP lot keeps its allotment date and is available only from the credit date
        assertTrue(replayed.refusedSales().isEmpty(), replayed.refusedSales()::toString);
        TradeOutcomeContext row = replayed.rowsBySale().get("sell-1").getFirst();
        assertEquals(JAN_15, row.getBuyDate());
        AssetEntity esopLot = lotNamed(replayed, "m-esop");
        assertEquals(JAN_1, esopLot.getTransactionDate());
        assertEquals(FEB_2, esopLot.getAvailableFrom());
    }

    @Test
    void replay_whenACreditAndASaleFallOnOneDay_takesTheCreditFirstWhateverTheIds() {
        // Given — a credit and a sale on 1 Feb, with the sale's id before and after the movement's (W-574)
        for (String[] ids : List.of(new String[] {"a-sale", "z-credit"}, new String[] {"z-sale", "a-credit"})) {
            SecurityMovementEntity credit = movement(ids[1], MovementReasonCode.IPO_CREDIT, 10, 100, FEB_1);
            TransactionEntity sale = trade(ids[0], TransactionType.SELL, 4, 150, FEB_1, TradeSegment.DELIVERY);
            HoldingEntries entries = new HoldingEntries(List.of(sale), Map.of(), List.of(), List.of(credit), List.of());

            // When
            ReplayedHolding replayed = HoldingReplay.replay(entries);

            // Then — the sale is accepted each time
            assertTrue(replayed.refusedSales().isEmpty(), ids[0] + ": " + replayed.refusedSales());
            assertThat(replayed.rowsBySale()).containsKey(ids[0]);
        }
    }

    @Test
    void replay_whenACreditMovementIsVoided_leavesNoLot() {
        // Given — a voided IPO credit is not replayed (W-574)
        SecurityMovementEntity credit = movement("m-void", MovementReasonCode.IPO_CREDIT, 10, 100, FEB_1);
        credit.setVoided(true);
        HoldingEntries entries = new HoldingEntries(List.of(), Map.of(), List.of(), List.of(credit), List.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then
        assertTrue(replayed.lots().isEmpty());
    }

    @Test
    void replay_whenSalePrecedesAGift_takesItsShareOfTheWholeLot() {
        // Given — 10 with ₹0.09 BROKERAGE, sell 4 on 15 Jan, gift 3 on 1 Feb carrying ₹0.03
        TransactionEntity buy = trade("buy-10", TransactionType.BUY, 10, 100, JAN_1, TradeSegment.DELIVERY);
        TransactionEntity sale = trade("sell-1", TransactionType.SELL, 4, 100, JAN_15, TradeSegment.DELIVERY);
        SecurityMovementEntity debit = movement("m-debit", MovementReasonCode.GIFT, 3, 100, FEB_1);
        debit.setDirection(MovementDirection.DEBIT);
        debit.setCounterpartyHolderId("receiver-1");
        SecurityMovementEntity credit = giftCredit("m-credit", "receiver-1", 3, JAN_1, FEB_1, "buy-10", "m-debit");
        credit.setCharges(0.03);
        credit.setBuyChargeBreakup(new LinkedHashMap<>(Map.of("BROKERAGE", 0.03)));
        HoldingEntries entries = new HoldingEntries(List.of(buy, sale),
                Map.of("buy-10", charge("buy-10", "BROKERAGE", 0.09)), List.of(), List.of(debit, credit), List.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — ₹0.09 × 4/10 = ₹0.04 in total and by code
        assertTrue(replayed.refusedSales().isEmpty());
        TradeOutcomeContext row = replayed.rowsBySale().get("sell-1").getFirst();
        assertMoney("buy charge", 0.04, row.getBuyBrokerCharges());
        assertEquals(Map.of("BROKERAGE", 0.04), row.getBuyChargeBreakup());
    }

    @Test
    void replay_whenASaleTakesEveryUnreservedUnitBeforeAGift_takesNoMoreThanIsUnreserved() {
        // Given — 2 units with ₹0.01, gift 1 carrying ₹0.01, sale of 1 before the gift
        TransactionEntity buy = trade("buy-2", TransactionType.BUY, 2, 100, JAN_1, TradeSegment.DELIVERY);
        TransactionEntity sale = trade("sell-1", TransactionType.SELL, 1, 100, JAN_15, TradeSegment.DELIVERY);
        SecurityMovementEntity debit = movement("m-debit", MovementReasonCode.GIFT, 1, 100, FEB_1);
        debit.setDirection(MovementDirection.DEBIT);
        debit.setCounterpartyHolderId("receiver-1");
        SecurityMovementEntity credit = giftCredit("m-credit", "receiver-1", 1, JAN_1, FEB_1, "buy-2", "m-debit");
        credit.setCharges(0.01);
        credit.setBuyChargeBreakup(new LinkedHashMap<>(Map.of("BROKERAGE", 0.01)));
        HoldingEntries entries = new HoldingEntries(List.of(buy, sale),
                Map.of("buy-2", charge("buy-2", "BROKERAGE", 0.01)), List.of(), List.of(debit, credit), List.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — ₹0.00 and nothing negative
        assertTrue(replayed.refusedSales().isEmpty());
        TradeOutcomeContext row = replayed.rowsBySale().get("sell-1").getFirst();
        assertMoney("buy charge", 0.0, row.getBuyBrokerCharges());
        assertMoney("code", 0.0, row.getBuyChargeBreakup().get("BROKERAGE"));
        assertTrue(lotNamed(replayed, "buy-2").getBrokerCharges() >= 0);
    }

    @Test
    void replay_whenGiftMovesHalfOfALotWithCharges_eachSideTakesItsFifty() {
        // Given — 100 shares with ₹100 BROKERAGE, 50 gifted on 1 Feb, both halves sold on 10 Feb
        TransactionEntity buy = trade("buy-100", TransactionType.BUY, 100, 100, JAN_1, TradeSegment.DELIVERY);
        TransactionEntity giverSale = trade("sell-giver", TransactionType.SELL, 50, 150, FEB_10, TradeSegment.DELIVERY);
        TransactionEntity receiverSale = trade("sell-receiver", TransactionType.SELL, 50, 150, FEB_10, TradeSegment.DELIVERY);
        receiverSale.setAccountHolderId("receiver-1");
        SecurityMovementEntity debit = movement("m-debit", MovementReasonCode.GIFT, 50, 100, FEB_1);
        debit.setDirection(MovementDirection.DEBIT);
        debit.setCounterpartyHolderId("receiver-1");
        SecurityMovementEntity credit = giftCredit("m-credit", "receiver-1", 50, JAN_1, FEB_1, "buy-100", "m-debit");
        credit.setCharges(50);
        credit.setBuyChargeBreakup(new LinkedHashMap<>(Map.of("BROKERAGE", 50.0)));
        HoldingEntries giverEntries = new HoldingEntries(List.of(buy, giverSale),
                Map.of("buy-100", charge("buy-100", "BROKERAGE", 100.00)), List.of(), List.of(debit, credit), List.of());
        HoldingEntries receiverEntries = new HoldingEntries(List.of(receiverSale), Map.of(), List.of(), List.of(credit),
                List.of());

        // When
        ReplayedHolding giver = HoldingReplay.replay(giverEntries);
        ReplayedHolding receiver = HoldingReplay.replay(receiverEntries);

        // Then — ₹50 each, in total and by code
        TradeOutcomeContext giverRow = giver.rowsBySale().get("sell-giver").getFirst();
        assertRow(giverRow, 50, 50.00, 0.00, 5050.00, 7500.00, 2450.00);
        assertEquals(Map.of("BROKERAGE", 50.0), giverRow.getBuyChargeBreakup());
        TradeOutcomeContext receiverRow = receiver.rowsBySale().get("sell-receiver").getFirst();
        assertRow(receiverRow, 50, 50.00, 0.00, 5050.00, 7500.00, 2450.00);
        assertEquals(Map.of("BROKERAGE", 50.0), receiverRow.getBuyChargeBreakup());
        assertEquals(AcquisitionMode.GIFT, receiverRow.getAcquisitionMode());
    }

    @Test
    void replay_whenAGiftDatedBeforeASaleTookTheEarlierLot_debitsTheLotTheGiftNamed() {
        // Given — A 10 @ ₹100 (1 Jan), B 10 @ ₹300 (1 Feb); sale 1 Mar took A, then gift dated 15 Feb names B
        TransactionEntity buyA = trade("buy-a", TransactionType.BUY, 10, 100, JAN_1, TradeSegment.DELIVERY);
        TransactionEntity buyB = trade("buy-b", TransactionType.BUY, 10, 300, FEB_1, TradeSegment.DELIVERY);
        TransactionEntity sale = trade("sell-1", TransactionType.SELL, 10, 150, MAR_1, TradeSegment.DELIVERY);
        SecurityMovementEntity debit = movement("m-debit", MovementReasonCode.GIFT, 10, 300, FEB_15);
        debit.setDirection(MovementDirection.DEBIT);
        debit.setCounterpartyHolderId("receiver-1");
        SecurityMovementEntity credit = giftCredit("m-credit", "receiver-1", 10, FEB_1, FEB_15, "buy-b", "m-debit");
        HoldingEntries entries = new HoldingEntries(List.of(buyA, buyB, sale), Map.of(), List.of(), List.of(debit, credit),
                List.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — B left on 15 Feb and the 1 Mar sale takes A
        assertTrue(replayed.refusedMovedLots().isEmpty());
        TradeOutcomeContext row = replayed.rowsBySale().get("sell-1").getFirst();
        assertEquals("buy-a", row.getSourceBuyLotId());
        assertMoney(100.0, row.getOriginalBuyPrice());
    }

    @Test
    void replay_whenASalePrecedesAGift_giftReservesTheNamedLotAndTheSaleTakesTheOther() {
        // Given — A 10 (1 Jan), B 10 (2 Jan); sale of 10 on 15 Jan, gift of A dated 1 Feb
        TransactionEntity buyA = trade("buy-a", TransactionType.BUY, 10, 100, JAN_1, TradeSegment.DELIVERY);
        TransactionEntity buyB = trade("buy-b", TransactionType.BUY, 10, 300, LocalDate.of(2024, 1, 2),
                TradeSegment.DELIVERY);
        TransactionEntity sale = trade("sell-1", TransactionType.SELL, 10, 150, JAN_15, TradeSegment.DELIVERY);
        SecurityMovementEntity debit = movement("m-debit", MovementReasonCode.GIFT, 10, 100, FEB_1);
        debit.setDirection(MovementDirection.DEBIT);
        debit.setCounterpartyHolderId("receiver-1");
        SecurityMovementEntity credit = giftCredit("m-credit", "receiver-1", 10, JAN_1, FEB_1, "buy-a", "m-debit");
        HoldingEntries entries = new HoldingEntries(List.of(buyA, buyB, sale), Map.of(), List.of(), List.of(debit, credit),
                List.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — the sale takes B and the gift debits A
        assertTrue(replayed.refusedMovedLots().isEmpty());
        assertEquals("buy-b", replayed.rowsBySale().get("sell-1").getFirst().getSourceBuyLotId());
        assertMoney(0.0, lotNamed(replayed, "buy-a").getQuantity());
    }

    private static SecurityMovementEntity giftCredit(String id, String receiverHolderId, double quantity,
                                                     LocalDate previousOwnerDate, LocalDate movementDate,
                                                     String sourceLotId, String debitId) {
        SecurityMovementEntity credit = movement(id, MovementReasonCode.GIFT, quantity, 100, movementDate);
        credit.setAccountHolderId(receiverHolderId);
        credit.setCounterpartyHolderId("holder-1");
        credit.setPreviousOwnerAcquisitionDate(previousOwnerDate);
        credit.setCharges(0.0);
        credit.setCounterpartyLotId(sourceLotId);
        credit.setCounterpartyMovementId(debitId);
        return credit;
    }

    @Test
    void replay_whenADebitGiftExceedsTheGiverHolding_refusesInsteadOfThrowing() {
        // Given — 5 ACME bought, gift debit of 6
        TransactionEntity buy = trade("buy-1", TransactionType.BUY, 5, 100, JAN_1, TradeSegment.DELIVERY);
        SecurityMovementEntity debit = movement("m-gift-debit", MovementReasonCode.GIFT, 6, 100, FEB_1);
        debit.setDirection(MovementDirection.DEBIT);
        debit.setCounterpartyHolderId("receiver-1");
        HoldingEntries entries = new HoldingEntries(List.of(buy), Map.of(), List.of(), List.of(debit), List.of());

        // When
        ReplayedHolding replayed = HoldingReplay.replay(entries);

        // Then — a refusal naming the gift, and the lot is untouched
        assertTrue(replayed.refusedMovedLots().containsKey("m-gift-debit"));
        assertMoney(5.0, lotNamed(replayed, "buy-1").getQuantity());
    }

    @Test
    void replay_whenBondFaceValueReduces_keepsLotOpenAndRecordsAction() {
        // Given
        TransactionEntity buy = stock(trade("buy-bond", TransactionType.BUY, 10, 100, JAN_1, TradeSegment.DELIVERY), "BOND");
        CorporateActionEntity reduction = conversion("bond-1", CorporateActionType.BOND_FACE_VALUE_REDUCTION, "BOND");
        HoldingEntries entries = new HoldingEntries(List.of(buy), Map.of(), List.of(new ReplayedAction(reduction, List.of())));

        // When
        AssetEntity bond = lotNamed(HoldingReplay.replay(entries), "buy-bond");

        // Then
        assertMoney(10, bond.getQuantity());
        assertMoney(100, bond.getPrice());
        assertEquals("bond-1", bond.getCorporateActions().getFirst().getId());
    }

    private static CorporateActionEntity conversion(String id, CorporateActionType type, String sourceCode) {
        CorporateActionEntity action = action(id, type, null, null);
        action.setStockCode(sourceCode);
        return action;
    }

    private static CorporateActionLegEntity instrumentLeg(String stockCode, String ratio, String costSharePercent) {
        CorporateActionLegEntity leg = new CorporateActionLegEntity();
        leg.setKind(CorporateActionLegKind.TO_INSTRUMENT);
        leg.setTargetStockCode(stockCode);
        leg.setTargetStockName(stockCode + " Ltd");
        leg.setRatio(ratio);
        leg.setCostSharePercent(new BigDecimal(costSharePercent));
        return leg;
    }

    private static CorporateActionLegEntity cashLeg(String cashPerUnit) {
        CorporateActionLegEntity leg = new CorporateActionLegEntity();
        leg.setKind(CorporateActionLegKind.CASH_PER_UNIT);
        leg.setCashPerUnit(new BigDecimal(cashPerUnit));
        return leg;
    }

    private static CorporateActionEntity demerger() {
        DemergerDetail detail = new DemergerDetail();
        detail.setDemergerRatio("1:2");
        detail.setDemergerPriceRatio("80:20");
        detail.setMainStockCode("MAIN");
        detail.setMainStockName("Main Co");
        DemergerDetail.DemergerStock demerged = new DemergerDetail.DemergerStock();
        demerged.setStockCode("CHD");
        demerged.setStockName("Child Co");
        detail.setDemergerStocks(List.of(demerged));
        CorporateActionEntity action = action("demerger-1", CorporateActionType.DEMERGER, null, FEB_5);
        action.setStockCode("PAR");
        action.setDemergerDetail(detail);
        return action;
    }

    private static TransactionEntity stock(TransactionEntity trade, String stockCode) {
        trade.setStockCode(stockCode);
        return trade;
    }

    private static AssetEntity lotNamed(ReplayedHolding replayed, String id) {
        return replayed.lots().stream().filter(lot -> id.equals(lot.getId())).findFirst().orElseThrow();
    }

    private static CorporateActionEntity action(String id, CorporateActionType type, String ratio, LocalDate allotted) {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setId(id);
        action.setType(type);
        action.setStockCode("INFY");
        action.setRatio(ratio);
        action.setRecordDate(FEB_1);
        action.setExDate(FEB_1);
        action.setAllotmentDate(allotted);
        return action;
    }

    private static TransactionEntity allotment(String id, double quantity, LocalDate date, CorporateActionEntity action) {
        TransactionEntity allotment = trade(id, TransactionType.BUY, quantity, 0, date, TradeSegment.DELIVERY);
        allotment.setCorporateActionType(action.getType());
        allotment.getCorporateActions().add(action);
        return allotment;
    }

    private static void assertRow(TradeOutcomeContext row, double quantity, double buyCharge, double sellCharge, double buyValue,
                                  double sellValue, double net) {
        assertMoney("quantity", quantity, row.getSellQuantity());
        assertMoney("buy charge", buyCharge, row.getBuyBrokerCharges());
        assertMoney("sell charge", sellCharge, row.getSellBrokerCharges());
        assertMoney("buy value", buyValue, row.getTotalBuyValue());
        assertMoney("sell value", sellValue, row.getTotalSellValue());
        assertMoney("net", net, row.getNetProfit());
    }

    private static TransactionEntity trade(String id, TransactionType side, double quantity, double price, LocalDate date,
                                           TradeSegment segment) {        TransactionEntity trade = new TransactionEntity();
        trade.setId(id);
        trade.setEmail("replay@example.com");
        trade.setStockCode("INFY");
        trade.setBrokerName(BrokerName.ZERODHA);
        trade.setAccountHolderId("holder-1");
        trade.setTransactionType(side);
        trade.setQuantity(quantity);
        trade.setPrice(price);
        trade.setTransactionDate(date);
        trade.setSegment(segment);
        return trade;
    }

    private static SecurityMovementEntity movement(String id, MovementReasonCode reason, double quantity, double unitCost,
                                                   LocalDate date) {
        SecurityMovementEntity movement = new SecurityMovementEntity();
        movement.setId(id);
        movement.setEmail("replay@example.com");
        movement.setStockCode("INFY");
        movement.setBrokerName(BrokerName.ZERODHA);
        movement.setAccountHolderId("holder-1");
        movement.setAssetType(AssetType.EQUITY);
        movement.setDirection(MovementDirection.CREDIT);
        movement.setReasonCode(reason);
        movement.setQuantity(quantity);
        movement.setUnitCost(unitCost);
        movement.setMovementDate(date);
        return movement;
    }

    private static UserChargeEntity charge(String transactionId, String code, double amount) {
        ChargeLine line = new ChargeLine();
        line.setCode(code);
        line.setAmount(amount);
        UserChargeEntity charge = new UserChargeEntity();
        charge.setTransactionId(transactionId);
        charge.setResolution(ChargeResolution.RESOLVED);
        charge.setLines(List.of(line));
        Map<String, Double> byCode = new LinkedHashMap<>();
        byCode.put(code, amount);
        charge.setAmountByCode(byCode);
        charge.setTotalCharges(amount);
        return charge;
    }
}
