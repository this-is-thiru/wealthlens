package com.thiru.wealthlens.tax.engine.optimise;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.api.OmittedIncome;
import com.thiru.wealthlens.tax.engine.api.RoomFamily;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.api.TaxOptimiser;
import com.thiru.wealthlens.tax.engine.api.WeighedFact;
import com.thiru.wealthlens.tax.engine.input.EmployerKind;
import com.thiru.wealthlens.tax.engine.input.Employment;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.OtherSourceKind;
import com.thiru.wealthlens.tax.engine.input.QualifyingPayment;
import com.thiru.wealthlens.tax.engine.input.SalaryComponent;
import com.thiru.wealthlens.tax.engine.input.Tenancy;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.temporal.DateRange;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Which missing fact could change the plan most (W-942), worked by hand for TY 2026-27 under the rates {@link YearPlanningTest} states, on
 * pay of 16,00,000 and 8,00,000 of house rent allowance, everyone standing in the new regime: 23,25,000 → 2,81,250 → 2,92,500.
 */
class FactWeighingTest {

    private static final TaxYearId TY_2026_27 = TaxYearId.of(2026);
    private static final TaxOptimiser OPTIMISER = new TaxOptimiser(
            new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(TY_2026_27))));
    private static final String OLD = "FIRST_SCHEDULE_RATES";
    private static final String NEW = "NEW_TAX_REGIME";
    private static final Set<RoomFamily> EVERYTHING = EnumSet.allOf(RoomFamily.class);

    private static EngineInputs renting(String rent, LocalDate asOf) {
        EngineInputs plain = NodeHarness.plainTaxpayer();
        List<SalaryComponent> pay = List.of(new SalaryComponent(new ComponentCode("BASIC"), Money.of("1600000")),
                new SalaryComponent(new ComponentCode("HRA"), Money.of("800000")));
        EnteredFacts entered = EnteredFacts.none()
                .withEmployments(List.of(new Employment(pay, false, EmployerKind.OTHER, false, Optional.empty())))
                .withTenancies(List.of(new Tenancy(DateRange.between(TY_2026_27.startsOn(), TY_2026_27.endsOn()), "MUMBAI", false,
                        Money.of(rent))));
        return new EngineInputs(TY_2026_27, new RegimeCode(NEW), TemporalContext.forTaxYear(TY_2026_27, asOf), entered, plain.assessee(),
                plain.family(), plain.ledgers(), plain.elections(), plain.capitalGains(), plain.filing());
    }

    private static EngineInputs renting(String rent) {
        return renting(rent, LocalDate.of(2026, 12, 31));
    }

    private static List<OmittedIncome> interest(String amount) {
        return List.of(new OmittedIncome(OtherSourceKind.OTHER_INTEREST, "OS-INTEREST", Money.ZERO, Money.of(amount)));
    }

    private static WeighedFact.Outcome outcome(String regime, String following, String best, String putAside) {
        return new WeighedFact.Outcome(regime, Money.of(following), Money.of(best), Money.of(putAside));
    }

    @Test
    void weighFacts_whenOnlyRentWouldMoveTheRegime_findsTheRentAlone() {
        // Given / When — no rent entered. Old: 23,50,000 → 5,17,500 → 5,38,200, and still 4,75,800 with 2,00,000 invested, so today's plan is
        // to do nothing, whatever was invested, spent on health cover or earned as 40,000 of interest
        List<WeighedFact> facts = OPTIMISER.weighFacts(renting("0"), Set.of(), EVERYTHING, interest("40000"));

        // Then — 9,60,000 less a tenth of pay exempts all 8,00,000: old 15,50,000 → 2,77,500 → 2,88,600, and with 1,50,000 invested and
        // 50,000 of own pension 13,50,000 → 2,17,500 → 2,26,200. Doing nothing would cost 66,300 more
        assertThat(facts).singleElement().satisfies(fact -> {
            assertThat(fact.kind()).isEqualTo(WeighedFact.Kind.RENT);
            assertThat(fact.rule()).isEqualTo("SAL-HOUSE-RENT-ALLOWANCE");
            assertThat(fact.supposed()).isEqualTo(Money.of("960000"));
            assertThat(fact.withoutMoney()).isEqualTo(outcome(OLD, "292500", "288600", "0"));
            assertThat(fact.withMoney()).isEqualTo(outcome(OLD, "292500", "226200", "200000"));
            assertThat(fact.taxAtStake()).isEqualTo(Money.of("66300"));
            assertThat(fact.putAsideForNothing()).isEqualTo(Money.ZERO);
            assertThat(fact.mistakes()).isNotEmpty();
        });
    }

    @Test
    void weighFacts_whenPaymentsMayAlreadyBeMade_countsTheMoneyPutAsideForNothing() {
        // Given / When — the rent entered, so today's plan is the old regime with 2,00,000 put aside
        List<WeighedFact> facts = OPTIMISER.weighFacts(renting("960000"), Set.of(), EVERYTHING, List.of());

        // Then — 1,50,000 already invested leaves only the 50,000 to pay, and the other way about; the regime stays, so no tax is at stake.
        // Without money: 14,00,000 → 2,32,500 → 2,41,800, and 15,00,000 → 2,62,500 → 2,73,000. Health cover changes nothing to do
        assertThat(facts).extracting(WeighedFact::rule).containsExactly("DED-SCHEDULE-XV", "DED-NPS-OWN");
        assertThat(facts).extracting(WeighedFact::taxAtStake).containsOnly(Money.ZERO);
        assertThat(facts).extracting(WeighedFact::putAsideForNothing).containsExactly(Money.of("150000"), Money.of("50000"));
        assertThat(facts.getFirst().withoutMoney()).isEqualTo(outcome(OLD, "241800", "241800", "0"));
        assertThat(facts.getFirst().withMoney()).isEqualTo(outcome(OLD, "226200", "226200", "50000"));
        assertThat(facts.getLast().withoutMoney()).isEqualTo(outcome(OLD, "273000", "273000", "0"));
    }

    @Test
    void weighFacts_whenPartOfTheCeilingIsEntered_supposesOnlyTheRest() {
        // Given — 1,00,000 already entered; the new regime, which allows the deduction nothing, would leave the whole 1,50,000 as room
        EngineInputs plain = renting("960000");
        EngineInputs inputs = new EngineInputs(plain.taxYear(), plain.regime(), plain.temporal(), plain.entered().withQualifyingPayments(
                List.of(new QualifyingPayment(new ComponentCode("TUITION_FEES"), Money.of("100000")))), plain.assessee(), plain.family(),
                plain.ledgers(), plain.elections(), plain.capitalGains(), plain.filing());

        // When
        List<WeighedFact> facts = OPTIMISER.weighFacts(inputs, Set.of(), EVERYTHING, List.of());

        // Then
        assertThat(facts).extracting(WeighedFact::rule).containsExactly("DED-NPS-OWN", "DED-SCHEDULE-XV");
        assertThat(facts).extracting(WeighedFact::supposed).containsOnly(Money.of("50000"));
        assertThat(facts).extracting(WeighedFact::putAsideForNothing).containsOnly(Money.of("50000"));
    }

    @Test
    void weighFacts_whenReportedIncomeMovesTheRegimeBack_putsTheTaxAtStakeFirst() {
        // Given — rent of 9,55,000 exempts 7,95,000. Old: 15,55,000 → 2,79,000 → 2,90,160, 2,340 below the new
        EngineInputs inputs = renting("955000");

        // When — 75,000 of interest: taxed at 25 % in the new regime, up to 24,00,000, and at 30 % in the old
        List<WeighedFact> facts = OPTIMISER.weighFacts(inputs, Set.of(), EnumSet.of(RoomFamily.DEDUCTIONS), interest("75000"));

        // Then — new 3,00,000 → 3,12,000, old 3,01,500 → 3,13,560: 1,560 at stake, ranked before 1,50,000 put aside for nothing
        assertThat(facts).extracting(WeighedFact::rule).containsExactly("OS-INTEREST", "DED-SCHEDULE-XV", "DED-NPS-OWN");
        WeighedFact income = facts.getFirst();
        assertThat(income.kind()).isEqualTo(WeighedFact.Kind.INCOME);
        assertThat(income.withoutMoney()).isEqualTo(outcome(NEW, "313560", "312000", "0"));
        assertThat(income.withMoney()).isEqualTo(outcome(OLD, "251160", "251160", "200000"));
        assertThat(income.taxAtStake()).isEqualTo(Money.of("1560"));
    }

    @Test
    void weighFacts_whenTheYearIsOver_weighsWhatWasPaidWithNothingLeftToPutAside() {
        // Given / When — the day after the year ended: rent paid can still be entered, and nothing can be invested
        List<WeighedFact> facts = OPTIMISER.weighFacts(renting("0", LocalDate.of(2027, 4, 1)), Set.of(), EVERYTHING, List.of());

        // Then
        assertThat(facts).singleElement().satisfies(fact -> {
            assertThat(fact.kind()).isEqualTo(WeighedFact.Kind.RENT);
            assertThat(fact.withMoney()).isEqualTo(outcome(OLD, "292500", "288600", "0"));
            assertThat(fact.taxAtStake()).isEqualTo(Money.of("3900"));
        });
    }

    @Test
    void weighFacts_whenEverythingIsSettled_weighsNothing() {
        // When / Then
        assertThat(OPTIMISER.weighFacts(renting("0"), Set.of(), EnumSet.noneOf(RoomFamily.class), List.of())).isEmpty();
    }
}
