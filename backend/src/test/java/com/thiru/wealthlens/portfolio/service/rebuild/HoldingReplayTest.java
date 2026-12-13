package com.thiru.wealthlens.portfolio.service.rebuild;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.brokercharges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.brokercharges.entity.ChargeLine;
import com.thiru.wealthlens.brokercharges.entity.UserChargeEntity;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.model.DemergerDetail;
import com.thiru.wealthlens.portfolio.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Expected figures worked by hand in plans/W-540d1.md (Numbers): each row's buy value is price × quantity plus its share of the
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
    private static final LocalDate MAR_1 = LocalDate.of(2024, 3, 1);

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
        // Given: plans/W-540d1b.md Numbers, row 1 (W-540.md §B5 "Late split", performed in time)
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
        // Given: plans/W-540d1b.md Numbers, row 2: (7 + 4) whole shares × 1 / 2 = 5 bonus shares, allotted 3 Feb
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
        // Given: plans/W-540d1b.md Numbers, row 3: the bonus lot is made on 1 Feb but dated 3 Feb, after the 2 Feb buy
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
        // Given: plans/W-540d1b.md (W-540d1b2) Numbers; PAR becomes MAIN, CHD allotted 5 Feb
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
                replayed.demergerCredits().stream().map(ReplayedHolding.DemergerCredit::sourceLotId).toList());
        assertEquals(List.of(Optional.of("credit-a"), Optional.of("credit-b")),
                replayed.demergerCredits().stream().map(ReplayedHolding.DemergerCredit::existingTransactionId).toList());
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
        ReplayedHolding.DemergerCredit adopted = replayed.demergerCredits().getFirst();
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
        ReplayedHolding.DemergerCredit captured = replayed.demergerCredits().getFirst();
        assertEquals(2, captured.quantity());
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
                                           TradeSegment segment) {
        TransactionEntity trade = new TransactionEntity();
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
