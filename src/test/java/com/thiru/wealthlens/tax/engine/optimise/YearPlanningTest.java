package com.thiru.wealthlens.tax.engine.optimise;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.api.PlannedStep;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.api.TaxOptimiser;
import com.thiru.wealthlens.tax.engine.api.YearPlan;
import com.thiru.wealthlens.tax.engine.api.YearPlan.Kind;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.SideVenue;
import com.thiru.wealthlens.tax.engine.input.EmployerKind;
import com.thiru.wealthlens.tax.engine.input.Employment;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.HouseOccupancy;
import com.thiru.wealthlens.tax.engine.input.HouseProperty;
import com.thiru.wealthlens.tax.engine.input.HousingLoan;
import com.thiru.wealthlens.tax.engine.input.LoanUse;
import com.thiru.wealthlens.tax.engine.input.OtherSourceItem;
import com.thiru.wealthlens.tax.engine.input.OtherSourceKind;
import com.thiru.wealthlens.tax.engine.input.SalaryComponent;
import com.thiru.wealthlens.tax.engine.input.Tenancy;
import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;
import com.thiru.wealthlens.tax.engine.rules.temporal.DateRange;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.test.CapitalGainsHarness;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The year's plan (W-940, W-941), worked by hand for TY 2026-27, everyone standing in the new regime. New regime: less 75,000, then nil
 * to 4,00,000, 5 % to 8,00,000, 10 % to 12,00,000, 15 % to 16,00,000, 20 % to 20,00,000, 25 % to 24,00,000. Old regime: less 50,000,
 * then nil to 2,50,000, 5 % to 5,00,000, 20 % to 10,00,000, 30 % above, and nothing on an income up to 5,00,000. Cess 4 % on both.
 * House rent allowance in Mumbai is exempt, in the old regime only, up to the least of what is received, half of basic pay, and the
 * rent less a tenth of basic pay. The investment ceiling is 1,50,000 and own pension's 50,000.
 */
class YearPlanningTest {

    private static final TaxYearId TY_2026_27 = TaxYearId.of(2026);
    private static final TaxOptimiser OPTIMISER = new TaxOptimiser(
            new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(TaxYearId.of(2025), TY_2026_27))));
    private static final String OLD = "FIRST_SCHEDULE_RATES";
    private static final String NEW = "NEW_TAX_REGIME";
    private static final SideVenue SOLD_ON_NSE = new SideVenue(Optional.of("NSE"), Optional.empty());

    private static EngineInputs inputs(TaxYearId year, LocalDate asOf, EnteredFacts entered) {
        EngineInputs plain = NodeHarness.plainTaxpayer();
        return new EngineInputs(year, new RegimeCode(NEW), TemporalContext.forTaxYear(year, asOf), entered, plain.assessee(),
                plain.family(), plain.ledgers(), plain.elections(), plain.capitalGains(), plain.filing());
    }

    private static EngineInputs inputs(EnteredFacts entered) {
        return inputs(TY_2026_27, LocalDate.of(2026, 12, 31), entered);
    }

    private static EnteredFacts renting(TaxYearId year, String basic, String allowance, String rent) {
        List<SalaryComponent> pay = List.of(new SalaryComponent(new ComponentCode("BASIC"), Money.of(basic)),
                new SalaryComponent(new ComponentCode("HRA"), Money.of(allowance)));
        return EnteredFacts.none()
                .withEmployments(List.of(new Employment(pay, false, EmployerKind.OTHER, false, Optional.empty())))
                .withTenancies(List.of(new Tenancy(DateRange.between(year.startsOn(), year.endsOn()), "MUMBAI", false, Money.of(rent))));
    }

    private static HouseProperty house(HouseOccupancy occupancy, String lettingValue, String interest) {
        List<HousingLoan> loans = interest.equals("0") ? List.of() : List.of(new HousingLoan(LoanUse.ACQUISITION_OR_CONSTRUCTION,
                LocalDate.of(2023, 5, 1), Money.of(interest), Money.ZERO, Money.ZERO, true, false));
        return new HouseProperty(occupancy, Money.of(lettingValue), Money.ZERO, Money.ZERO, false, Money.ZERO, Rate.percent("100"),
                Money.ZERO, loans.isEmpty() ? Optional.empty() : Optional.of(LocalDate.of(2024, 1, 15)), loans);
    }

    private static YearPlan.Under paid(String amount, String saved, String bill) {
        return new YearPlan.Under(OLD, Money.of(amount), Money.of(saved), Money.of(bill), List.of(), List.of());
    }

    @Test
    void planYear_whenOnlyTheTwoPaymentsTogetherMakeTheOldRegimeCheaperByMost_pricesTheSetAsAWhole() {
        // Given — pay 16,00,000 and 8,00,000 of allowance, rent 8,60,000. New: 23,25,000 → 2,81,250 → 2,92,500. Old: exempt
        // 8,60,000 − 1,60,000 = 7,00,000, so 16,50,000 → 1,12,500 + 1,95,000 = 3,07,500 → 3,19,800
        EngineInputs inputs = inputs(renting(TY_2026_27, "1600000", "800000", "860000"));

        // When
        YearPlan plan = OPTIMISER.planYear(inputs, Set.of());

        // Then — alone, in the old regime: 15,00,000 → 2,73,000; 16,25,000 → 3,12,000; 16,00,000 → 3,04,200. Together 14,50,000 →
        // 2,47,500 → 2,57,400: 35,100 less than today, not the 46,800 + 15,600 the two save alone in a regime dearer today
        assertThat(plan.bill()).isEqualTo(Money.of("292500"));
        assertThat(plan.steps()).containsExactly(
                new YearPlan.Step(Kind.PAYMENT, "DED-SCHEDULE-XV", Optional.of("PUT_ASIDE"), List.of(paid("150000", "46800", "273000"))),
                new YearPlan.Step(Kind.PAYMENT, "DED-HEALTH-FAMILY", Optional.of("SPENT"), List.of(paid("25000", "7800", "312000"))),
                new YearPlan.Step(Kind.PAYMENT, "DED-NPS-OWN", Optional.of("PUT_ASIDE"), List.of(paid("50000", "15600", "304200"))));
        assertThat(plan.withoutMoney()).isEmpty();
        assertThat(plan.withMoney()).contains(new YearPlan.StepSet(OLD, Optional.empty(), Optional.empty(),
                List.of(new YearPlan.Payment("DED-SCHEDULE-XV", Money.of("150000")), new YearPlan.Payment("DED-NPS-OWN", Money.of("50000"))),
                Money.of("257400"), Money.of("35100")));
    }

    @Test
    void planYear_whenLessThanTheWholeRoomBringsTheTaxToNil_asksForOnlyThatMuch() {
        // Given — pay 9,10,000 and 4,50,000 of allowance, all exempt in the old regime; 2,00,000 of interest on the home lived in, counted
        // in the old regime only. New: 12,85,000 → 72,750 → 75,660. Old: 8,60,000 − 2,00,000 = 6,60,000 → 44,500 → 46,280
        EngineInputs inputs = inputs(renting(TY_2026_27, "910000", "450000", "600000")
                .withHouseProperties(List.of(house(HouseOccupancy.OWN_RESIDENCE, "300000", "200000"))));

        // When
        YearPlan plan = OPTIMISER.planYear(inputs, Set.of());

        // Then — the old regime alone saves 29,380; 1,60,000 of the 2,00,000 of room brings income to 5,00,000, where nothing is due
        assertThat(plan.bill()).isEqualTo(Money.of("75660"));
        assertThat(plan.steps()).filteredOn(step -> step.kind() == Kind.REGIME).singleElement().satisfies(step -> assertThat(step.under())
                .containsExactly(new YearPlan.Under(OLD, Money.ZERO, Money.of("29380"), Money.of("46280"), List.of(), List.of())));
        assertThat(plan.withoutMoney()).contains(new YearPlan.StepSet(OLD, Optional.empty(), Optional.empty(), List.of(),
                Money.of("46280"), Money.of("29380")));
        assertThat(plan.withMoney()).contains(new YearPlan.StepSet(OLD, Optional.empty(), Optional.empty(),
                List.of(new YearPlan.Payment("DED-SCHEDULE-XV", Money.of("150000")), new YearPlan.Payment("DED-NPS-OWN", Money.of("10000"))),
                Money.ZERO, Money.of("75660")));
    }

    @Test
    void planYear_whenAnotherHouseShouldBeTheOwnResidence_pricesTheHousesInEachRegime() {
        // Given — ElectionComparisonPipelineTest's houses and 15,00,000 of interest; the first and third entered as own. New: the second
        // is assessed at 2,10,000, so 17,10,000 → 1,42,000 → 1,47,680. Old: 2,00,000 of the third's interest too, so 15,10,000 →
        // 2,65,500 → 2,76,120
        OtherSourceItem interest = new OtherSourceItem(OtherSourceKind.OTHER_INTEREST, Money.of("1500000"), Money.ZERO, Money.ZERO,
                Money.ZERO, false, Optional.empty(), Money.ZERO);
        EngineInputs inputs = inputs(EnteredFacts.none().withOtherSourceItems(List.of(interest)).withHouseProperties(List.of(
                house(HouseOccupancy.OWN_RESIDENCE, "300000", "0"), house(HouseOccupancy.NOT_LET, "300000", "0"),
                house(HouseOccupancy.OWN_RESIDENCE, "400000", "600000"))));

        // When
        YearPlan plan = OPTIMISER.planYear(inputs, Set.of());

        // Then — the first two as own: 1,09,200 in the new regime and 2,10,600 in the old, that test's working
        assertThat(plan.bill()).isEqualTo(Money.of("147680"));
        assertThat(plan.steps().getFirst()).isEqualTo(new YearPlan.Step(Kind.HOUSES, "HP-OWN-RESIDENCE", Optional.empty(), List.of(
                new YearPlan.Under(NEW, Money.ZERO, Money.of("38480"), Money.of("109200"), List.of(0, 1), List.of()),
                new YearPlan.Under(OLD, Money.ZERO, Money.of("65520"), Money.of("210600"), List.of(0, 1), List.of()))));
        assertThat(plan.withoutMoney()).contains(new YearPlan.StepSet(NEW, Optional.of(List.of(0, 1)), Optional.empty(), List.of(),
                Money.of("109200"), Money.of("38480")));
        assertThat(plan.withMoney()).isEmpty();
    }

    @Test
    void planYear_whenALossIsSetAgainstShareGainsFirst_offersTheOrderThatSavesInTheOldRegime() {
        // Given — pay 20,00,000, a 5,00,000 gain on shares held three months, taxed at 20 %, and a 2,00,000 house loss entered to fall on
        // that gain first. Old: 19,50,000 → 3,97,500, and 20 % of 3,00,000; 4,57,500 → 4,75,800
        BucketFacts sold = new BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(), LocalDate.of(2026, 6, 1),
                LocalDate.of(2026, 9, 1), SideVenue.UNRECORDED, SOLD_ON_NSE, Map.of(), Optional.empty(), Optional.empty(),
                CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        CapitalGainsInput gain = CapitalGainsHarness.inputOf(new CapitalGainsInput.Bucket(Money.of("900000"), Money.of("400000"), List.of(),
                sold, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()));
        EngineInputs plain = inputs(renting(TY_2026_27, "2000000", "0", "0")
                .withHouseProperties(List.of(house(HouseOccupancy.OWN_RESIDENCE, "300000", "200000")))
                .withAbsorptionOrder(List.of(HeadCode.CAPITAL_GAINS, HeadCode.SALARIES, HeadCode.HOUSE_PROPERTY, HeadCode.OTHER_SOURCES)));
        EngineInputs inputs = new EngineInputs(plain.taxYear(), plain.regime(), plain.temporal(), plain.entered(), plain.assessee(),
                plain.family(), plain.ledgers(), plain.elections(), gain, plain.filing());

        // When
        YearPlan plan = OPTIMISER.planYear(inputs, Set.of());

        // Then — against pay, taxed at 30 %: 17,50,000 → 3,37,500, and 20 % of 5,00,000; 4,37,500 → 4,55,000. The new regime sets no house
        // loss off, so no order matters there
        assertThat(plan.steps()).filteredOn(step -> step.kind() == Kind.SET_OFF_ORDER).containsExactly(new YearPlan.Step(Kind.SET_OFF_ORDER,
                "SETOFF-ACROSS-HEADS", Optional.empty(), List.of(new YearPlan.Under(OLD, Money.ZERO, Money.of("20800"), Money.of("455000"),
                        List.of(), List.of("SALARIES", "HOUSE_PROPERTY", "OTHER_SOURCES", "CAPITAL_GAINS")))));
    }

    @Test
    void planYear_whenTheBestSetNeedsAnotherSetOffOrder_choosesIt() {
        // Given — pay 16,00,000 and 8,00,000 of allowance, all exempt in the old regime, a 5,00,000 gain on shares held three months, and a
        // 2,00,000 house loss entered to fall on that gain first. New: 23,25,000 → 2,81,250, and 20 % of 5,00,000; 3,81,250 → 3,96,500
        BucketFacts sold = new BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(), LocalDate.of(2026, 6, 1),
                LocalDate.of(2026, 9, 1), SideVenue.UNRECORDED, SOLD_ON_NSE, Map.of(), Optional.empty(), Optional.empty(),
                CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        CapitalGainsInput gain = CapitalGainsHarness.inputOf(new CapitalGainsInput.Bucket(Money.of("900000"), Money.of("400000"), List.of(),
                sold, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()));
        EngineInputs plain = inputs(renting(TY_2026_27, "1600000", "800000", "960000")
                .withHouseProperties(List.of(house(HouseOccupancy.OWN_RESIDENCE, "300000", "200000")))
                .withAbsorptionOrder(List.of(HeadCode.CAPITAL_GAINS, HeadCode.SALARIES, HeadCode.HOUSE_PROPERTY, HeadCode.OTHER_SOURCES)));
        EngineInputs inputs = new EngineInputs(plain.taxYear(), plain.regime(), plain.temporal(), plain.entered(), plain.assessee(),
                plain.family(), plain.ledgers(), plain.elections(), gain, plain.filing());

        // When
        YearPlan plan = OPTIMISER.planYear(inputs, Set.of());

        // Then — against pay, 15,50,000 − 2,00,000 = 13,50,000 → 2,17,500, and 1,00,000; 3,17,500 → 3,30,200. Against the gain it would be
        // 2,77,500 and 60,000: 3,51,000
        assertThat(plan.bill()).isEqualTo(Money.of("396500"));
        assertThat(plan.withoutMoney()).contains(new YearPlan.StepSet(OLD, Optional.empty(),
                Optional.of(List.of("SALARIES", "HOUSE_PROPERTY", "OTHER_SOURCES", "CAPITAL_GAINS")), List.of(), Money.of("330200"),
                Money.of("66300")));

        // And — with that order turned down, the loss falls on the gain as entered
        assertThat(OPTIMISER.bestTogether(inputs, Set.of(new PlannedStep(Kind.SET_OFF_ORDER, "SETOFF-ACROSS-HEADS"))).withoutMoney())
                .contains(new YearPlan.StepSet(OLD, Optional.empty(), Optional.empty(), List.of(), Money.of("351000"), Money.of("45500")));
    }

    @Test
    void planYear_whenAPaymentIsTurnedDown_plansWithoutItAndSaysWhatTakingItBackSaves() {
        // Given — rent of 9,60,000 exempts the whole allowance. Old: 15,50,000 → 2,77,500 → 2,88,600; with both payments 13,50,000 → 2,26,200
        EngineInputs inputs = inputs(renting(TY_2026_27, "1600000", "800000", "960000"));
        PlannedStep pension = new PlannedStep(Kind.PAYMENT, "DED-NPS-OWN");

        // When
        YearPlan plan = OPTIMISER.planYear(inputs, Set.of(pension));

        // Then — 14,00,000 → 2,32,500 → 2,41,800, which is 15,600 more; the step is still priced alone
        assertThat(plan.withMoney()).contains(new YearPlan.StepSet(OLD, Optional.empty(), Optional.empty(),
                List.of(new YearPlan.Payment("DED-SCHEDULE-XV", Money.of("150000"))), Money.of("241800"), Money.of("50700")));
        assertThat(plan.turnedDown()).containsExactly(new YearPlan.TurnedDown(pension, Money.of("15600")));
        assertThat(plan.steps()).extracting(YearPlan.Step::planned).contains(pension);
        assertThat(OPTIMISER.bestTogether(inputs, Set.of(pension)))
                .isEqualTo(new YearPlan.Best(plan.bill(), plan.withoutMoney(), plan.withMoney()));
    }

    @Test
    void planYear_whenSeveralStepsAreTurnedDown_measuresEachWithTheOthersStillTurnedDown() {
        // Given — the same person, taking neither payment
        EngineInputs inputs = inputs(renting(TY_2026_27, "1600000", "800000", "960000"));
        PlannedStep invested = new PlannedStep(Kind.PAYMENT, "DED-SCHEDULE-XV");
        PlannedStep pension = new PlannedStep(Kind.PAYMENT, "DED-NPS-OWN");

        // When
        YearPlan plan = OPTIMISER.planYear(inputs, Set.of(pension, invested));

        // Then — from 2,88,600: 14,00,000 is 2,41,800, and 15,00,000 → 2,62,500 is 2,73,000
        assertThat(plan.withMoney()).isEmpty();
        assertThat(plan.withoutMoney().orElseThrow().bill()).isEqualTo(Money.of("288600"));
        assertThat(plan.turnedDown()).containsExactly(new YearPlan.TurnedDown(pension, Money.of("15600")),
                new YearPlan.TurnedDown(invested, Money.of("46800")));
    }

    @Test
    void planYear_whenTheMoveOfRegimeIsTurnedDown_staysInTheRegimeTheyStandIn() {
        // Given
        EngineInputs inputs = inputs(renting(TY_2026_27, "1600000", "800000", "960000"));
        PlannedStep move = new PlannedStep(Kind.REGIME, OLD);

        // When
        YearPlan plan = OPTIMISER.planYear(inputs, Set.of(move));

        // Then — nothing saves in the new regime: 2,92,500 against 2,26,200
        assertThat(plan.withoutMoney()).isEmpty();
        assertThat(plan.withMoney()).isEmpty();
        assertThat(plan.turnedDown()).containsExactly(new YearPlan.TurnedDown(move, Money.of("66300")));
    }

    @Test
    void planYear_whenTheChoiceOfHousesIsTurnedDown_keepsTheHousesAsEntered() {
        // Given — the houses above: 1,47,680 as entered, 1,09,200 with the first two as own
        OtherSourceItem interest = new OtherSourceItem(OtherSourceKind.OTHER_INTEREST, Money.of("1500000"), Money.ZERO, Money.ZERO,
                Money.ZERO, false, Optional.empty(), Money.ZERO);
        EngineInputs inputs = inputs(EnteredFacts.none().withOtherSourceItems(List.of(interest)).withHouseProperties(List.of(
                house(HouseOccupancy.OWN_RESIDENCE, "300000", "0"), house(HouseOccupancy.NOT_LET, "300000", "0"),
                house(HouseOccupancy.OWN_RESIDENCE, "400000", "600000"))));
        PlannedStep houses = new PlannedStep(Kind.HOUSES, "HP-OWN-RESIDENCE");

        // When
        YearPlan plan = OPTIMISER.planYear(inputs, Set.of(houses));

        // Then
        assertThat(plan.withoutMoney()).isEmpty();
        assertThat(plan.turnedDown()).containsExactly(new YearPlan.TurnedDown(houses, Money.of("38480")));
    }

    @Test
    void planYear_whenTheYearIsOver_offersNoPayment() {
        // Given — the first test's person, the day after the year ended
        EngineInputs inputs = inputs(TY_2026_27, LocalDate.of(2027, 4, 1), renting(TY_2026_27, "1600000", "800000", "860000"));

        // When
        YearPlan plan = OPTIMISER.planYear(inputs, Set.of());

        // Then
        assertThat(plan.steps()).isEmpty();
        assertThat(plan.withMoney()).isEmpty();
    }

    @Test
    void planYear_whenNoTaxIsDue_offersNoSet() {
        // Given — 9,25,000 in the new regime, where nothing is due up to 12,00,000
        EngineInputs inputs = inputs(renting(TY_2026_27, "900000", "100000", "0"));

        // When
        YearPlan plan = OPTIMISER.planYear(inputs, Set.of());

        // Then — paying still saves tax in the old regime, whose bill shows it is the dearer
        assertThat(plan.bill()).isEqualTo(Money.ZERO);
        assertThat(plan.steps()).allSatisfy(step -> assertThat(step.under()).allSatisfy(under -> {
            assertThat(under.regime()).isEqualTo(OLD);
            assertThat(under.bill()).isGreaterThan(Money.ZERO);
        }));
        assertThat(plan.withoutMoney()).isEmpty();
        assertThat(plan.withMoney()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {2025, 2026})
    void planYear_whenAYearShips_saysWhatEachPaymentDoesWithTheMoney(int startYear) {
        // Given
        TaxYearId year = TaxYearId.of(startYear);

        // When
        YearPlan plan = OPTIMISER.planYear(inputs(year, year.startsOn(), renting(year, "1600000", "800000", "860000")), Set.of());

        // Then
        assertThat(plan.steps()).filteredOn(step -> step.kind() == Kind.PAYMENT).extracting(step -> step.moneyUse().orElseThrow())
                .containsExactly("PUT_ASIDE", "SPENT", "PUT_ASIDE");
    }
}
