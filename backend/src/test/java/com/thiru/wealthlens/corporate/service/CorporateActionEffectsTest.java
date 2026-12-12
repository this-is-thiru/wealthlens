package com.thiru.wealthlens.corporate.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.corporate.dto.SplitRatio;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Expected figures worked by hand in plans/W-540d1b.md (Numbers), from the lines moved out of {@code CorporateActionService}. */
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
