package com.thiru.wealthlens.tax.engine.golden;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.input.AccommodationProvider;
import com.thiru.wealthlens.tax.engine.input.AllowanceUse;
import com.thiru.wealthlens.tax.engine.input.CarEngine;
import com.thiru.wealthlens.tax.engine.input.DisabledTransportClaim;
import com.thiru.wealthlens.tax.engine.input.EmployerAccommodation;
import com.thiru.wealthlens.tax.engine.input.EmployerFund;
import com.thiru.wealthlens.tax.engine.input.EmployerFundContribution;
import com.thiru.wealthlens.tax.engine.input.EmployerKind;
import com.thiru.wealthlens.tax.engine.input.EmployerVehicle;
import com.thiru.wealthlens.tax.engine.input.Employment;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.Journey;
import com.thiru.wealthlens.tax.engine.input.JourneyMode;
import com.thiru.wealthlens.tax.engine.input.LeaveAtRetirement;
import com.thiru.wealthlens.tax.engine.input.MedicalTreatmentAbroad;
import com.thiru.wealthlens.tax.engine.input.OfficialUseRecord;
import com.thiru.wealthlens.tax.engine.input.RetirementEntry;
import com.thiru.wealthlens.tax.engine.input.RetirementFundHistory;
import com.thiru.wealthlens.tax.engine.input.RetirementPayment;
import com.thiru.wealthlens.tax.engine.input.SalaryComponent;
import com.thiru.wealthlens.tax.engine.input.StatutoryEntitlement;
import com.thiru.wealthlens.tax.engine.input.Tenancy;
import com.thiru.wealthlens.tax.engine.input.VehicleOwner;
import com.thiru.wealthlens.tax.engine.input.VehicleUse;
import com.thiru.wealthlens.tax.engine.node.ComponentPartitionNode;
import com.thiru.wealthlens.tax.engine.node.EmployerContributionNode;
import com.thiru.wealthlens.tax.engine.node.ExemptionNode;
import com.thiru.wealthlens.tax.engine.node.GrossSalaryNode;
import com.thiru.wealthlens.tax.engine.node.MedicalTreatmentAbroadNode;
import com.thiru.wealthlens.tax.engine.node.MonetarySalaryIncomeNode;
import com.thiru.wealthlens.tax.engine.node.PerquisiteNode;
import com.thiru.wealthlens.tax.engine.node.RetirementNode;
import com.thiru.wealthlens.tax.engine.node.SalaryBaseNode;
import com.thiru.wealthlens.tax.engine.node.SalaryDeductionNode;
import com.thiru.wealthlens.tax.engine.node.SalaryIncomeBeforeTravelNode;
import com.thiru.wealthlens.tax.engine.node.SalaryIncomeNode;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeRegistry;
import com.thiru.wealthlens.tax.engine.pipeline.PipelineRunner;
import com.thiru.wealthlens.tax.engine.pipeline.SalaryBases;
import com.thiru.wealthlens.tax.engine.rules.definition.TransportDisability;
import com.thiru.wealthlens.tax.engine.rules.generated.ComponentCodes;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleIds;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.regime.PipelineSpec;
import com.thiru.wealthlens.tax.engine.rules.regime.RegimeSpec;
import com.thiru.wealthlens.tax.engine.rules.temporal.DateRange;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The salary head end to end on the shipped pack — its own components, no fixtures (D-094, D-096): the
 * partition, gross salary, the salary bases, the deductions and income under "Salaries", as a salaried person's entries reach them. Each figure is
 * added up by hand from the entries below and the statutory amounts, ₹75,000 (S2 s.19(1) Table Sl. 2(a)) and
 * ₹50,000 (Sl. 2(b)).
 *
 * <p>One employment: basic 6,00,000; dearness allowance 60,000; house rent allowance 2,40,000; professional tax
 * paid 2,500.
 */
class SalaryHeadPipelineTest {

    private static final GoldenCaseRunner RUNNER = new GoldenCaseRunner();
    private static final RegimeCode NEW_TAX_REGIME = new RegimeCode("NEW_TAX_REGIME");
    private static final RegimeCode FIRST_SCHEDULE_RATES = new RegimeCode("FIRST_SCHEDULE_RATES");
    private static final NodeRegistry SALARY_HEAD = NodeRegistry.of(List.of(
            new ComponentPartitionNode(), new EmployerContributionNode(), new GrossSalaryNode(), new SalaryBaseNode(), new ExemptionNode(), new MonetarySalaryIncomeNode(), new PerquisiteNode(),
            new RetirementNode(), new SalaryDeductionNode(), new SalaryIncomeBeforeTravelNode(),
            new MedicalTreatmentAbroadNode(), new SalaryIncomeNode()));
    private static final List<RuleId> BASES = List.of(
            RuleIds.SAL_SALARY_FOR_HRA,
            RuleIds.SAL_SALARY_FOR_GRATUITY,
            RuleIds.SAL_SALARY_FOR_EMPLOYER_PENSION,
            RuleIds.SAL_SALARY_FOR_EMPLOYEE_PENSION);

    private static PipelineRunner.Result run(int year, RegimeCode regime, boolean termsIncludeDearnessAllowance) {
        return run(year, regime, termsIncludeDearnessAllowance, List.of(), List.of(), List.of());
    }

    private static PipelineRunner.Result run(
            int year, RegimeCode regime, boolean termsIncludeDearnessAllowance, List<Tenancy> tenancies) {
        return run(year, regime, termsIncludeDearnessAllowance, tenancies, List.of(), List.of());
    }

    private static PipelineRunner.Result run(int year, RegimeCode regime, boolean termsIncludeDearnessAllowance,
            List<Tenancy> tenancies, List<Journey> journeys) {
        return run(year, regime, termsIncludeDearnessAllowance, tenancies, journeys, List.of());
    }

    private static PipelineRunner.Result run(int year, RegimeCode regime, boolean termsIncludeDearnessAllowance,
            List<Tenancy> tenancies, List<Journey> journeys, List<AllowanceUse> allowanceUses) {
        return run(year, regime, termsIncludeDearnessAllowance, tenancies, journeys, allowanceUses, Optional.empty());
    }

    private static PipelineRunner.Result run(int year, RegimeCode regime, boolean termsIncludeDearnessAllowance,
            List<Tenancy> tenancies, List<Journey> journeys, List<AllowanceUse> allowanceUses,
            Optional<DisabledTransportClaim> disabledTransport) {
        return run(year, regime, termsIncludeDearnessAllowance,
                new Entries(tenancies, journeys, allowanceUses, disabledTransport, List.of(), List.of(),
                        EmployerKind.OTHER, List.of(), List.of(), List.of(), List.of(), Optional.empty()));
    }

    /** What a case enters beyond the base pay. */
    private record Entries(List<Tenancy> tenancies, List<Journey> journeys, List<AllowanceUse> allowanceUses,
            Optional<DisabledTransportClaim> disabledTransport, List<SalaryComponent> otherPay,
            List<RetirementPayment> retirementPayments, EmployerKind employerKind,
            List<EmployerAccommodation> accommodations, List<MedicalTreatmentAbroad> medicalTreatmentAbroad,
            List<EmployerVehicle> vehicles, List<EmployerFundContribution> employerContributions,
            Optional<RetirementFundHistory> retirementFundHistory) {
    }

    private static PipelineRunner.Result run(int year, RegimeCode regime, boolean termsIncludeDearnessAllowance,
            Entries entries) {
        TaxYearId taxYear = TaxYearId.of(year);
        RulePack pack = RUNNER.pack(taxYear);
        RegimeSpec shipped = pack.regimes().get(regime);
        RegimeSpec salaryHead = new RegimeSpec(shipped.code(), shipped.displayName(), shipped.provision1961(),
                shipped.provision2025(), shipped.appliesTo(), shipped.rateTable(), shipped.disallowances(),
                shipped.eligibility(), shipped.election(), shipped.lifecycle(), shipped.isDefault(),
                new PipelineSpec(List.of(NodeIds.INPUTS_COMPONENTS, NodeIds.SALARY_BASE, NodeIds.SALARY_EXEMPTIONS,
                        NodeIds.SALARY_RETIREMENT, NodeIds.SALARY_MONETARYINCOME, NodeIds.SALARY_PERQUISITES,
                        NodeIds.EMPLOYER_CONTRIB_CHARGES, NodeIds.SALARY_GROSS, NodeIds.SALARY_DEDUCTIONS, NodeIds.SALARY_INCOMEBEFORETRAVEL, NodeIds.SALARY_MEDICALTRAVEL,
                        NodeIds.SALARY_INCOME)),
                shipped.provenance());
        List<SalaryComponent> pay = new ArrayList<>(List.of(
                new SalaryComponent(ComponentCodes.BASIC, Money.of("600000")),
                new SalaryComponent(ComponentCodes.DEARNESS_ALLOWANCE, Money.of("60000")),
                new SalaryComponent(ComponentCodes.HRA, Money.of("240000")),
                new SalaryComponent(ComponentCodes.PROFESSIONAL_TAX, Money.of("2500"))));
        if (!entries.journeys().isEmpty()) {
            pay.add(new SalaryComponent(ComponentCodes.LTA, Money.of("30000")));
        }
        if (!entries.allowanceUses().isEmpty()) {
            pay.add(new SalaryComponent(ComponentCodes.CONVEYANCE_ALLOWANCE, Money.of("20000")));
        }
        if (entries.disabledTransport().isPresent()) {
            pay.add(new SalaryComponent(ComponentCodes.TRANSPORT_ALLOWANCE_DISABLED, Money.of("50000")));
        }
        pay.addAll(entries.otherPay());
        Employment employment = new Employment(pay, termsIncludeDearnessAllowance, entries.employerKind(), false, Optional.empty());
        EngineInputs plain = NodeHarness.plainTaxpayer();
        EngineInputs inputs = new EngineInputs(taxYear, regime,
                TemporalContext.forTaxYear(taxYear, LocalDate.of(year, 9, 21)), new EnteredFacts(List.of(employment), entries.tenancies(), entries.journeys(),
                        entries.allowanceUses(), entries.disabledTransport(), entries.retirementPayments(),
                        entries.accommodations(), entries.medicalTreatmentAbroad(), entries.vehicles(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), entries.employerContributions(), entries.retirementFundHistory(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), Optional.empty(), Optional.empty(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), Optional.empty(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of()),
                plain.assessee(), plain.family(), plain.ledgers(), plain.elections(), plain.capitalGains(),
                plain.filing());
        return PipelineRunner.run(SALARY_HEAD, pack, salaryHead, inputs);
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenPayAndProfessionalTaxAreEntered_grossSalaryIsThePayAlone(int year) {
        // When
        PipelineRunner.Result result = run(year, FIRST_SCHEDULE_RATES, true);

        // Then — 6,00,000 + 60,000 + 2,40,000 = 9,00,000; the 2,500 paid is not salary
        assertThat(result.valueOf(NodeIds.SALARY_GROSS)).isEqualTo(MoneyValue.of(Money.of("900000")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenTheTermsProvideForDearnessAllowance_everyBaseIsBasicAndDearnessAllowance(int year) {
        // When
        SalaryBases bases = (SalaryBases) run(year, FIRST_SCHEDULE_RATES, true).valueOf(NodeIds.SALARY_BASE);

        // Then — 6,00,000 + 60,000 = 6,60,000; HRA is one of "all other allowances"
        BASES.forEach(rule -> assertThat(bases.of(rule, 0)).isEqualTo(Money.of("660000")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenTheTermsAreSilent_everyBaseIsBasicAlone(int year) {
        // When
        SalaryBases bases = (SalaryBases) run(year, FIRST_SCHEDULE_RATES, false).valueOf(NodeIds.SALARY_BASE);

        // Then — 6,00,000
        BASES.forEach(rule -> assertThat(bases.of(rule, 0)).isEqualTo(Money.of("600000")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenOutsideTheNewRegime_deductsProfessionalTaxAndFiftyThousand(int year) {
        // When
        PipelineRunner.Result result = run(year, FIRST_SCHEDULE_RATES, true);

        // Then — 2,500 + the lesser of 50,000 and 9,00,000 = 52,500
        assertThat(result.valueOf(NodeIds.SALARY_DEDUCTIONS)).isEqualTo(MoneyValue.of(Money.of("52500")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenInTheNewRegime_deductsSeventyFiveThousandAlone(int year) {
        // When
        PipelineRunner.Result result = run(year, NEW_TAX_REGIME, true);

        // Then — the lesser of 75,000 and 9,00,000; no professional tax (s.202(2)(a)(iv))
        assertThat(result.valueOf(NodeIds.SALARY_DEDUCTIONS)).isEqualTo(MoneyValue.of(Money.of("75000")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenOutsideTheNewRegime_incomeUnderSalariesIsGrossLessBothDeductions(int year) {
        // When
        PipelineRunner.Result result = run(year, FIRST_SCHEDULE_RATES, true);

        // Then — 9,00,000 − 52,500 = 8,47,500
        assertThat(result.valueOf(NodeIds.SALARY_INCOME)).isEqualTo(MoneyValue.of(Money.of("847500")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenInTheNewRegime_incomeUnderSalariesIsGrossLessTheStandardDeduction(int year) {
        // When
        PipelineRunner.Result result = run(year, NEW_TAX_REGIME, true);

        // Then — 9,00,000 − 75,000 = 8,25,000
        assertThat(result.valueOf(NodeIds.SALARY_INCOME)).isEqualTo(MoneyValue.of(Money.of("825000")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenARentedHomeIsEnteredOutsideTheNewRegime_incomeFallsByTheHraExemption(int year) {
        // Given — rent 1,20,000 for the whole year; Bengaluru is listed only from TY 2026-27 (H-2)
        Tenancy home = new Tenancy(
                DateRange.between(LocalDate.of(year, 4, 1), LocalDate.of(year + 1, 3, 31)),
                year == 2025 ? "ANY_OTHER_PLACE" : "BENGALURU", false, Money.of("120000"));

        // When
        PipelineRunner.Result result = run(year, FIRST_SCHEDULE_RATES, true, List.of(home));

        // Then — HRA base 6,60,000: least of 2,40,000; 1,20,000 − 66,000 = 54,000; 40% or 50% of 6,60,000
        // → 54,000; income 9,00,000 − 54,000 − 52,500 = 7,93,500
        assertThat(result.valueOf(NodeIds.SALARY_EXEMPTIONS)).isEqualTo(MoneyValue.of(Money.of("54000")));
        assertThat(result.valueOf(NodeIds.SALARY_INCOME)).isEqualTo(MoneyValue.of(Money.of("793500")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenARentedHomeIsEnteredInTheNewRegime_exemptsNothing(int year) {
        // Given
        Tenancy home = new Tenancy(
                DateRange.between(LocalDate.of(year, 4, 1), LocalDate.of(year + 1, 3, 31)),
                "ANY_OTHER_PLACE", false, Money.of("120000"));

        // When
        PipelineRunner.Result result = run(year, NEW_TAX_REGIME, true, List.of(home));

        // Then — 9,00,000 − 75,000 = 8,25,000, as without the home
        assertThat(result.valueOf(NodeIds.SALARY_INCOME)).isEqualTo(MoneyValue.of(Money.of("825000")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenAJourneyOnLeaveIsClaimedOutsideTheNewRegime_incomeFallsByTheFareAdmitted(int year) {
        // Given — LTA 30,000 received; a rail journey in May: 18,000 spent, fare admitted 15,000
        Journey rail = new Journey(LocalDate.of(year, 5, 10), JourneyMode.RAIL_CONNECTED, Money.of("18000"),
                Optional.of(Money.of("15000")), Optional.empty(), List.of());

        // When
        PipelineRunner.Result result = run(year, FIRST_SCHEDULE_RATES, true, List.of(), List.of(rail));

        // Then — exempt 15,000; income 9,30,000 − 15,000 − 52,500 = 8,62,500
        assertThat(result.valueOf(NodeIds.SALARY_EXEMPTIONS)).isEqualTo(MoneyValue.of(Money.of("15000")));
        assertThat(result.valueOf(NodeIds.SALARY_INCOME)).isEqualTo(MoneyValue.of(Money.of("862500")));
    }

    @Test
    void run_whenAConveyanceAllowanceIsSpentInTheNewRegime2026_incomeFallsByWhatWasSpent() {
        // Given — conveyance 20,000 paid, 15,000 spent; the new regime keeps conveyance (D-101)
        AllowanceUse conveyance = AllowanceUse.spent(ComponentCodes.CONVEYANCE_ALLOWANCE, Money.of("15000"));

        // When
        PipelineRunner.Result result = run(2026, NEW_TAX_REGIME, true, List.of(), List.of(), List.of(conveyance));

        // Then — gross 9,20,000; exempt 15,000; deduction 75,000; income 8,30,000
        assertThat(result.valueOf(NodeIds.SALARY_EXEMPTIONS)).isEqualTo(MoneyValue.of(Money.of("15000")));
        assertThat(result.valueOf(NodeIds.SALARY_INCOME)).isEqualTo(MoneyValue.of(Money.of("830000")));
    }

    @Test
    void run_whenABlindEmployeesTransportAllowanceInTheNewRegime2025_incomeFallsByTheMonthlyLimit() {
        // Given — transport 50,000 paid for all twelve months; r.2BB(3) keeps Table Sl. 11 under s.115BAC (D-102)
        DisabledTransportClaim blind = new DisabledTransportClaim(TransportDisability.BLIND, 12, Optional.empty(),
                Optional.empty());

        // When
        PipelineRunner.Result result =
                run(2025, NEW_TAX_REGIME, true, List.of(), List.of(), List.of(), Optional.of(blind));

        // Then — gross 9,50,000; exempt 3,200 × 12 = 38,400; deduction 75,000; income 8,36,600
        assertThat(result.valueOf(NodeIds.SALARY_GROSS)).isEqualTo(MoneyValue.of(Money.of("950000")));
        assertThat(result.valueOf(NodeIds.SALARY_EXEMPTIONS)).isEqualTo(MoneyValue.of(Money.of("38400")));
        assertThat(result.valueOf(NodeIds.SALARY_INCOME)).isEqualTo(MoneyValue.of(Money.of("836600")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenVoluntaryRetirementAndNoticePayArePaidInTheNewRegime_onlyTheRetirementLimitComesOff(int year) {
        // Given — VRS 8,00,000 and notice pay 1,00,000 on leaving (D-103)
        List<SalaryComponent> leaving = List.of(new SalaryComponent(ComponentCodes.VRS_COMPENSATION, Money.of("800000")),
                new SalaryComponent(ComponentCodes.NOTICE_PAY, Money.of("100000")));

        // When
        PipelineRunner.Result result = run(year, NEW_TAX_REGIME, true, new Entries(List.of(), List.of(), List.of(),
                Optional.empty(), leaving,
                List.of(RetirementPayment.voluntaryRetirement(0, ComponentCodes.VRS_COMPENSATION, false)), EmployerKind.OTHER, List.of(), List.of(), List.of(), List.of(), Optional.empty()));

        // Then — gross 9,00,000 + 8,00,000 + 1,00,000 = 18,00,000; retirement 5,00,000; standard deduction 75,000;
        // income 12,25,000; notice pay taxed in full
        assertThat(result.valueOf(NodeIds.SALARY_GROSS)).isEqualTo(MoneyValue.of(Money.of("1800000")));
        assertThat(result.valueOf(NodeIds.SALARY_RETIREMENT)).isEqualTo(MoneyValue.of(Money.of("500000")));
        assertThat(result.valueOf(NodeIds.SALARY_INCOME)).isEqualTo(MoneyValue.of(Money.of("1225000")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenAGovernmentEmployeeHasAnEntertainmentAllowance_onlyTaxYear2025DeductsIt(int year) {
        // Given — a Government employee with an entertainment allowance of 10,000 (D-105)
        List<SalaryComponent> entertainment =
                List.of(new SalaryComponent(ComponentCodes.ENTERTAINMENT_ALLOWANCE, Money.of("10000")));

        // When
        PipelineRunner.Result result = run(year, FIRST_SCHEDULE_RATES, true, new Entries(List.of(), List.of(),
                List.of(), Optional.empty(), entertainment, List.of(), EmployerKind.GOVERNMENT, List.of(), List.of(), List.of(), List.of(), Optional.empty()));

        // Then — gross 9,10,000 both years. TY 2025-26: 2,500 + 50,000 + least of 6,00,000 ÷ 5 and 5,000 = 57,500,
        // income 8,52,500 (1961 s.16(ii)); TY 2026-27: 52,500, income 8,57,500 — the 2025 Act has no such deduction
        assertThat(result.valueOf(NodeIds.SALARY_GROSS)).isEqualTo(MoneyValue.of(Money.of("910000")));
        assertThat(result.valueOf(NodeIds.SALARY_DEDUCTIONS))
                .isEqualTo(MoneyValue.of(Money.of(year == 2025 ? "57500" : "52500")));
        assertThat(result.valueOf(NodeIds.SALARY_INCOME))
                .isEqualTo(MoneyValue.of(Money.of(year == 2025 ? "852500" : "857500")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenAPrivateEmployeeRetiresWithLeaveEncashmentInTheNewRegime_theLeastOfItsLimbsComesOff(int year) {
        // Given — leave encashment 8,00,000 paid; employer's leave salary at credit 9,00,000, average 1,00,000 (D-106)
        List<SalaryComponent> leave = List.of(new SalaryComponent(ComponentCodes.LEAVE_ENCASHMENT, Money.of("800000")));
        RetirementPayment encashment = RetirementPayment.otherLeaveEncashment(0, ComponentCodes.LEAVE_ENCASHMENT,
                new LeaveAtRetirement(LocalDate.of(year, 6, 30), Money.of("900000"), Money.of("100000")));

        // When
        PipelineRunner.Result result = run(year, NEW_TAX_REGIME, true, new Entries(List.of(), List.of(),
                List.of(), Optional.empty(), leave, List.of(encashment), EmployerKind.OTHER, List.of(), List.of(), List.of(), List.of(), Optional.empty()));

        // Then — gross 9,00,000 + 8,00,000 = 17,00,000; least of 8,00,000, 9,00,000, 10,00,000, 25,00,000 = 8,00,000;
        // standard deduction 75,000; income 8,25,000
        assertThat(result.valueOf(NodeIds.SALARY_RETIREMENT)).isEqualTo(MoneyValue.of(Money.of("800000")));
        assertThat(result.valueOf(NodeIds.SALARY_INCOME)).isEqualTo(MoneyValue.of(Money.of("825000")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenAWorkmanIsRetrenched_theNotifiedLimitComesOffOutsideTheNewRegime(int year) {
        // Given — retrenchment compensation 8,00,000; the employer's figure under the statute 6,00,000 (D-109)
        List<SalaryComponent> retrenchment =
                List.of(new SalaryComponent(ComponentCodes.RETRENCHMENT_COMPENSATION, Money.of("800000")));
        RetirementPayment compensation = RetirementPayment.statutory(0, ComponentCodes.RETRENCHMENT_COMPENSATION,
                RetirementEntry.RETRENCHMENT, new StatutoryEntitlement(LocalDate.of(year, 12, 15), Money.of("600000")));

        // When
        PipelineRunner.Result result = run(year, FIRST_SCHEDULE_RATES, true, new Entries(List.of(), List.of(),
                List.of(), Optional.empty(), retrenchment, List.of(compensation), EmployerKind.OTHER, List.of(), List.of(), List.of(), List.of(), Optional.empty()));

        // Then — gross 17,00,000; retirement least of 8,00,000, 6,00,000, 5,00,000 = 5,00,000; deductions 2,500 +
        // 50,000; income 17,00,000 − 5,00,000 − 52,500 = 11,47,500
        assertThat(result.valueOf(NodeIds.SALARY_RETIREMENT)).isEqualTo(MoneyValue.of(Money.of("500000")));
        assertThat(result.valueOf(NodeIds.SALARY_INCOME)).isEqualTo(MoneyValue.of(Money.of("1147500")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenTheEmployerProvidesAHome_grossSalaryRisesByItsValueInEveryRegime(int year) {
        // Given — owned, city above forty lakh, all year, rent 24,000 paid (D-111)
        EmployerAccommodation home = new EmployerAccommodation(0, AccommodationProvider.EMPLOYER_OWNED,
                DateRange.between(LocalDate.of(year, 4, 1), LocalDate.of(year + 1, 3, 31)),
                Optional.of(5_000_000), Optional.empty(), Money.of("24000"), Optional.empty(),
                TaxYearId.of(year), Optional.empty());

        // When
        PipelineRunner.Result result = run(year, NEW_TAX_REGIME, true, new Entries(List.of(), List.of(), List.of(),
                Optional.empty(), List.of(), List.of(), EmployerKind.OTHER, List.of(home), List.of(), List.of(), List.of(), Optional.empty()));

        // Then — pay 9,00,000 (basic 6,00,000 + DA 60,000 + HRA 2,40,000); the accommodation salary counts basic and
        // HRA but not DA (it does not count for retirement here): 8,40,000; 10% = 84,000 less 24,000 = 60,000;
        // gross 9,60,000
        assertThat(result.valueOf(NodeIds.SALARY_PERQUISITES)).isEqualTo(MoneyValue.of(Money.of("60000")));
        assertThat(result.valueOf(NodeIds.SALARY_GROSS)).isEqualTo(MoneyValue.of(Money.of("960000")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenTheEmployerPaysForTreatmentAbroadAboveTheThreshold_incomeUnderSalariesRisesInTheNewRegime(int year) {
        // Given — treatment and stay 6,00,000 of which the Reserve Bank permitted 5,00,000; travel 1,50,000 (D-112)
        MedicalTreatmentAbroad claim = new MedicalTreatmentAbroad(
                0, Money.of("600000"), Money.of("150000"), Money.of("500000"), 1);

        // When
        PipelineRunner.Result result = run(year, NEW_TAX_REGIME, true, new Entries(List.of(), List.of(), List.of(),
                Optional.empty(), List.of(), List.of(), EmployerKind.OTHER, List.of(), List.of(claim), List.of(), List.of(), Optional.empty()));

        // Then — before the travel 9,00,000 − 75,000 = 8,25,000, above 8,00,000, so the travel is salary: 6,00,000
        // − 5,00,000 = 1,00,000, plus 1,50,000 = 2,50,000; income 8,25,000 + 2,50,000 = 10,75,000
        assertThat(result.valueOf(NodeIds.SALARY_INCOMEBEFORETRAVEL)).isEqualTo(MoneyValue.of(Money.of("825000")));
        assertThat(result.valueOf(NodeIds.SALARY_MEDICALTRAVEL)).isEqualTo(MoneyValue.of(Money.of("250000")));
        assertThat(result.valueOf(NodeIds.SALARY_INCOME)).isEqualTo(MoneyValue.of(Money.of("1075000")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenTheEmployerPaysForTreatmentAbroadAboveTheThreshold_incomeUnderSalariesRisesOutsideTheNewRegime(
            int year) {
        // Given — as above (D-112)
        MedicalTreatmentAbroad claim = new MedicalTreatmentAbroad(
                0, Money.of("600000"), Money.of("150000"), Money.of("500000"), 1);

        // When
        PipelineRunner.Result result = run(year, FIRST_SCHEDULE_RATES, true, new Entries(List.of(), List.of(),
                List.of(), Optional.empty(), List.of(), List.of(), EmployerKind.OTHER, List.of(), List.of(claim), List.of(), List.of(), Optional.empty()));

        // Then — before the travel 9,00,000 − 52,500 = 8,47,500, above 8,00,000; income 8,47,500 + 2,50,000
        // = 10,97,500
        assertThat(result.valueOf(NodeIds.SALARY_INCOME)).isEqualTo(MoneyValue.of(Money.of("1097500")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenInTheNewRegime_monetarySalaryIsPayLessTheStandardDeduction(int year) {
        // When
        PipelineRunner.Result result = run(year, NEW_TAX_REGIME, true);

        // Then — 9,00,000 − 75,000 = 8,25,000, no perquisite in it (D-113)
        assertThat(result.valueOf(NodeIds.SALARY_MONETARYINCOME)).isEqualTo(MoneyValue.of(Money.of("825000")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenOutsideTheNewRegime_monetarySalaryIsPayLessBothDeductions(int year) {
        // When
        PipelineRunner.Result result = run(year, FIRST_SCHEDULE_RATES, true);

        // Then — 9,00,000 − 2,500 − 50,000 = 8,47,500
        assertThat(result.valueOf(NodeIds.SALARY_MONETARYINCOME)).isEqualTo(MoneyValue.of(Money.of("847500")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenTheEmployerProvidesACar_grossSalaryRisesByItsValueInEveryRegime(int year) {
        // Given — partly official, not over 1.6 litres, employer runs it, with a chauffeur, all year (D-113)
        EmployerVehicle car = new EmployerVehicle(0, VehicleOwner.EMPLOYER_CAR, VehicleUse.PARTLY_OFFICIAL,
                Optional.of(CarEngine.ofCapacity(1500)), true, false, 12, Money.ZERO, Optional.empty(), Money.ZERO,
                OfficialUseRecord.none());

        // When
        PipelineRunner.Result result = run(year, NEW_TAX_REGIME, true, new Entries(List.of(), List.of(), List.of(),
                Optional.empty(), List.of(), List.of(), EmployerKind.OTHER, List.of(), List.of(), List.of(car), List.of(), Optional.empty()));

        // Then — monetary salary 8,25,000 exceeds 4,00,000; (5,000 + 3,000) × 12 = 96,000 or (1,800 + 900) × 12
        // = 32,400, on pay of 9,00,000
        assertThat(result.valueOf(NodeIds.SALARY_GROSS))
                .isEqualTo(MoneyValue.of(Money.of(year == 2026 ? "996000" : "932400")));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void run_whenEmployerContributionsExceedTheLimit_grossSalaryRisesByTheExcessAndItsAccretion(int year) {
        // Given — R13's example: 2,88,000 + 3,36,000 + 2,00,000 (D-126); PC1 + TP1 1,00,000, I 90,000, balances
        // 9,00,000 and 11,00,000 (D-127)
        List<EmployerFundContribution> contributions = List.of(
                new EmployerFundContribution(0, EmployerFund.RECOGNISED_PROVIDENT_FUND, Money.of("288000")),
                new EmployerFundContribution(0, EmployerFund.NOTIFIED_PENSION_SCHEME, Money.of("336000")),
                new EmployerFundContribution(0, EmployerFund.APPROVED_SUPERANNUATION_FUND, Money.of("200000")));

        // When
        PipelineRunner.Result result = run(year, NEW_TAX_REGIME, true, new Entries(List.of(), List.of(), List.of(),
                Optional.empty(), List.of(), List.of(), EmployerKind.OTHER, List.of(), List.of(), List.of(),
                contributions, Optional.of(new RetirementFundHistory(Money.of("60000"), Money.of("40000"),
                        Money.of("90000"), Money.of("900000"), Money.of("1100000")))));

        // Then — pay 9,00,000 + the employer's pension contribution 3,36,000 (s.16(k); D-140) + the excess 74,000
        // + (37,000 + 1,00,000) × 90,000 ÷ 10,00,000 = 12,330 → 13,22,330; TY 2025-26 adds the provident fund
        // contribution beyond 12% of basic 6,00,000 + DA 60,000: 2,88,000 − 79,200 = 2,08,800 → 15,31,130 (D-151)
        assertThat(result.valueOf(NodeIds.SALARY_GROSS))
                .isEqualTo(MoneyValue.of(Money.of(year == 2025 ? "1531130" : "1322330")));
    }
}
