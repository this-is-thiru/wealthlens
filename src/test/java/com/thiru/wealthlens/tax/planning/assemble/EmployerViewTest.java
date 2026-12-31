package com.thiru.wealthlens.tax.planning.assemble;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.tax.engine.input.AdditionalSalaryShare;
import com.thiru.wealthlens.tax.engine.input.BusinessTrustUnits;
import com.thiru.wealthlens.tax.engine.input.EmployerAccommodation;
import com.thiru.wealthlens.tax.engine.input.EmployerAssetTransfer;
import com.thiru.wealthlens.tax.engine.input.EmployerAssetUse;
import com.thiru.wealthlens.tax.engine.input.EmployerChildEducation;
import com.thiru.wealthlens.tax.engine.input.EmployerExpenseBenefit;
import com.thiru.wealthlens.tax.engine.input.EmployerFundContribution;
import com.thiru.wealthlens.tax.engine.input.EmployerGift;
import com.thiru.wealthlens.tax.engine.input.EmployerHouseholdBenefit;
import com.thiru.wealthlens.tax.engine.input.EmployerKind;
import com.thiru.wealthlens.tax.engine.input.EmployerLoan;
import com.thiru.wealthlens.tax.engine.input.EmployerMeals;
import com.thiru.wealthlens.tax.engine.input.EmployerShareAllotment;
import com.thiru.wealthlens.tax.engine.input.EmployerVehicle;
import com.thiru.wealthlens.tax.engine.input.Employment;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.GiftReceived;
import com.thiru.wealthlens.tax.engine.input.HouseProperty;
import com.thiru.wealthlens.tax.engine.input.HouseReinvestment;
import com.thiru.wealthlens.tax.engine.input.HouseReinvestmentChargeBack;
import com.thiru.wealthlens.tax.engine.input.LifePolicyReceipt;
import com.thiru.wealthlens.tax.engine.input.LumpSumReceipt;
import com.thiru.wealthlens.tax.engine.input.MedicalTreatmentAbroad;
import com.thiru.wealthlens.tax.engine.input.OtherSourceItem;
import com.thiru.wealthlens.tax.engine.input.ProvidentFundAccount;
import com.thiru.wealthlens.tax.engine.input.RecognisedFundInterest;
import com.thiru.wealthlens.tax.engine.input.RetirementPayment;
import com.thiru.wealthlens.tax.engine.input.SalaryComponent;
import com.thiru.wealthlens.tax.engine.rules.definition.FurnishedParticular;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.workspace.EmployerYear;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.ToIntFunction;
import org.junit.jupiter.api.Test;

/** One employer's view of a draft (W-454b1, D-1223): what it keeps, drops and reckons at the earlier figure. */
class EmployerViewTest {

    private static final ComponentCode BASIC = new ComponentCode("BASIC");
    private static final ComponentCode BONUS = new ComponentCode("BONUS");
    private static final LocalDate DAY = LocalDate.parse("2026-10-31");

    /** The stubs naming employment 1, in the order {@link #facts} makes the fifteen kinds. */
    private final List<Object> secondEmployments = new ArrayList<>();

    @Test
    void of_whenEntriesNameBothEmployments_keepsEveryKindForTheChosenOneOnly() {
        // Given — one entry of each of the fifteen kinds for employment 0 and one for employment 1
        EnteredFacts entered = facts(List.of(employment(), employment()));

        // When
        EnteredFacts view = EmployerView.of(entered, 1, List.of(), DAY, Set.of());

        // Then
        List<List<?>> kept = List.of(view.retirementPayments(), view.accommodations(), view.medicalTreatmentAbroad(),
                view.vehicles(), view.meals(), view.gifts(), view.loans(), view.expenseBenefits(), view.assetsLent(),
                view.assetsTransferred(), view.householdBenefits(), view.childEducation(), view.shareAllotments(),
                view.employerContributions(), view.recognisedFundInterest());
        assertThat(kept).hasSize(15).allSatisfy(entries -> assertThat(entries).hasSize(1));
        assertThat(kept.stream().<Object>map(List::getFirst).toList()).containsExactlyElementsOf(secondEmployments);
    }

    @Test
    void of_whenAnotherEmploymentHasPay_keepsItsPlaceWithNoPay() {
        // Given
        EnteredFacts entered = facts(List.of(employment(), employment()));

        // When
        EnteredFacts view = EmployerView.of(entered, 1, List.of(), DAY, Set.of());

        // Then
        assertThat(view.employments()).hasSize(2);
        assertThat(view.employments().get(0).components()).isEmpty();
        assertThat(EmployerView.salaryOf(view, 1)).isEqualTo(Money.of("2500000"));
    }

    @Test
    void of_whenOtherHeadsAreEntered_dropsThemAndTheFundsTaxableInterest() {
        // Given
        EnteredFacts entered = facts(List.of(employment()));

        // When
        EnteredFacts view = EmployerView.of(entered, 0, List.of(), DAY, Set.of());

        // Then
        assertThat(List.of(view.houseProperties(), view.otherSourceItems(), view.giftsReceived(), view.businessTrustUnits(),
                view.lifePolicyReceipts(), view.houseReinvestments(), view.additionalSalaryShares(), view.lumpSumReceipts(),
                view.houseReinvestmentChargeBacks())).allSatisfy(entries -> assertThat(entries).isEmpty());
        assertThat(view.providentFundAccounts().getFirst().taxableAccountInterest()).isEqualTo(Money.ZERO);
        assertThat(view.providentFundAccounts().getFirst().contributed()).isEqualTo(Money.of("150000"));
    }

    @Test
    void of_whenARaiseIsNotYetKnown_reckonsTheEarlierFigure() {
        // Given — BASIC 24,00,000 entered, reckoned at 18,00,000 until 1-11-2026
        EnteredFacts entered = facts(List.of(employment()));
        List<EmployerYear.PayChange> raise = List.of(change("2026-11-01", BASIC, "1800000"));

        // When
        Money before = EmployerView.salaryOf(EmployerView.of(entered, 0, raise, DAY, Set.of()), 0);
        Money on = EmployerView.salaryOf(EmployerView.of(entered, 0, raise, LocalDate.parse("2026-11-01"), Set.of()), 0);

        // Then — BONUS 1,00,000 unchanged both days
        assertThat(before).isEqualTo(Money.of("1900000"));
        assertThat(on).isEqualTo(Money.of("2500000"));
        assertThat(EmployerView.knownBy(raise, DAY)).isEmpty();
        assertThat(EmployerView.knownBy(raise, LocalDate.parse("2026-11-01"))).isEqualTo(raise);
    }

    @Test
    void of_whenTwoChangesToOneComponentAreUnknown_reckonsTheFigureBeforeTheFirst() {
        // Given — BONUS from nil (known 1-12) and then from 50,000 (known 1-2): on 31-10 neither is known, so nil
        EnteredFacts entered = facts(List.of(employment()));
        List<EmployerYear.PayChange> changes = List.of(change("2027-02-01", BONUS, "50000"), change("2026-12-01", BONUS, "0"));

        // When
        Money salary = EmployerView.salaryOf(EmployerView.of(entered, 0, changes, DAY, Set.of()), 0);

        // Then — BASIC 24,00,000 + BONUS nil
        assertThat(salary).isEqualTo(Money.of("2400000"));
    }

    @Test
    void of_whenAnotherEmployersSalaryIsTold_keepsEveryEmploymentsPayAndEntries() {
        // Given
        EnteredFacts entered = facts(List.of(employment(), employment()));

        // When
        EnteredFacts view = EmployerView.of(entered, 1, List.of(), DAY, Set.of(FurnishedParticular.OTHER_EMPLOYER_SALARY));

        // Then
        assertThat(view.employments()).isEqualTo(entered.employments());
        assertThat(view.vehicles()).isEqualTo(entered.vehicles());
        assertThat(view.recognisedFundInterest()).isEqualTo(entered.recognisedFundInterest());
        assertThat(view.otherSourceItems()).isEmpty();
    }

    @Test
    void of_whenOtherHeadIncomeIsTold_keepsTheOtherHeadsAndTheFundsTaxableInterest() {
        // Given
        EnteredFacts entered = facts(List.of(employment()));

        // When
        EnteredFacts view = EmployerView.of(entered, 0, List.of(), DAY, Set.of(FurnishedParticular.OTHER_HEAD_INCOME));

        // Then
        assertThat(List.of(view.houseProperties(), view.otherSourceItems(), view.giftsReceived(), view.businessTrustUnits(),
                view.lifePolicyReceipts(), view.houseReinvestments(), view.houseReinvestmentChargeBacks()))
                .allSatisfy(entries -> assertThat(entries).hasSize(1));
        assertThat(view.providentFundAccounts().getFirst().taxableAccountInterest()).isEqualTo(Money.of("4000"));
        assertThat(List.of(view.additionalSalaryShares(), view.lumpSumReceipts())).allSatisfy(entries -> assertThat(entries).isEmpty());
    }

    @Test
    void of_whenAHousePropertyLossIsTold_keepsTheHousesOnly() {
        // Given
        EnteredFacts entered = facts(List.of(employment()));

        // When
        EnteredFacts view = EmployerView.of(entered, 0, List.of(), DAY, Set.of(FurnishedParticular.HOUSE_PROPERTY_LOSS));

        // Then
        assertThat(view.houseProperties()).isEqualTo(entered.houseProperties());
        assertThat(view.otherSourceItems()).isEmpty();
        assertThat(view.providentFundAccounts().getFirst().taxableAccountInterest()).isEqualTo(Money.ZERO);
    }

    @Test
    void of_whenTheArrearsReliefIsTold_keepsTheArrearsShares() {
        // Given
        EnteredFacts entered = facts(List.of(employment()));

        // When
        EnteredFacts view = EmployerView.of(entered, 0, List.of(), DAY, Set.of(FurnishedParticular.SALARY_ARREARS_RELIEF));

        // Then
        assertThat(view.additionalSalaryShares()).isEqualTo(entered.additionalSalaryShares());
        assertThat(view.houseProperties()).isEmpty();
    }

    private static EmployerYear.PayChange change(String knownOn, ComponentCode code, String before) {
        return new EmployerYear.PayChange(LocalDate.parse(knownOn), code, Money.of(before));
    }

    private static Employment employment() {
        return new Employment(List.of(new SalaryComponent(BASIC, Money.of("2400000")), new SalaryComponent(BONUS,
                Money.of("100000"))), false, EmployerKind.OTHER, false, Optional.empty());
    }

    private <T> List<T> both(Class<T> kind, ToIntFunction<T> employmentOf) {
        T second = stub(kind, employmentOf, 1);
        secondEmployments.add(second);
        return List.of(stub(kind, employmentOf, 0), second);
    }

    private static <T> T stub(Class<T> kind, ToIntFunction<T> employmentOf, int position) {
        T entry = mock(kind);
        when(employmentOf.applyAsInt(entry)).thenReturn(position);
        return entry;
    }

    private EnteredFacts facts(List<Employment> employments) {
        return new EnteredFacts(employments, List.of(), List.of(), List.of(), Optional.empty(),
                both(RetirementPayment.class, RetirementPayment::employment),
                both(EmployerAccommodation.class, EmployerAccommodation::employment),
                both(MedicalTreatmentAbroad.class, MedicalTreatmentAbroad::employment),
                both(EmployerVehicle.class, EmployerVehicle::employment), both(EmployerMeals.class, EmployerMeals::employment),
                both(EmployerGift.class, EmployerGift::employment), both(EmployerLoan.class, EmployerLoan::employment),
                both(EmployerExpenseBenefit.class, EmployerExpenseBenefit::employment),
                both(EmployerAssetUse.class, EmployerAssetUse::employment),
                both(EmployerAssetTransfer.class, EmployerAssetTransfer::employment),
                both(EmployerHouseholdBenefit.class, EmployerHouseholdBenefit::employment),
                both(EmployerChildEducation.class, EmployerChildEducation::employment),
                both(EmployerShareAllotment.class, EmployerShareAllotment::employment),
                both(EmployerFundContribution.class, EmployerFundContribution::employment), Optional.empty(),
                both(RecognisedFundInterest.class, RecognisedFundInterest::employment), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), Optional.empty(), Optional.empty(), List.of(),
                List.of(mock(HouseProperty.class)), List.of(mock(OtherSourceItem.class)),
                List.of(new ProvidentFundAccount(Money.of("150000"), true, Money.of("4000"))),
                List.of(mock(GiftReceived.class)), List.of(mock(BusinessTrustUnits.class)),
                List.of(mock(LifePolicyReceipt.class)), List.of(), Optional.empty(), List.of(mock(HouseReinvestment.class)),
                List.of(mock(AdditionalSalaryShare.class)), List.of(mock(LumpSumReceipt.class)),
                List.of(mock(HouseReinvestmentChargeBack.class)), List.of(), List.of(), List.of());
    }
}
