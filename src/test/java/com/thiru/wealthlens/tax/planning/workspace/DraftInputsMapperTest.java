package com.thiru.wealthlens.tax.planning.workspace;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.input.HouseReinvestment;
import com.thiru.wealthlens.tax.engine.input.HouseReinvestmentChargeBack;
import com.thiru.wealthlens.tax.engine.input.LumpSumReceipt;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

/** Reading drafts stored before a field of the entered facts existed (W-089a, W-089a1). */
class DraftInputsMapperTest {

    @Test
    void read_whenAFamilyLinkWasStoredAsAPosition_bindsForTheReadersThatTakeNoFamilyMember() {
        // Given — a draft stored before W-503, read by retention and the onboarding answers without the family
        ObjectNode tree = (ObjectNode) DraftInputsMapper.tree(DraftInputsMapper.blank());
        ((ObjectNode) tree.get("entered")).putArray("disabledDependantSupport").addObject().put("familyMember", 1)
                .put("dependantClaimsSection154", false).putObject("spentOrDeposited").put("amountInRupees", 1000);

        // When
        DraftInputs read = DraftInputsMapper.read(DraftInputsMapper.text(tree));

        // Then
        assertThat(read.thirdParties()).isEqualTo(DraftInputs.ThirdParties.NONE);
        assertThat(read.entered().disabledDependantSupport()).hasSize(1);
    }

    @Test
    void read_whenADraftWasStoredBeforeSharesOfAdditionalSalary_holdsNone() {
        // Given
        String stored = storedWithoutShares();

        // When
        DraftInputs read = DraftInputsMapper.read(stored);

        // Then
        assertThat(read.entered().additionalSalaryShares()).isEmpty();
    }

    @Test
    void tree_whenADraftWasStoredBeforeSharesOfAdditionalSalary_holdsAnEmptyListToPatch() {
        // Given
        String stored = storedWithoutShares();

        // When
        ObjectNode tree = (ObjectNode) DraftInputsMapper.tree(stored);

        // Then
        assertThat(tree.get("entered").get("additionalSalaryShares").isArray()).isTrue();
        assertThat(tree.get("entered").get("additionalSalaryShares").isEmpty()).isTrue();
    }

    @Test
    void read_whenADraftWasStoredBeforeLumpSumReceipts_holdsNone() {
        // Given
        String stored = storedWithout("lumpSumReceipts");

        // When
        DraftInputs read = DraftInputsMapper.read(stored);

        // Then
        assertThat(read.entered().lumpSumReceipts()).isEmpty();
    }

    @Test
    void read_whenADraftWasStoredBeforeHouseReinvestmentChargeBacks_holdsNone() {
        // Given
        String stored = storedWithout("houseReinvestmentChargeBacks");

        // When
        DraftInputs read = DraftInputsMapper.read(stored);

        // Then
        assertThat(read.entered().houseReinvestmentChargeBacks()).isEmpty();
    }

    @Test
    void read_whenADraftWasStoredBeforeProvidentFundPayouts_holdsNone() {
        // Given
        String stored = storedWithout("providentFundPayouts");

        // When
        DraftInputs read = DraftInputsMapper.read(stored);

        // Then
        assertThat(read.entered().providentFundPayouts()).isEmpty();
    }

    @Test
    void read_whenADraftHoldsAProvidentFundPayout_readsItsFacts() {
        // Given
        ObjectNode tree = (ObjectNode) DraftInputsMapper.MAPPER.readTree(DraftInputsMapper.blank());
        ((ObjectNode) tree.get("entered")).set("providentFundPayouts", DraftInputsMapper.MAPPER.readTree("""
                [{"fund": "EPF_SCHEME", "paid": {"amountInRupees": 600000}, "movedToRecognisedFund": {"amountInRupees": 0},
                  "movedToPensionScheme": {"amountInRupees": 0}, "serviceYears": 6, "endedBy": "ANY_OTHER_REASON",
                  "taxDeducted": {"amountInRupees": 60000}}]"""));

        // When
        DraftInputs read = DraftInputsMapper.read(DraftInputsMapper.text(tree));

        // Then
        assertThat(read.entered().providentFundPayouts()).singleElement().satisfies(payout -> {
            assertThat(payout.serviceYears()).isEqualTo(6);
            assertThat(payout.taxDeducted()).isEqualTo(Money.of("60000"));
        });
    }

    @Test
    void read_whenADraftHoldsAHouseReinvestmentChargeBack_readsItsFacts() {
        // Given
        ObjectNode tree = (ObjectNode) DraftInputsMapper.MAPPER.readTree(DraftInputsMapper.blank());
        ((ObjectNode) tree.get("entered")).set("houseReinvestmentChargeBacks", DraftInputsMapper.MAPPER.readTree("""
                [{"transferDate": "2024-09-01", "newAssetOn": "2024-10-01", "event": "OTHER_HOUSE_PURCHASED",
                  "eventOn": "2026-08-01", "notCharged": {"amountInRupees": 1000000}, "assetKind": "EQUITY",
                  "sttOnAcquisition": "PAID", "sttOnTransfer": "PAID", "acquisitionMode": "PURCHASE"}]"""));

        // When
        HouseReinvestmentChargeBack chargeBack = DraftInputsMapper.read(DraftInputsMapper.text(tree)).entered()
                .houseReinvestmentChargeBacks().getFirst();

        // Then
        assertThat(chargeBack.event()).isEqualTo(HouseReinvestmentChargeBack.Event.OTHER_HOUSE_PURCHASED);
        assertThat(chargeBack.eventOn()).isEqualTo(LocalDate.of(2026, 8, 1));
        assertThat(chargeBack.notCharged()).isEqualTo(Money.of("1000000"));
    }

    @Test
    void read_whenAHouseReinvestmentWasStoredBeforeDeposits_holdsNone() {
        // Given — W-088i2: an entry as W-088i8 stored it
        ObjectNode tree = (ObjectNode) DraftInputsMapper.MAPPER.readTree(DraftInputsMapper.blank());
        ((ObjectNode) tree.get("entered")).set("houseReinvestments", DraftInputsMapper.MAPPER.readTree("""
                [{"transferDate": "2026-09-01", "newAssetOn": "2027-01-15", "constructed": false,
                  "newAssetCost": {"amountInRupees": 800000}, "otherHousesOwned": 0, "otherHousesAcquired": 0}]"""));

        // When
        HouseReinvestment read = DraftInputsMapper.read(DraftInputsMapper.text(tree)).entered().houseReinvestments().getFirst();

        // Then
        assertThat(read.deposits()).isEmpty();
        assertThat(read.newAssetOn()).contains(LocalDate.of(2027, 1, 15));
    }

    @Test
    void tree_whenADraftWasStoredBeforeIntradayLosses_holdsAnEmptyLedgerToPatch() {
        // Given
        ObjectNode stored = (ObjectNode) DraftInputsMapper.MAPPER.readTree(DraftInputsMapper.blank());
        ((ObjectNode) stored.get("brought")).remove("speculationLossCarriedForward");

        // When
        String text = DraftInputsMapper.text(stored);

        // Then
        assertThat(DraftInputsMapper.tree(text).get("brought").get("speculationLossCarriedForward").isObject()).isTrue();
        assertThat(DraftInputsMapper.read(text).brought().speculationLossCarriedForward()).isEmpty();
    }

    @Test
    void read_whenADraftHoldsAnIntradayLoss_readsItsFacts() {
        // Given
        ObjectNode tree = (ObjectNode) DraftInputsMapper.MAPPER.readTree(DraftInputsMapper.blank());
        ((ObjectNode) tree.get("brought")).set("speculationLossCarriedForward", DraftInputsMapper.MAPPER.readTree("""
                {"2025": {"loss": {"amountInRupees": 30000}, "absorbedSince": {"amountInRupees": 0},
                  "determinedInReturnFiledInTime": true}}"""));

        // When
        DraftInputs read = DraftInputsMapper.read(DraftInputsMapper.text(tree));

        // Then
        assertThat(read.brought().speculationLossCarriedForward().get(TaxYearId.of(2025)).remaining()).isEqualTo(Money.of("30000"));
    }

    @Test
    void read_whenStoredBeforeIncomeOfOthers_opensWithAnEmptyList() {
        // Given
        ObjectNode stored = (ObjectNode) DraftInputsMapper.MAPPER.readTree(DraftInputsMapper.blank());
        ((ObjectNode) stored.get("entered")).remove("incomeOfOthers");

        // When
        DraftInputs opened = DraftInputsMapper.read(DraftInputsMapper.text(stored));

        // Then
        assertThat(opened.entered().incomeOfOthers()).isEmpty();
    }

    @Test
    void read_whenADraftWasStoredBeforeDerivatives_holdsNoneAndTakesAResultAndALoss() {
        // Given
        ObjectNode stored = (ObjectNode) DraftInputsMapper.MAPPER.readTree(DraftInputsMapper.blank());
        ((ObjectNode) stored.get("entered")).remove("derivativeResults");
        ((ObjectNode) stored.get("brought")).remove("businessLossCarriedForward");
        ObjectNode opened = (ObjectNode) DraftInputsMapper.tree(DraftInputsMapper.text(stored));

        // When
        DraftInputs before = DraftInputsMapper.read(DraftInputsMapper.text(opened));
        ((ObjectNode) opened.get("entered")).set("derivativeResults", DraftInputsMapper.MAPPER.readTree("""
                [{"broker": "ZERODHA", "resultBeforeCharges": {"amountInRupees": -290000},
                  "chargesByCode": {"STT": {"amountInRupees": 6000}}}]"""));
        ((ObjectNode) opened.get("brought")).set("businessLossCarriedForward", DraftInputsMapper.MAPPER.readTree("""
                {"2025": {"loss": {"amountInRupees": 131000}, "absorbedSince": {"amountInRupees": 1000},
                  "determinedInReturnFiledInTime": true}}"""));
        DraftInputs after = DraftInputsMapper.read(DraftInputsMapper.text(opened));

        // Then
        assertThat(before.entered().derivativeResults()).isEmpty();
        assertThat(before.brought().businessLossCarriedForward()).isEmpty();
        assertThat(after.entered().derivativeResults()).singleElement().satisfies(result -> {
            assertThat(result.resultBeforeCharges()).isEqualTo(Money.of("-290000"));
            assertThat(result.chargesByCode()).containsEntry("STT", Money.of("6000"));
        });
        assertThat(after.brought().businessLossCarriedForward().get(TaxYearId.of(2025)).remaining()).isEqualTo(Money.of("130000"));
    }

    @Test
    void read_whenADraftWasStoredBeforeRegimeOptions_holdsNoneAndTakesOne() {
        // Given
        ObjectNode stored = (ObjectNode) DraftInputsMapper.MAPPER.readTree(DraftInputsMapper.blank());
        ((ObjectNode) stored.get("brought")).remove("regimeOptionsExercised");
        ObjectNode opened = (ObjectNode) DraftInputsMapper.tree(DraftInputsMapper.text(stored));

        // When
        DraftInputs before = DraftInputsMapper.read(DraftInputsMapper.text(opened));
        ((ObjectNode) opened.get("brought").get("regimeOptionsExercised")).set("FIRST_SCHEDULE_RATES",
                DraftInputsMapper.MAPPER.readTree("""
                        {"chosenFor": {"startYear": 2024}, "withdrawnFor": {"startYear": 2025}}"""));
        DraftInputs after = DraftInputsMapper.read(DraftInputsMapper.text(opened));

        // Then
        assertThat(before.brought().regimeOptionsExercised()).isEmpty();
        assertThat(after.brought().regimeOptionsExercised().get(new RegimeCode("FIRST_SCHEDULE_RATES")).withdrawnFor())
                .contains(TaxYearId.of(2025));
    }

    @Test
    void read_whenADraftWasStoredBeforeRevisedReturns_holdsNoneAndTakesOne() {
        // Given
        ObjectNode stored = (ObjectNode) DraftInputsMapper.MAPPER.readTree(DraftInputsMapper.blank());
        ObjectNode filing = (ObjectNode) stored.get("filing");
        filing.remove("revisedReturn");
        filing.put("dueDate", "2026-07-31").put("furnishedOn", "2026-07-20");

        // When
        DraftInputs before = DraftInputsMapper.read(DraftInputsMapper.text(stored));
        filing.set("revisedReturn", DraftInputsMapper.MAPPER.readTree("""
                {"furnishedOn": "2027-01-10", "firstReturnRegime": {"value": "NEW_TAX_REGIME"}}"""));
        DraftInputs after = DraftInputsMapper.read(DraftInputsMapper.text(stored));

        // Then
        assertThat(before.filing().toFilingFacts().revisedReturn()).isEmpty();
        assertThat(after.filing().toFilingFacts().revisedReturn()).contains(
                new FilingFacts.RevisedReturn(LocalDate.of(2027, 1, 10), new RegimeCode("NEW_TAX_REGIME")));
    }

    @Test
    void read_whenADraftHoldsALumpSumReceipt_readsItsFacts() {
        // Given
        ObjectNode tree = (ObjectNode) DraftInputsMapper.MAPPER.readTree(DraftInputsMapper.blank());
        ((ObjectNode) tree.get("entered")).set("lumpSumReceipts", DraftInputsMapper.MAPPER.readTree("""
                [{"nature": "TERMINATION_COMPENSATION", "amount": {"amountInRupees": 900000}, "serviceYears": 5,
                  "unexpiredTermYears": 4, "voluntaryRetirementDeductionClaimed": false,
                  "earlierYears": [{"year": {"startYear": 2025}, "totalIncome": {"amountInRupees": 2000000},
                                    "taxOnEnhancedTotalIncome": {"amountInRupees": 300000}}]}]"""));

        // When
        LumpSumReceipt receipt = DraftInputsMapper.read(DraftInputsMapper.text(tree)).entered().lumpSumReceipts().getFirst();

        // Then
        assertThat(receipt.nature()).isEqualTo(LumpSumReceipt.Nature.TERMINATION_COMPENSATION);
        assertThat(receipt.amount()).isEqualTo(Money.of("900000"));
        assertThat(receipt.serviceYears()).contains(5);
        assertThat(receipt.unexpiredTermYears()).contains(4);
        assertThat(receipt.earlierYears()).singleElement()
                .satisfies(year -> assertThat(year.year()).isEqualTo(TaxYearId.of(2025)));
    }

    private static String storedWithoutShares() {
        return storedWithout("additionalSalaryShares");
    }

    private static String storedWithout(String list) {
        ObjectNode tree = (ObjectNode) DraftInputsMapper.MAPPER.readTree(DraftInputsMapper.blank());
        ((ObjectNode) tree.get("entered")).remove(list);
        return DraftInputsMapper.text(tree);
    }
}
