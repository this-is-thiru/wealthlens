package com.thiru.wealthlens.portfolio.event.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.portfolio.event.dto.SplitRatio;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.portfolio.event.entity.model.DemergerDetail;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Expected figures worked by hand in plans/W-540d1b.md (tag docs-history-m6) (both Numbers tables), from the lines moved out of {@code CorporateActionService}. */
class CorporateActionEffectsTest {

    private static final LocalDate ALLOTTED = LocalDate.of(2024, 2, 3);

    @Test
    void split_whenTwoToOne_doublesTheSharesAndHalvesThePrice() {
        // Given
        AssetEntity lot = lot(10, 1000, 10.00);
        CorporateActionEntity split = action(CorporateActionType.STOCK_SPLIT, "2:1");

        // When
        CorporateActionEffects.split(split, SplitRatio.parse("2:1"), List.of(lot));

        // Then: 10 × 2 / 1 = 20 at 1,000 × 1 / 2 = ₹500; the charge stays ₹10.00
        assertMoney(20.0, lot.getQuantity());
        assertMoney(500.00, lot.getPrice());
        assertMoney(10.00, lot.getBrokerCharges());
        assertEquals(1, lot.getCorporateActions().size());
    }

    @Test
    void bonusQuantity_whenALotHoldsAFraction_countsOnlyItsWholeShares() {
        // Given: 7 and 4.5 held, 1 new for every 2
        List<AssetEntity> lots = List.of(lot(7, 300, 0), lot(4.5, 300, 0));

        // When
        int bonus = CorporateActionEffects.bonusQuantity(action(CorporateActionType.BONUS, "1:2"), lots);

        // Then: (7 + 4) × 1 / 2 = 5 in whole shares, not 11.5 / 2 = 5.75
        assertEquals(5, bonus);
    }

    @Test
    void bonusLot_whenCopiedFromAChargedLot_keepsOnlyTheAllotment() {
        // Given
        AssetEntity first = lot(7, 300, 12.00);
        first.setAllocatedBuyCharges(4.00);
        first.getSellTransactionIds().add("sell-1");

        // When
        AssetEntity bonusLot = CorporateActionEffects.bonusLot(first, action(CorporateActionType.BONUS, "1:2"), 5, "INE000000001",
                new ArrayList<>(List.of("allot-1")));

        // Then
        assertMoney(5.0, bonusLot.getQuantity());
        assertMoney(0.00, bonusLot.getPrice());
        assertMoney(0.00, bonusLot.getBrokerCharges());
        assertMoney(0.00, bonusLot.getAllocatedBuyCharges());
        assertEquals(ALLOTTED, bonusLot.getTransactionDate());
        assertEquals(TradeSegment.DELIVERY, bonusLot.getSegment());
        assertEquals(List.of("allot-1"), bonusLot.getBuyTransactionIds());
        assertEquals(CorporateActionType.BONUS, bonusLot.getCorporateActionType());
        assertTrue(bonusLot.getSellTransactionIds().isEmpty());
        assertEquals("INE000000001", bonusLot.getIsin());
    }

    @Test
    void demerge_whenTwoLotsOfOneHolder_allotsWholeSharesAndReprices() {
        // Given: plans/W-540d1b.md (tag docs-history-m6) (W-540d1b2) Numbers: 6 at ₹1,000 and 5 at ₹1,200; 1 new for every 2 held, cost 80:20
        AssetEntity first = lot(6, 1000, 0);
        first.setId("lot-a");
        AssetEntity second = lot(5, 1200, 0);
        second.setId("lot-b");
        second.setTransactionDate(LocalDate.of(2024, 1, 15));
        List<String> splits = new ArrayList<>();

        // When
        List<CorporateActionEffects.ConvertedLot> children = CorporateActionEffects.demerge(demerger(), List.of(first, second),
                (parent, child, percentage) -> splits.add(parent.getId() + " " + percentage));

        // Then: floor(6 × 1/2) = 3, floor(11 × 1/2) − 3 = 2; children at 1,000 × 20/100 × 2/1 = ₹400 and ₹480; parents ₹800, ₹960
        assertEquals(List.of(3.0, 2.0), children.stream().map(child -> child.lot().getQuantity()).toList());
        assertMoney(400.00, children.get(0).lot().getPrice());
        assertMoney(480.00, children.get(1).lot().getPrice());
        assertEquals("CHD", children.get(0).lot().getStockCode());
        assertEquals(LocalDate.of(2024, 1, 15), children.get(1).lot().getTransactionDate());
        assertEquals(List.of("lot-a", "lot-b"), children.stream().map(CorporateActionEffects.ConvertedLot::sourceLotId).toList());
        assertMoney(800.00, first.getPrice());
        assertMoney(960.00, second.getPrice());
        assertEquals("MAIN", first.getStockCode());
        assertEquals(List.of("lot-a 20.0", "lot-b 20.0"), splits);
    }

    @Test
    void demerge_whenTwoLotsOfThree_floorsPerHolderAndNamesEachParent() {
        // Given: two lots of 3 for one holder, 1 new for every 2 held
        AssetEntity first = lot(3, 1000, 0);
        first.setId("lot-a");
        AssetEntity second = lot(3, 1200, 0);
        second.setId("lot-b");
        second.setTransactionDate(LocalDate.of(2024, 1, 15));

        // When
        List<CorporateActionEffects.ConvertedLot> children = CorporateActionEffects.demerge(demerger(), List.of(first, second),
                (parent, child, percentage) -> {
                });

        // Then: floor(3 × 1/2) = 1, floor(6 × 1/2) − 1 = 2, each naming the parent lot it came from
        assertEquals(List.of(1.0, 2.0), children.stream().map(child -> child.lot().getQuantity()).toList());
        assertEquals(List.of("lot-a", "lot-b"), children.stream().map(CorporateActionEffects.ConvertedLot::sourceLotId).toList());
    }

    @Test
    void demerge_whenSharesAreMadeOfSeveralLotsParts_keepsTheWholeCost() {
        // Given: 4 at ₹300, 1 at ₹240, 4 at ₹360 = ₹2,880; 1 new for every 3 held, cost 90:10
        AssetEntity first = lotOn(1, 4, 300);
        AssetEntity second = lotOn(2, 1, 240);
        AssetEntity third = lotOn(3, 4, 360);

        // When
        List<CorporateActionEffects.ConvertedLot> children = CorporateActionEffects.demerge(demerger("1:3", "90:10"),
                List.of(first, second, third), (parent, child, percentage) -> {
                });

        // Then: a new share costs 300 × 10% × 3 = ₹90, ₹72 and ₹108 by lot. The first lot's 1⅓ gives 1 at ₹90 and leaves ⅓ (₹30);
        // the second adds ⅓ (₹24); the third's 1⅓ (₹144) completes 2 for 30 + 24 + 144 = ₹198, ₹99 each.
        // 90 + 198 = ₹288 = 10% of ₹2,880
        assertEquals(List.of(1.0, 2.0), children.stream().map(child -> child.lot().getQuantity()).toList());
        assertMoney(90.00, children.get(0).lot().getPrice());
        assertMoney(99.00, children.get(1).lot().getPrice());
        assertMoney(270.00, first.getPrice());
        assertMoney(216.00, second.getPrice());
        assertMoney(324.00, third.getPrice());
    }

    @Test
    void demerge_whenALastPartShareIsLeft_leavesItsCostOutOfTheNewShares() {
        // Given: 4 at ₹300, 1 at ₹240, 3 at ₹360; 1 new for every 3 held, cost 90:10: 8 ÷ 3 = 2 whole shares and ⅔ left
        List<AssetEntity> lots = List.of(lotOn(1, 4, 300), lotOn(2, 1, 240), lotOn(3, 3, 360));

        // When
        List<CorporateActionEffects.ConvertedLot> children = CorporateActionEffects.demerge(demerger("1:3", "90:10"), lots,
                (parent, child, percentage) -> {
                });

        // Then: the second share is ⅓ of the first lot (₹30), ⅓ of the second (₹24) and ⅓ of the third (₹36) = ₹90;
        // the third lot's other ⅔ (₹72) is no whole share
        assertEquals(List.of(1.0, 1.0), children.stream().map(child -> child.lot().getQuantity()).toList());
        assertMoney(90.00, children.get(0).lot().getPrice());
        assertMoney(90.00, children.get(1).lot().getPrice());
    }

    @Test
    void demerge_whenALotEarnsNoWholeShare_repricesItWithoutAChild() {
        // Given: 1 held, 1 new for every 2: floor(1 × 1/2) = 0
        AssetEntity only = lot(1, 1000, 0);

        // When
        List<CorporateActionEffects.ConvertedLot> children = CorporateActionEffects.demerge(demerger(), List.of(only), (parent, child, percentage) -> {
        });

        // Then
        assertTrue(children.isEmpty());
        assertMoney(800.00, only.getPrice());
    }

    @Test
    void convert_whenCallHasNoConversion_addsCallToUnitCost() {
        // Given
        AssetEntity holding = lot(10, 20, 0);
        CorporateActionLegEntity call = new CorporateActionLegEntity();
        call.setKind(CorporateActionLegKind.CALL);
        call.setCallAmount(new BigDecimal("5"));

        // When
        List<CorporateActionEffects.ConvertedLot> converted = convert(
                action(CorporateActionType.PARTLY_PAID_CALL, null), List.of(holding), List.of(call));

        // Then: 10 units at 20 plus 5 per unit cost 250 in total.
        assertTrue(converted.isEmpty());
        assertMoney(25, holding.getPrice());
        assertMoney(10, holding.getQuantity());
    }

    @Test
    void convert_whenRightsEntitlementIssued_keepsParentAndCreditsWholeUnitsAtZeroCost() {
        // Given: two source lots have 2 and 3 units; one entitlement is issued for every 5 units.
        AssetEntity first = lot(2, 20, 0);
        AssetEntity second = lot(3, 20, 0);
        CorporateActionLegEntity target = new CorporateActionLegEntity();
        target.setKind(CorporateActionLegKind.TO_INSTRUMENT);
        target.setTargetStockCode("INFY-RE");
        target.setRatio("1:5");
        CorporateActionEntity rights = action(CorporateActionType.RIGHTS_ENTITLEMENT, null);
        rights.setExDate(ALLOTTED);

        // When
        List<CorporateActionEffects.ConvertedLot> credits = convert(rights, List.of(first, second), List.of(target));

        // Then
        assertEquals(1, credits.size());
        assertMoney(1, credits.getFirst().lot().getQuantity());
        assertMoney(0, credits.getFirst().lot().getPrice());
        assertMoney(2, first.getQuantity());
        assertMoney(3, second.getQuantity());
    }

    @Test
    void convert_whenTwoLotsOfFiveMergeTwoForOne_roundsWholeUnitsOnTheRunningTotal() {
        // Given: two lots of 5 @ ₹100, two old for one new (W-573)
        AssetEntity first = lot(5, 100, 0);
        first.setId("lot-a");
        AssetEntity second = lot(5, 100, 0);
        second.setId("lot-b");
        second.setTransactionDate(LocalDate.of(2024, 1, 15));
        CorporateActionEntity merger = action(CorporateActionType.MERGER, null);
        CorporateActionLegEntity target = new CorporateActionLegEntity();
        target.setKind(CorporateActionLegKind.TO_INSTRUMENT);
        target.setTargetStockCode("NEWCO");
        target.setRatio("1:2");
        target.setCostSharePercent(new BigDecimal("100"));

        // When
        List<CorporateActionEffects.ConvertedLot> converted = convert(merger, List.of(first, second),
                List.of(target));

        // Then: floor(5 × 1/2) = 2, floor(10 × 1/2) − 2 = 3, so 5 shares in all, not 4
        assertEquals(List.of(2.0, 3.0), converted.stream().map(child -> child.lot().getQuantity()).toList());
        assertMoney(5.0, converted.stream().mapToDouble(child -> child.lot().getQuantity()).sum());
    }

    @Test
    void convert_whenSharesAreMadeOfSeveralLotsParts_keepsTheWholeCost() {
        // Given: 4 at ₹100, 1 at ₹80, 4 at ₹120 = ₹960; 1 new for every 3 held (W-540q5)
        List<AssetEntity> lots = List.of(lotOn(1, 4, 100), lotOn(2, 1, 80), lotOn(3, 4, 120));

        // When
        List<CorporateActionEffects.ConvertedLot> converted = convert(action(CorporateActionType.MERGER, null), lots,
                List.of(targetLeg("1:3")));

        // Then: a new share costs ₹300, ₹240 and ₹360 by lot. The first lot's 1⅓ gives 1 at ₹300 and leaves ⅓ (₹100);
        // the second adds ⅓ (₹80); the third's 1⅓ (₹480) completes 2 for 100 + 80 + 480 = ₹660, ₹330 each. 300 + 660 = ₹960
        assertEquals(List.of(1.0, 2.0), converted.stream().map(child -> child.lot().getQuantity()).toList());
        assertMoney(300.00, converted.get(0).lot().getPrice());
        assertMoney(330.00, converted.get(1).lot().getPrice());
    }

    @Test
    void convert_whenALastPartShareIsLeft_leavesItsCostOutOfTheNewShares() {
        // Given: 4 at ₹100, 1 at ₹80, 3 at ₹120; 1 new for every 3 held: 8 ÷ 3 = 2 whole shares and ⅔ left
        List<AssetEntity> lots = List.of(lotOn(1, 4, 100), lotOn(2, 1, 80), lotOn(3, 3, 120));

        // When
        List<CorporateActionEffects.ConvertedLot> converted = convert(action(CorporateActionType.MERGER, null), lots,
                List.of(targetLeg("1:3")));

        // Then: the second share is ⅓ of each lot: 100 + 80 + 120 = ₹300; the third lot's other ⅔ (₹240) is no whole share
        assertEquals(List.of(1.0, 1.0), converted.stream().map(child -> child.lot().getQuantity()).toList());
        assertMoney(300.00, converted.get(0).lot().getPrice());
        assertMoney(300.00, converted.get(1).lot().getPrice());
    }

    @Test
    void convert_whenAPartsCostIsUnknown_marksOnlyTheShareHoldingIt() {
        // Given: the second of three lots has no known cost; a fourth lot starts on a whole share (4 + 1 + 4 = 9)
        List<AssetEntity> lots = lotsWithAnUnknownSecond();

        // When
        List<CorporateActionEffects.ConvertedLot> converted = convert(action(CorporateActionType.MERGER, null), lots,
                List.of(targetLeg("1:3")));

        // Then
        assertEquals(List.of(CostEvidence.COMPLETE, CostEvidence.UNKNOWN_COST, CostEvidence.COMPLETE),
                converted.stream().map(child -> child.lot().getCostEvidence()).toList());
    }

    @Test
    void demerge_whenAPartsCostIsUnknown_marksOnlyTheShareHoldingIt() {
        // Given: as for a merger
        List<AssetEntity> lots = lotsWithAnUnknownSecond();

        // When
        List<CorporateActionEffects.ConvertedLot> children = CorporateActionEffects.demerge(demerger("1:3", "90:10"), lots,
                (parent, child, percentage) -> {
                });

        // Then
        assertEquals(List.of(CostEvidence.COMPLETE, CostEvidence.UNKNOWN_COST, CostEvidence.COMPLETE),
                children.stream().map(child -> child.lot().getCostEvidence()).toList());
    }

    @Test
    void convert_whenSegregatedPortfolioSplitsALot_keepsTheUnitsAndSplitsThePriceByCostShare() {
        // Given: 100 units at ₹10, 90 % to the main scheme and 10 % to the side pocket (W-573)
        AssetEntity source = lot(100, 10, 0);
        CorporateActionEntity segregated = action(CorporateActionType.SEGREGATED_PORTFOLIO, null);
        CorporateActionLegEntity main = new CorporateActionLegEntity();
        main.setKind(CorporateActionLegKind.TO_INSTRUMENT);
        main.setTargetStockCode("MAINSCHEME");
        main.setRatio("1:1");
        main.setCostSharePercent(new BigDecimal("90"));
        CorporateActionLegEntity pocket = new CorporateActionLegEntity();
        pocket.setKind(CorporateActionLegKind.TO_INSTRUMENT);
        pocket.setTargetStockCode("SIDEPOCKET");
        pocket.setRatio("1:1");
        pocket.setCostSharePercent(new BigDecimal("10"));

        // When
        List<CorporateActionEffects.ConvertedLot> converted = convert(segregated, List.of(source),
                List.of(main, pocket));

        // Then: each leg keeps 100 units; the price splits 90:10 to ₹9 and ₹1, so 900 + 100 = ₹1,000
        assertEquals(List.of(100.0, 100.0), converted.stream().map(child -> child.lot().getQuantity()).toList());
        assertEquals(List.of("MAINSCHEME", "SIDEPOCKET"),
                converted.stream().map(child -> child.lot().getStockCode()).toList());
        assertMoney(9.0, converted.get(0).lot().getPrice());
        assertMoney(1.0, converted.get(1).lot().getPrice());
        assertMoney(1000.0, converted.get(0).lot().getQuantity() * converted.get(0).lot().getPrice()
                + converted.get(1).lot().getQuantity() * converted.get(1).lot().getPrice());
        assertMoney(0.0, source.getQuantity());
    }

    @Test
    void convert_whenFinalCallConvertsLot_carriesBothPaymentsToTarget() {
        // Given
        AssetEntity holding = lot(10, 20, 0);
        CorporateActionLegEntity call = new CorporateActionLegEntity();
        call.setKind(CorporateActionLegKind.CALL);
        call.setCallAmount(new BigDecimal("5"));
        CorporateActionLegEntity target = new CorporateActionLegEntity();
        target.setKind(CorporateActionLegKind.TO_INSTRUMENT);
        target.setTargetStockCode("INFY-FULL");
        target.setRatio("1:1");

        // When
        List<CorporateActionEffects.ConvertedLot> converted = convert(
                action(CorporateActionType.PARTLY_PAID_CALL, null), List.of(holding), List.of(call, target));

        // Then: 10 units at 25 carry the original acquisition date.
        assertEquals(1, converted.size());
        assertMoney(25, converted.getFirst().lot().getPrice());
        assertMoney(10, converted.getFirst().lot().getQuantity());
        assertEquals(holding.getTransactionDate(), converted.getFirst().lot().getTransactionDate());
        assertMoney(0, holding.getQuantity());
    }

    @Test
    void corporateActions_whenSourceHasUnknownCostAndBound_apportionmentInheritsAndBonusIsComplete() {
        // Given — W-586c C4: demerger and merger apportion cost so inherit evidence & bound; bonus is COMPLETE & EXACT
        AssetEntity demergeParent = lot(10, 0, 0);
        demergeParent.setCostEvidence(CostEvidence.UNKNOWN_COST);
        demergeParent.setAcquisitionDateBound(AcquisitionDateBound.ON_OR_BEFORE);

        AssetEntity mergeSource = lot(10, 0, 0);
        mergeSource.setCostEvidence(CostEvidence.UNKNOWN_COST);
        mergeSource.setAcquisitionDateBound(AcquisitionDateBound.ON_OR_BEFORE);
        CorporateActionLegEntity leg = new CorporateActionLegEntity();
        leg.setKind(CorporateActionLegKind.TO_INSTRUMENT);
        leg.setTargetStockCode("NEWCO");
        leg.setRatio("1:1");

        AssetEntity bonusParent = lot(10, 0, 0);
        bonusParent.setCostEvidence(CostEvidence.UNKNOWN_COST);
        bonusParent.setAcquisitionDateBound(AcquisitionDateBound.ON_OR_BEFORE);

        // When
        AssetEntity demergedChild = CorporateActionEffects.demerge(demerger(), List.of(demergeParent),
                (source, target, sharePercent) -> { }).getFirst().lot();
        AssetEntity mergedTarget = convert(action(CorporateActionType.MERGER, null), List.of(mergeSource), List.of(leg))
                .getFirst().lot();
        AssetEntity bonus = CorporateActionEffects.bonusLot(bonusParent, action(CorporateActionType.BONUS, "1:1"),
                10, "INE009A01021", List.of("bonus-1"));

        // Then
        assertEquals(CostEvidence.UNKNOWN_COST, demergedChild.getCostEvidence());
        assertEquals(AcquisitionDateBound.ON_OR_BEFORE, demergedChild.getAcquisitionDateBound());
        assertEquals(CostEvidence.UNKNOWN_COST, mergedTarget.getCostEvidence());
        assertEquals(AcquisitionDateBound.ON_OR_BEFORE, mergedTarget.getAcquisitionDateBound());
        assertEquals(CostEvidence.COMPLETE, bonus.getCostEvidence());
        assertEquals(AcquisitionDateBound.EXACT, bonus.getAcquisitionDateBound());
    }

    private static List<CorporateActionEffects.ConvertedLot> convert(CorporateActionEntity action, List<AssetEntity> lots,
                                                                     List<CorporateActionLegEntity> legs) {
        return CorporateActionEffects.convert(action, lots, legs, (source, target, sharePercent) -> {
        });
    }

    private static List<AssetEntity> lotsWithAnUnknownSecond() {
        AssetEntity unknown = lotOn(2, 1, 0);
        unknown.setCostEvidence(CostEvidence.UNKNOWN_COST);
        return List.of(lotOn(1, 4, 100), unknown, lotOn(3, 4, 120), lotOn(4, 3, 90));
    }

    private static CorporateActionLegEntity targetLeg(String ratio) {
        CorporateActionLegEntity leg = new CorporateActionLegEntity();
        leg.setKind(CorporateActionLegKind.TO_INSTRUMENT);
        leg.setTargetStockCode("NEWCO");
        leg.setRatio(ratio);
        return leg;
    }

    private static AssetEntity lotOn(int januaryDay, double quantity, double price) {
        AssetEntity lot = lot(quantity, price, 0);
        lot.setId("lot-" + januaryDay);
        lot.setTransactionDate(LocalDate.of(2024, 1, januaryDay));
        return lot;
    }

    private static CorporateActionEntity demerger() {
        return demerger("1:2", "80:20");
    }

    private static CorporateActionEntity demerger(String ratio, String priceRatio) {
        DemergerDetail detail = new DemergerDetail();
        detail.setDemergerRatio(ratio);
        detail.setDemergerPriceRatio(priceRatio);
        detail.setMainStockCode("MAIN");
        detail.setMainStockName("Main Co");
        DemergerDetail.DemergerStock demerged = new DemergerDetail.DemergerStock();
        demerged.setStockCode("CHD");
        demerged.setStockName("Child Co");
        detail.setDemergerStocks(List.of(demerged));
        CorporateActionEntity action = action(CorporateActionType.DEMERGER, null);
        action.setDemergerDetail(detail);
        return action;
    }

    private static AssetEntity lot(double quantity, double price, double charges) {
        AssetEntity lot = new AssetEntity();
        lot.setId("lot-" + quantity);
        lot.setStockCode("INFY");
        lot.setQuantity(quantity);
        lot.setPrice(price);
        lot.setBrokerCharges(charges);
        lot.setSegment(TradeSegment.DELIVERY);
        lot.setTransactionDate(LocalDate.of(2024, 1, 1));
        return lot;
    }

    private static CorporateActionEntity action(CorporateActionType type, String ratio) {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setId("action-1");
        action.setType(type);
        action.setStockCode("INFY");
        action.setRatio(ratio);
        action.setRecordDate(LocalDate.of(2024, 2, 1));
        action.setAllotmentDate(ALLOTTED);
        return action;
    }
}
