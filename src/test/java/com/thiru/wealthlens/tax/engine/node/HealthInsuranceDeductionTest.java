package com.thiru.wealthlens.tax.engine.node;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.FamilySnapshot;
import com.thiru.wealthlens.tax.engine.input.FamilySnapshot.Member;
import com.thiru.wealthlens.tax.engine.input.FamilySnapshot.Relationship;
import com.thiru.wealthlens.tax.engine.input.HealthPayment;
import com.thiru.wealthlens.tax.engine.input.HealthPaymentKind;
import com.thiru.wealthlens.tax.engine.pipeline.ComponentSet;
import com.thiru.wealthlens.tax.engine.pipeline.HeadsAfterSetOff;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.pipeline.OtherSourcesHead;
import com.thiru.wealthlens.tax.engine.pipeline.SalaryBases;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleIds;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.test.LockedInstruments;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * s.126 through {@link ChapterEightNode}, TY 2026-27 (S2 s.126, s.2(100); D-136). Figures by hand from the section's
 * limits; the assessee (born 1985) is not a senior citizen.
 */
class HealthInsuranceDeductionTest {

    private static final RegimeCode OLD = new RegimeCode("FIRST_SCHEDULE_RATES");
    private static final RegimeCode NEW = new RegimeCode("NEW_TAX_REGIME");
    private static final TaxYearId TY_2026 = TaxYearId.of(2026);

    /**
     * 0 father, 66 by 31-3-2027 and resident; 1 mother, 56; 2 a child not dependant; 3 father, 71, non-resident;
     * 4 spouse, 66 by 31-3-2027 and resident; 5 a dependant sibling; 6 mother, born 1-4-1967, 60 on 31-3-2027 and resident.
     */
    private static final FamilySnapshot FAMILY = new FamilySnapshot(List.of(
            member("m0", Relationship.PARENT, LocalDate.of(1960, 5, 1), false, true),
            member("m1", Relationship.PARENT, LocalDate.of(1970, 5, 1), false, true),
            member("m2", Relationship.CHILD, LocalDate.of(2000, 5, 1), false, true),
            member("m3", Relationship.PARENT, LocalDate.of(1955, 5, 1), false, false),
            member("m4", Relationship.SPOUSE, LocalDate.of(1960, 6, 1), false, true),
            member("m5", Relationship.SIBLING, LocalDate.of(1990, 5, 1), true, true),
            member("m6", Relationship.PARENT, LocalDate.of(1967, 4, 1), false, true)));

    private static Member member(String id, Relationship relationship, LocalDate born, boolean dependant, boolean resident) {
        return new Member(id, relationship, born, dependant, Optional.empty(), Optional.empty(), false, resident);
    }

    private static HealthPayment self(HealthPaymentKind kind, String amount) {
        return new HealthPayment(kind, true, List.of(), Money.of(amount), false, 1);
    }

    private static HealthPayment forYears(HealthPaymentKind kind, String amount, int years) {
        return new HealthPayment(kind, true, List.of(), Money.of(amount), false, years);
    }

    private static HealthPayment forMembers(HealthPaymentKind kind, String amount, String... members) {
        return new HealthPayment(kind, false, List.of(members), Money.of(amount), false, 1);
    }

    private static NodeResult run(RegimeCode regime, HealthPayment... payments) {
        return run(TY_2026, regime, payments);
    }

    private static NodeResult run(TaxYearId year, RegimeCode regime, HealthPayment... payments) {
        RulePack pack = new ClasspathRulePackProvider(
                        "rulepacks", Set.of(year), new JsonPackAssembler(LockedInstruments.of(year)))
                .load(year);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        EngineInputs inputs = new EngineInputs(year, regime,
                TemporalContext.forTaxYear(year, year.startsOn().plusMonths(5)),
                new EnteredFacts(List.of(), List.of(), List.of(), List.of(), Optional.empty(), List.of(), List.of(),
                        List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                        List.of(), List.of(), List.of(), List.of(), Optional.empty(), List.of(), List.of(), List.of(),
                        List.of(payments), List.of(), List.of(), List.of(), List.of(), Optional.empty(), Optional.empty(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), Optional.empty(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of()),
                plain.assessee(), FAMILY, plain.ledgers(), plain.elections(), plain.capitalGains(), plain.filing());
        return NodeHarness.with(pack).regime(regime).inputs(inputs)
                .given(NodeIds.GTI, Money.of("1000000"))
                .given(NodeIds.SETOFF, new HeadsAfterSetOff(Money.of("1000000"), Map.of()))
                .given(NodeIds.INPUTS_COMPONENTS, new ComponentSet(Map.of()))
                .given(NodeIds.SALARY_BASE, new SalaryBases(Map.of()))
                .given(NodeIds.OTHERSOURCES_INCOME, new OtherSourcesHead(Money.ZERO, Map.of()))
                .run(new ChapterEightNode());
    }

    @Test
    void evaluate_whenTaxYear2025PaymentsAreEntered_appliesSection80dsLimits() {
        // When — 1961 s.80D (D-145): own insurance 30,000 → 25,000; the senior father's 60,000 → 50,000
        NodeResult own = run(TaxYearId.of(2025), OLD, self(HealthPaymentKind.INSURANCE_PREMIUM, "30000"));
        NodeResult seniorParent = run(TaxYearId.of(2025), OLD,
                forMembers(HealthPaymentKind.INSURANCE_PREMIUM, "60000", "m0"));

        // Then
        assertThat(own.value()).isEqualTo(MoneyValue.of(Money.of("25000")));
        assertThat(seniorParent.value()).isEqualTo(MoneyValue.of(Money.of("50000")));
    }

    @Test
    void evaluate_whenTaxYear2025CheckUpsAndAnUninsuredSeniorsMedicalAreEntered_allowsFiveThousandAndTheMedical() {
        // When — s.80D(2A): check-ups 4,000 + 3,000 within 5,000; (2)(d): the uninsured senior father's 40,000
        NodeResult result = run(TaxYearId.of(2025), OLD, self(HealthPaymentKind.PREVENTIVE_CHECKUP, "4000"),
                forMembers(HealthPaymentKind.PREVENTIVE_CHECKUP, "3000", "m1"),
                forMembers(HealthPaymentKind.MEDICAL_EXPENDITURE, "40000", "m0"));

        // Then — 5,000 + 40,000
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("45000")));
    }

    @Test
    void evaluate_whenATaxYear2025LumpSumCoversThreeYears_allowsAThird() {
        // When — s.80D(4A): 60,000 for three years, a third in each
        NodeResult result = run(TaxYearId.of(2025), OLD,
                new HealthPayment(HealthPaymentKind.INSURANCE_PREMIUM, true, List.of(), Money.of("60000"), false, 3));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("20000")));
    }

    @Test
    void evaluate_whenAGovernmentSchemeContributionCoversAParent_refuses() {
        // When / Then — s.126(2)(b) (1961 s.80D(2)(b)): a parent's sum is insurance or a check-up, no scheme (D-145);
        // DED-HEALTH-PARENTS does not reach a scheme contribution (W-156b1)
        assertThatThrownBy(() -> run(OLD, forMembers(HealthPaymentKind.GOVERNMENT_HEALTH_SCHEME, "20000", "m0")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(RuleIds.DED_HEALTH_PARENTS.value());
    }

    @Test
    void evaluate_whenAPremiumCoversASibling_isRefusedNamingBothBucketRows() {
        // When / Then — s.126(10)(b): family is the spouse and dependant children; a sibling is in neither bucket
        assertThatThrownBy(() -> run(OLD, forMembers(HealthPaymentKind.INSURANCE_PREMIUM, "10000", "m5")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(RuleIds.DED_HEALTH_FAMILY.value())
                .hasMessageContaining(RuleIds.DED_HEALTH_PARENTS.value());
    }

    @Test
    void evaluate_whenAGovernmentSchemeContributionCoversTheAssessee_fillsTheFamilysInsuranceLimb() {
        // When — s.126(2)(a): 30,000 against the family's insurance limit of 25,000
        NodeResult result = run(OLD, self(HealthPaymentKind.GOVERNMENT_HEALTH_SCHEME, "30000"));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("25000")));
        assertThat(result.trace()).extracting(TraceLine::rule).containsExactly(RuleIds.DED_HEALTH_FAMILY);
    }

    @Test
    void evaluate_whenAGovernmentSchemeContributionCoversASeniorSpouse_keepsTheTwentyFiveThousandLimit() {
        // When — s.126(8): the senior's 50,000 is for a sum paid for health insurance; a scheme contribution is not
        NodeResult result = run(OLD, forMembers(HealthPaymentKind.GOVERNMENT_HEALTH_SCHEME, "40000", "m4"));

        // Then — 25,000, under DED-HEALTH-FAMILY (D-145)
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("25000")));
        assertThat(result.trace()).extracting(TraceLine::rule).containsExactly(RuleIds.DED_HEALTH_FAMILY);
    }

    @Test
    void evaluate_whenTheAssesseesPremiumExceedsItsLimit_allowsTwentyFiveThousand() {
        // When — s.126(2)(a)
        NodeResult result = run(OLD, self(HealthPaymentKind.INSURANCE_PREMIUM, "30000"));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("25000")));
        assertThat(result.trace()).extracting(TraceLine::rule).containsExactly(RuleIds.DED_HEALTH_FAMILY);
    }

    @Test
    void evaluate_whenPremiumAndMedicalExpenditureTogetherExceedFifty_capsTheFamilyAtFiftyThousand() {
        // When — 25,000 (premium 30,000 capped) + 40,000 = 65,000; s.126(4): 50,000
        NodeResult result = run(OLD, self(HealthPaymentKind.INSURANCE_PREMIUM, "30000"),
                self(HealthPaymentKind.MEDICAL_EXPENDITURE, "40000"));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("50000")));
    }

    @Test
    void evaluate_whenASeniorResidentParentIsInsured_allowsUpToFiftyThousand() {
        // When — s.126(8)(a): 45,000 within 50,000
        NodeResult result = run(OLD, forMembers(HealthPaymentKind.INSURANCE_PREMIUM, "45000", "m0"));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("45000")));
        assertThat(result.trace()).extracting(TraceLine::rule).containsExactly(RuleIds.DED_HEALTH_PARENTS_SENIOR);
    }

    @Test
    void evaluate_whenAParentIsBornOnTheFirstOfApril_isASeniorCitizenThatYear() {
        // When — born 1-4-1967, 60 on 31-3-2027: an age is reached the day before its anniversary (Prabhu Dayal Sesma,
        // (1986) 4 SCC 59; W-439), so s.126(8)(a)'s 50,000 holds 45,000
        NodeResult result = run(OLD, forMembers(HealthPaymentKind.INSURANCE_PREMIUM, "45000", "m6"));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("45000")));
        assertThat(result.trace()).extracting(TraceLine::rule).containsExactly(RuleIds.DED_HEALTH_PARENTS_SENIOR);
    }

    @Test
    void evaluate_whenTheOlderParentIsNotResident_isNotASeniorCitizen() {
        // When — s.2(100): resident in India; 71 but non-resident, so 25,000
        NodeResult result = run(OLD, forMembers(HealthPaymentKind.INSURANCE_PREMIUM, "40000", "m3"));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("25000")));
    }

    @Test
    void evaluate_whenAnInsuredSeniorParentsMedicalExpenditureIsClaimed_isRefused() {
        // When / Then — s.126(7)
        assertThatThrownBy(() -> run(OLD, forMembers(HealthPaymentKind.INSURANCE_PREMIUM, "45000", "m0"),
                        forMembers(HealthPaymentKind.MEDICAL_EXPENDITURE, "10000", "m0")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(RuleIds.DED_HEALTH_INSURANCE_PAID.value());
    }

    @Test
    void evaluate_whenCheckupsExceedFiveThousand_splitsTheLimitInTheRatioClaimed() {
        // When — 4,000 for the assessee, 4,000 for the mother; s.126(3): 5,000, 2,500 each
        NodeResult result = run(OLD, self(HealthPaymentKind.PREVENTIVE_CHECKUP, "4000"),
                forMembers(HealthPaymentKind.PREVENTIVE_CHECKUP, "4000", "m1"));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("5000")));
        assertThat(result.trace()).filteredOn(line -> line.rule().equals(RuleIds.DED_HEALTH_FAMILY))
                .singleElement().satisfies(line -> assertThat(line.out()).isEqualTo(MoneyValue.of(Money.of("2500"))));
    }

    @Test
    void evaluate_whenAThreeYearPremiumIsPaidAtOnce_countsAThird() {
        // When — s.126(8)(b), (10): 60,000 × 1/3
        NodeResult result = run(OLD,
                new HealthPayment(HealthPaymentKind.INSURANCE_PREMIUM, true, List.of(), Money.of("60000"), false, 3));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("20000")));
    }

    @Test
    void evaluate_whenAPremiumIsPaidInCash_givesANilLineNamingTheCashRow() {
        // When — s.126(9): cash is allowed only for a check-up (W-196, D-412)
        NodeResult result = run(OLD,
                new HealthPayment(HealthPaymentKind.INSURANCE_PREMIUM, true, List.of(), Money.of("10000"), true, 1));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.ZERO));
        assertThat(result.trace()).singleElement().satisfies(line -> {
            assertThat(line.rule()).isEqualTo(RuleIds.DED_HEALTH_CASH_PERMITTED);
            assertThat(line.in()).isEqualTo(MoneyValue.of(Money.of("10000")));
            assertThat(line.out()).isEqualTo(MoneyValue.of(Money.ZERO));
            assertThat(line.limitedBy()).hasValueSatisfying(reason ->
                    assertThat(reason).contains(RuleIds.DED_HEALTH_CASH_PERMITTED.value()));
        });
    }

    @Test
    void evaluate_whenMedicalExpenditureIsPaidInCash_givesANilLineNamingTheCashRow() {
        // When — s.126(9)(a): cash for a check-up only (W-196, D-412)
        NodeResult result = run(OLD,
                new HealthPayment(HealthPaymentKind.MEDICAL_EXPENDITURE, true, List.of(), Money.of("10000"), true, 1));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.ZERO));
        assertThat(result.trace()).singleElement().satisfies(line -> {
            assertThat(line.rule()).isEqualTo(RuleIds.DED_HEALTH_CASH_PERMITTED);
            assertThat(line.in()).isEqualTo(MoneyValue.of(Money.of("10000")));
            assertThat(line.out()).isEqualTo(MoneyValue.of(Money.ZERO));
        });
    }

    @Test
    void evaluate_whenACashPremiumIsBarredAndACheckUpIsAllowed_deductsTheCheckUpOnly() {
        // When — the barred 10,000 counts for nothing, the 3,000 check-up within s.126(3)'s limit (W-196)
        NodeResult result = run(OLD,
                new HealthPayment(HealthPaymentKind.INSURANCE_PREMIUM, true, List.of(), Money.of("10000"), true, 1),
                self(HealthPaymentKind.PREVENTIVE_CHECKUP, "3000"));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("3000")));
        assertThat(result.trace()).filteredOn(line -> line.rule().equals(RuleIds.DED_HEALTH_CASH_PERMITTED))
                .singleElement().satisfies(line -> assertThat(line.out()).isEqualTo(MoneyValue.of(Money.ZERO)));
    }

    @Test
    void evaluate_whenACashPremiumCoversAnInsuredSeniorParentsMedicalExpenditureIsClaimed_stillRefuses() {
        // When / Then — s.126(7): an amount was paid, though not deductible (W-196, C3a)
        assertThatThrownBy(() -> run(OLD,
                        new HealthPayment(HealthPaymentKind.INSURANCE_PREMIUM, false, List.of("m0"), Money.of("45000"), true,
                                1),
                        forMembers(HealthPaymentKind.MEDICAL_EXPENDITURE, "10000", "m0")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(RuleIds.DED_HEALTH_INSURANCE_PAID.value());
    }

    @Test
    void evaluate_whenASchemeContributionIsPaidForTwoYears_countsItWholeAndSaysSo() {
        // When — s.126(8)(b) spreads only what is paid for health insurance; s.126(2)(a) the whole of the amount (W-207)
        NodeResult result = run(OLD, forYears(HealthPaymentKind.GOVERNMENT_HEALTH_SCHEME, "20000", 2));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("20000")));
        assertThat(result.trace()).filteredOn(line -> line.rule().equals(RuleIds.DED_HEALTH_SPREAD))
                .singleElement().satisfies(line -> {
                    assertThat(line.in()).isEqualTo(MoneyValue.of(Money.of("20000")));
                    assertThat(line.out()).isEqualTo(MoneyValue.of(Money.of("20000")));
                    assertThat(line.reason()).hasValueSatisfying(reason ->
                            assertThat(reason.code()).isEqualTo(ReasonCodes.HEALTH_COUNTED_WHOLE));
                });
    }

    @Test
    void evaluate_whenASchemeContributionIsPaidForTwoYearsIn2025_countsItWhole() {
        // When — 1961 s.80D(4A): "an insurance on the health", so not a scheme (W-207)
        NodeResult result = run(TaxYearId.of(2025), OLD, forYears(HealthPaymentKind.GOVERNMENT_HEALTH_SCHEME, "20000", 2));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("20000")));
    }

    @Test
    void evaluate_whenATenYearSchemeContributionExceedsTheLimit_stopsAtTheLimit() {
        // When — s.126(2)(a): 40,000 whole, up to 25,000
        NodeResult result = run(OLD, forYears(HealthPaymentKind.GOVERNMENT_HEALTH_SCHEME, "40000", 10));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("25000")));
    }

    @Test
    void evaluate_whenAPremiumAndASchemeContributionCoverSeveralYears_spreadsThePremiumOnly() {
        // When — 60,000 × 1/3 + 4,000
        NodeResult result = run(OLD, forYears(HealthPaymentKind.INSURANCE_PREMIUM, "60000", 3),
                forYears(HealthPaymentKind.GOVERNMENT_HEALTH_SCHEME, "4000", 2));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("24000")));
        assertThat(result.trace()).filteredOn(line -> line.rule().equals(RuleIds.DED_HEALTH_SPREAD)).hasSize(1);
    }

    @Test
    void evaluate_whenACheckupIsPaidForTwoYears_countsItWhole() {
        // When — s.126(3): 4,000 is within 5,000
        NodeResult result = run(OLD, forYears(HealthPaymentKind.PREVENTIVE_CHECKUP, "4000", 2));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("4000")));
    }

    @Test
    void evaluate_whenAnUninsuredSeniorParentsTreatmentIsPaidForTwoYears_countsItWhole() {
        // When — s.126(2)(d): 30,000 is within 50,000
        NodeResult result = run(OLD, new HealthPayment(HealthPaymentKind.MEDICAL_EXPENDITURE, false, List.of("m0"),
                Money.of("30000"), false, 2));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.of("30000")));
    }

    @Test
    void evaluate_whenASchemeContributionForTwoYearsIsPaidInTheNewRegime_givesOnlyTheNilLine() {
        // When — s.202(2)(a)(xii) keeps no part of s.126, so nothing is counted whole
        NodeResult result = run(NEW, forYears(HealthPaymentKind.GOVERNMENT_HEALTH_SCHEME, "20000", 2));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.ZERO));
        assertThat(result.trace()).singleElement()
                .satisfies(line -> assertThat(line.rule()).isEqualTo(RuleIds.DED_HEALTH_FAMILY));
    }

    @Test
    void evaluate_whenOnePremiumCoversASeniorAndANonSeniorParent_isRefused() {
        // When / Then — OQ-18
        assertThatThrownBy(() -> run(OLD, forMembers(HealthPaymentKind.INSURANCE_PREMIUM, "40000", "m0", "m1")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("OQ-18");
    }

    @Test
    void evaluate_whenAChildWhoIsNotADependantIsCovered_isRefused() {
        // When / Then — s.126(10)(b)
        assertThatThrownBy(() -> run(OLD, forMembers(HealthPaymentKind.INSURANCE_PREMIUM, "10000", "m2")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dependant");
    }

    @Test
    void evaluate_whenPaidInTheNewRegime_givesANilLine() {
        // When — s.202(2)(a)(xii) keeps no part of s.126
        NodeResult result = run(NEW, self(HealthPaymentKind.INSURANCE_PREMIUM, "30000"));

        // Then
        assertThat(result.value()).isEqualTo(MoneyValue.of(Money.ZERO));
        assertThat(result.trace()).singleElement()
                .satisfies(line -> assertThat(line.limitedBy()).hasValueSatisfying(reason -> assertThat(reason).startsWith("disallowed in the NEW_TAX_REGIME regime: ")
                        .endsWith("(" + RuleIds.REG_NEW_TAX_REGIME_NO_EXEMPTION + ")")));
    }
}
