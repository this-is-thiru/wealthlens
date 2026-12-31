package com.thiru.wealthlens.tax.engine.node;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.BenefitArrangement;
import com.thiru.wealthlens.tax.engine.input.EmployerChildEducation;
import com.thiru.wealthlens.tax.engine.input.EmployerHouseholdBenefit;
import com.thiru.wealthlens.tax.engine.input.EmployerKind;
import com.thiru.wealthlens.tax.engine.input.Employment;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.HouseholdBenefitKind;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.pipeline.SalaryBases;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleIds;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.rules.registry.VerificationLevel;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.test.LockedInstruments;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Household services, utilities, education and carriers' journeys (S4 r.15(4) Table III; Rules 1962 r.3(3)–(6);
 * D-120). A benefit the employer provides is salary only for a specified employee (monetary salary over ₹4,00,000);
 * one meeting the employee's obligation, for everyone (OQ-10). Education's limit: ₹3,000 / one thousand rupees per
 * child per month.
 */
class HouseholdBenefitPerquisiteTest {

    private static final RegimeCode NEW_TAX_REGIME = new RegimeCode("NEW_TAX_REGIME");
    private static final String SPECIFIED = "900000";
    private static final String NOT_SPECIFIED = "400000";

    private static EmployerHouseholdBenefit benefit(HouseholdBenefitKind kind, BenefitArrangement arrangement,
            String amount, String recovered) {
        return new EmployerHouseholdBenefit(0, kind, arrangement, Money.of(amount), Money.of(recovered), false);
    }

    private static EmployerChildEducation child(String costPerMonth) {
        return new EmployerChildEducation(0, true, Money.of(costPerMonth), 12, Money.ZERO);
    }

    private static NodeResult run(int year, String monetaryIncome, List<EmployerHouseholdBenefit> benefits,
            List<EmployerChildEducation> children) {
        TaxYearId taxYear = TaxYearId.of(year);
        RulePack pack = new ClasspathRulePackProvider(
                        "rulepacks", Set.of(taxYear), new JsonPackAssembler(LockedInstruments.of(taxYear)))
                .load(taxYear);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        EngineInputs inputs = new EngineInputs(taxYear, NEW_TAX_REGIME,
                TemporalContext.forTaxYear(taxYear, LocalDate.of(year, 9, 21)),
                new EnteredFacts(List.of(new Employment(List.of(), true, EmployerKind.OTHER, false, Optional.empty())),
                        List.of(), List.of(), List.of(), Optional.empty(), List.of(), List.of(), List.of(), List.of(),
                        List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), benefits, children, List.of(), List.of(), Optional.empty(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), Optional.empty(), Optional.empty(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), Optional.empty(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of()),
                plain.assessee(), plain.family(), plain.ledgers(), plain.elections(), plain.capitalGains(),
                plain.filing());
        return NodeHarness.with(pack)
                .regime(NEW_TAX_REGIME)
                .inputs(inputs)
                .given(NodeIds.SALARY_BASE, new SalaryBases(Map.of(RuleIds.SAL_SALARY_FOR_ACCOM, List.of(Money.ZERO))))
                .given(NodeIds.SALARY_EXEMPTIONS, MoneyValue.of(Money.ZERO))
                .given(NodeIds.SALARY_MONETARYINCOME, MoneyValue.of(Money.of(monetaryIncome)))
                .run(new PerquisiteNode());
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void evaluate_whenTheEmployerProvidesAGardenerToASpecifiedEmployee_isTheSalaryLessThePayment(int year) {
        // When
        NodeResult result = run(year, SPECIFIED, List.of(benefit(HouseholdBenefitKind.SERVICES,
                BenefitArrangement.EMPLOYER_PROVIDED, "120000", "20000")), List.of());

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("100000")));
        assertThat(result.trace().getFirst().provenance().verificationLevel()).isEqualTo(VerificationLevel.SOURCE_CHECKED);
    }

    @Test
    void evaluate_whenTheEmployerProvidesAGardenerToOneWhoIsNotSpecified_isNil() {
        // When — 4,00,000 does not exceed 4,00,000
        NodeResult result = run(2026, NOT_SPECIFIED, List.of(benefit(HouseholdBenefitKind.SERVICES,
                BenefitArrangement.EMPLOYER_PROVIDED, "120000", "20000")), List.of());

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.ZERO));
        assertThat(result.trace().getFirst().rule()).isEqualTo(RuleIds.PERQ_SPECIFIED_EMPLOYEE);
    }

    @Test
    void evaluate_whenTheEmployerPaysTheEmployeesOwnServant_isSalaryForAnyone() {
        // When — s.17(1)(f): the employee's obligation, met
        NodeResult result = run(2026, NOT_SPECIFIED, List.of(benefit(HouseholdBenefitKind.SERVICES,
                BenefitArrangement.EMPLOYEE_OBLIGATION_MET, "120000", "20000")), List.of());

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("100000")));
    }

    @Test
    void evaluate_whenUtilitiesAreSupplied_isTheAmountPaidOrTheManufacturingCost() {
        // When — 36,000 to the agency; 10,000 units at ₹4.50 from the employer's plant
        NodeResult agency = run(2026, SPECIFIED, List.of(benefit(HouseholdBenefitKind.UTILITY_FROM_OUTSIDE_AGENCY,
                BenefitArrangement.EMPLOYER_PROVIDED, "36000", "0")), List.of());
        NodeResult ownPlant = run(2026, SPECIFIED, List.of(benefit(
                HouseholdBenefitKind.UTILITY_FROM_EMPLOYER_RESOURCES, BenefitArrangement.EMPLOYER_PROVIDED, "45000",
                "0")), List.of());

        // Then
        assertThat(agency.value()).isEqualTo(MoneyValue.of(Money.of("36000")));
        assertThat(ownPlant.value()).isEqualTo(MoneyValue.of(Money.of("45000")));
    }

    @Test
    void evaluate_whenEducationFeesArePaid_isTheExpenditureWithNoLimit() {
        // When
        NodeResult result = run(2026, SPECIFIED, List.of(benefit(HouseholdBenefitKind.EDUCATION_FEES,
                BenefitArrangement.EMPLOYEE_OBLIGATION_MET, "120000", "0")), List.of());

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("120000")));
    }

    @Test
    void evaluate_whenAChildStudiesAtTheEmployersSchoolAtTwoThousandFiveHundred_isNilIn2026AndValuedIn2025() {
        // When — ₹2,500 a month: within ₹3,000; over one thousand rupees
        NodeResult within = run(2026, SPECIFIED, List.of(), List.of(child("2500")));
        NodeResult over = run(2025, SPECIFIED, List.of(), List.of(child("2500")));

        // Then — 2,500 × 12 = 30,000 in TY 2025-26
        assertThat(within.value()).isEqualTo(MoneyValue.of(Money.ZERO));
        assertThat(over.value()).isEqualTo(MoneyValue.of(Money.of("30000")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void evaluate_whenTheSchoolCostsMoreThanEitherLimit_isTheWholeValue(int year) {
        // When — ₹3,500 × 12, the whole, not the excess
        NodeResult result = run(year, SPECIFIED, List.of(), List.of(child("3500")));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("42000")));
    }

    @Test
    void evaluate_whenTheSchoolCostsExactlyTheLimit_isNil() {
        // When — "exceeds ₹3,000": at 3,000, nil
        NodeResult result = run(2026, SPECIFIED, List.of(), List.of(child("3000")));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.ZERO));
        assertThat(result.trace().getFirst().reason()).contains(new Reason(ReasonCodes.EDUCATION_WITHIN_LIMIT, Map.of("cost", new ReasonFact.MoneyFact(Money.of("3000")), "limit", new ReasonFact.MoneyFact(Money.of("3000")))));
    }

    @Test
    void evaluate_whenACarriersEmployeeTravelsFree_isThePublicFare() {
        // When
        NodeResult result = run(2026, SPECIFIED, List.of(benefit(HouseholdBenefitKind.CARRIER_TRAVEL,
                BenefitArrangement.EMPLOYER_PROVIDED, "8000", "0")), List.of());

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("8000")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void evaluate_whenAnAirlinesEmployeeTravelsFree_isRefusedAsNoRowValuesIt(int year) {
        // Given — PERQ-CARRIER-TRAVEL reaches a carrier that is not an airline or the railways (D-120 C4a, W-154b)
        EmployerHouseholdBenefit airline = new EmployerHouseholdBenefit(0, HouseholdBenefitKind.CARRIER_TRAVEL,
                BenefitArrangement.EMPLOYER_PROVIDED, Money.of("8000"), Money.ZERO, true);

        // When / Then
        assertThatThrownBy(() -> run(year, SPECIFIED, List.of(airline), List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no row of RS-PERQ-HOUSEHOLD")
                .hasMessageContaining("household.carrier.airline.or.railways=true");
    }

    /** Only PERQ-CARRIER-TRAVEL reads who the carrier is, so a utility carrying the fact is refused. */
    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void evaluate_whenAUtilityClaimsTheCarrierFact_isRefusedAsNoRowReadsIt(int year) {
        // Given
        EmployerHouseholdBenefit utility = new EmployerHouseholdBenefit(0,
                HouseholdBenefitKind.UTILITY_FROM_OUTSIDE_AGENCY, BenefitArrangement.EMPLOYER_PROVIDED,
                Money.of("8000"), Money.ZERO, true);

        // When / Then
        assertThatThrownBy(() -> run(year, SPECIFIED, List.of(utility), List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Household benefit 1: no row of RS-PERQ-HOUSEHOLD reads"
                        + " household.carrier.airline.or.railways for this item");
    }

    /**
     * Every kind with every arrangement the input allows, at 10,000 with nothing recovered, both years. The row is
     * Table III's serial for the kind (Sl. 1 services, Sl. 2 both utilities, Sl. 3(a) education fees, Sl. 4 a
     * carrier's journey). Employer-provided is a benefit or amenity, nil for an employee who is not specified, on
     * PERQ-SPECIFIED-EMPLOYEE; the employee's obligation met is salary for everyone (s.17(1)(c), (f); OQ-10).
     */
    @ParameterizedTest(name = "TY {0} {1} {2} monetary {3}")
    @MethodSource("householdPartition")
    void evaluate_whenEachKindAndArrangement_isValuedOnItsRowOrNilWhereTheEmployeeIsNotSpecified(int year,
            HouseholdBenefitKind kind, BenefitArrangement arrangement, String monetaryIncome, RuleId expectedRow,
            String expected) {
        // When
        NodeResult result = run(year, monetaryIncome, List.of(benefit(kind, arrangement, "10000", "0")), List.of());

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of(expected)));
        assertThat(result.trace()).singleElement().satisfies(line -> assertThat(line.rule()).isEqualTo(expectedRow));
    }

    private static Stream<Arguments> householdPartition() {
        Map<HouseholdBenefitKind, RuleId> rowByKind = Map.of(
                HouseholdBenefitKind.SERVICES, RuleIds.PERQ_SERVICES,
                HouseholdBenefitKind.UTILITY_FROM_OUTSIDE_AGENCY, RuleIds.PERQ_UTILITY,
                HouseholdBenefitKind.UTILITY_FROM_EMPLOYER_RESOURCES, RuleIds.PERQ_UTILITY,
                HouseholdBenefitKind.EDUCATION_FEES, RuleIds.PERQ_EDUCATION,
                HouseholdBenefitKind.CARRIER_TRAVEL, RuleIds.PERQ_CARRIER_TRAVEL);
        Set<HouseholdBenefitKind> employerOnly = Set.of(HouseholdBenefitKind.UTILITY_FROM_EMPLOYER_RESOURCES,
                HouseholdBenefitKind.CARRIER_TRAVEL);
        Stream.Builder<Arguments> cases = Stream.builder();
        for (int year : new int[] {2025, 2026}) {
            for (HouseholdBenefitKind kind : HouseholdBenefitKind.values()) {
                for (BenefitArrangement arrangement : BenefitArrangement.values()) {
                    if (employerOnly.contains(kind) && arrangement == BenefitArrangement.EMPLOYEE_OBLIGATION_MET) {
                        continue;
                    }
                    boolean gated = arrangement == BenefitArrangement.EMPLOYER_PROVIDED;
                    cases.add(Arguments.of(year, kind, arrangement, SPECIFIED, rowByKind.get(kind), "10000"));
                    cases.add(Arguments.of(year, kind, arrangement, NOT_SPECIFIED,
                            gated ? RuleIds.PERQ_SPECIFIED_EMPLOYEE : rowByKind.get(kind), gated ? "0" : "10000"));
                }
            }
        }
        return cases.build();
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void evaluate_whenAChildStudiesAtTheEmployersSchoolAndTheEmployeeIsNotSpecified_isNil(int year) {
        // When — ₹2,500 a month for 12 months, an employee whose monetary salary does not exceed 4,00,000
        NodeResult result = run(year, NOT_SPECIFIED, List.of(), List.of(child("2500")));

        // Then — provided by the employer, so gated (W-154b)
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.ZERO));
        assertThat(result.trace()).singleElement()
                .satisfies(line -> assertThat(line.rule()).isEqualTo(RuleIds.PERQ_SPECIFIED_EMPLOYEE));
    }

    @Test
    void construct_whenTheEmployersOwnSupplyIsEnteredAsTheEmployeesObligation_isRefused() {
        // When / Then
        assertThatThrownBy(() -> benefit(HouseholdBenefitKind.UTILITY_FROM_EMPLOYER_RESOURCES,
                        BenefitArrangement.EMPLOYEE_OBLIGATION_MET, "45000", "0"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("employer's own supply");
    }
}
