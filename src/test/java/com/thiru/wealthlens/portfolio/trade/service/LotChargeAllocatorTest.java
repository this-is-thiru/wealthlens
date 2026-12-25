package com.thiru.wealthlens.portfolio.trade.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertCanonical;

import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class LotChargeAllocatorTest {

    private static AssetEntity lot(double quantity, double brokerCharges, double miscCharges) {
        AssetEntity asset = new AssetEntity();
        asset.setQuantity(quantity);
        asset.setBrokerCharges(brokerCharges);
        asset.setMiscCharges(miscCharges);
        return asset;
    }

    @Test
    @DisplayName("selling a lot one unit at a time deducts exactly what was paid, never more")
    void deduct_acrossSuccessiveSells_sumsToWhatWasPaid() {
        // Given -- the B-7/B-8 case: dividing the full charge by the REMAINING quantity each time
        // deducted 3.33, then 5.00, then 10.00 -- Rs.18.33 against Rs.10.00 paid
        AssetEntity asset = lot(3.0, 10.0, 0.0);
        double deducted = 0;

        // When
        for (double remaining = 3.0; remaining >= 1.0; remaining--) {
            deducted = TMoney.add(deducted, LotChargeAllocator.deductBroker(asset, 1.0, remaining));
            asset.setQuantity(remaining - 1.0);
        }

        // Then
        assertCanonical("lifetime broker charge", 10.00, deducted);
        assertCanonical("nothing left on the lot", 10.00, asset.getAllocatedBuyCharges());
    }

    @Test
    @DisplayName("selling the whole lot at once takes the whole charge")
    void deduct_whenTheLotIsConsumedInOneSell_takesAllOfIt() {
        // Given
        AssetEntity asset = lot(3.0, 10.0, 4.0);

        // When
        double broker = LotChargeAllocator.deductBroker(asset, 3.0, 3.0);
        double misc = LotChargeAllocator.deductMisc(asset, 3.0, 3.0);

        // Then
        assertCanonical("broker", 10.00, broker);
        assertCanonical("misc", 4.00, misc);
    }

    @Test
    @DisplayName("an exhausted lot yields nothing further, however often it is asked")
    void deduct_whenAlreadyFullyAllocated_returnsZero() {
        // Given
        AssetEntity asset = lot(3.0, 10.0, 0.0);
        LotChargeAllocator.deductBroker(asset, 3.0, 3.0);

        // When / Then
        assertCanonical("second attempt", 0.0, LotChargeAllocator.deductBroker(asset, 3.0, 3.0));
        assertCanonical("total still what was paid", 10.00, asset.getAllocatedBuyCharges());
    }

    @Test
    @DisplayName("a zero-quantity lot allocates nothing rather than dividing by zero")
    void deduct_whenTheLotHasNoQuantity_isZero() {
        // Given
        AssetEntity asset = lot(0.0, 10.0, 0.0);

        // When / Then
        assertCanonical("no quantity to spread over", 0.0, LotChargeAllocator.deductBroker(asset, 1.0, 0.0));
    }

    @Test
    @DisplayName("broker and misc are tracked independently")
    void deduct_tracksBrokerAndMiscSeparately() {
        // Given
        AssetEntity asset = lot(2.0, 10.0, 4.0);

        // When
        LotChargeAllocator.deductBroker(asset, 1.0, 2.0);

        // Then
        assertCanonical("broker half taken", 5.00, asset.getAllocatedBuyCharges());
        assertCanonical("misc untouched", 0.0, asset.getAllocatedBuyMiscCharges());
    }

    @Test
    void splitForDemerger_whenEarlierSalesTookPartOfACode_givesTheChildItsShareOfWhatIsLeft() {
        // Given: plans/W-540d1b.md (tag docs-history-m6) (W-540d1b2) Numbers, lot A: BROKERAGE ₹10.00 paid, ₹4.00 taken by earlier sales, 20% to the child
        AssetEntity parent = lot(6.0, 10.0, 0.0);
        parent.setId("lot-a");
        AssetEntity child = lot(3.0, 0.0, 0.0);

        // When
        LotChargeAllocator.splitForDemerger(parent, child, 20.0, facts(Map.of("BROKERAGE", 10.0), Map.of("BROKERAGE", 4.0)));

        // Then: (10.00 − 4.00) × 20/100 = 1.20 to the child; 10.00 − 1.20 = 8.80 stays
        assertCanonical("child breakdown", 1.20, child.getBuyChargeBreakup().get("BROKERAGE"));
        assertCanonical("child charges", 1.20, child.getBrokerCharges());
        assertCanonical("parent breakdown", 8.80, parent.getBuyChargeBreakup().get("BROKERAGE"));
        assertCanonical("parent charges", 8.80, parent.getBrokerCharges());
    }

    @Test
    void carryRemainingShare_whenCodesAndTheTotalRoundApart_carriesTheWholeRemainingTotal() {
        // Given: codes A ₹1.01 and B ₹1.01, lot total ₹2.02; half sold took ₹0.51 of each code and ₹1.01 of the total
        AssetEntity source = lot(1.0, 2.02, 0.0);
        source.setId("lot-a");
        source.setAllocatedBuyCharges(1.01);
        AssetEntity target = lot(1.0, 0.0, 0.0);

        // When: carry 100 % of what remains
        LotChargeAllocator.carryRemainingShare(source, target, 100.0,
                facts(Map.of("A", 1.01, "B", 1.01), Map.of("A", 0.51, "B", 0.51)));

        // Then: charges ₹2.02 − ₹1.01 = ₹1.01; code A ₹1.01 − ₹0.51 = ₹0.50
        assertCanonical("charges", 1.01, target.getBrokerCharges());
        assertCanonical("code A", 0.50, target.getBuyChargeBreakup().get("A"));
    }

    @Test
    void splitForDemerger_whenTheBuyHasNoBreakdown_splitsWhatIsLeftOfTheLotsCharges() {
        // Given: ₹6.00 paid, ₹2.00 already allocated, misc ₹1.00; 20% to the child
        AssetEntity parent = lot(5.0, 6.0, 1.0);
        parent.setAllocatedBuyCharges(2.0);
        AssetEntity child = lot(2.0, 0.0, 0.0);

        // When
        LotChargeAllocator.splitForDemerger(parent, child, 20.0, facts(Map.of(), Map.of()));

        // Then: (6.00 − 2.00) × 20/100 = 0.80; misc 1.00 × 20/100 = 0.20
        assertCanonical("child charges", 0.80, child.getBrokerCharges());
        assertCanonical("parent charges", 5.20, parent.getBrokerCharges());
        assertCanonical("child misc", 0.20, child.getMiscCharges());
        assertCanonical("parent misc", 0.80, parent.getMiscCharges());
    }

    private static SaleApportionment.LotFacts facts(Map<String, Double> breakup, Map<String, Double> taken) {
        return new SaleApportionment.LotFacts() {
            @Override
            public Map<String, Double> buyBreakup(AssetEntity lot) {
                return breakup;
            }

            @Override
            public Map<String, Double> buyChargesTaken(AssetEntity lot) {
                return taken;
            }

            @Override
            public double originalBuyPrice(AssetEntity lot) {
                return lot.getPrice();
            }
        };
    }
}
