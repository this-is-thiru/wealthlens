package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.AdditionalSalaryShare;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CarriedCapitalLoss;
import com.thiru.wealthlens.tax.engine.input.Declaration;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.FamilySnapshot;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.input.HouseOccupancy;
import com.thiru.wealthlens.tax.engine.input.HouseProperty;
import com.thiru.wealthlens.tax.engine.input.HousingLoan;
import com.thiru.wealthlens.tax.engine.input.IncomeOfAnother;
import com.thiru.wealthlens.tax.engine.input.LedgerSnapshot;
import com.thiru.wealthlens.tax.engine.input.LoanUse;
import com.thiru.wealthlens.tax.engine.input.OtherSourceItem;
import com.thiru.wealthlens.tax.engine.input.OtherSourceKind;
import com.thiru.wealthlens.tax.engine.node.ShippedNodes;
import com.thiru.wealthlens.tax.engine.pipeline.ComputationNode;
import com.thiru.wealthlens.tax.engine.pipeline.HousePropertyHead;
import com.thiru.wealthlens.tax.engine.rules.filing.FieldSource;
import com.thiru.wealthlens.tax.engine.rules.filing.FormVerdict;
import com.thiru.wealthlens.tax.engine.rules.filing.ItrSelection;
import com.thiru.wealthlens.tax.engine.rules.id.DeclarationCode;
import com.thiru.wealthlens.tax.engine.rules.id.ItrFormCode;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.ReturnKind;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.test.CapitalGainsHarness;
import com.thiru.wealthlens.tax.engine.test.Fixtures;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The form chosen for a computed return on the shipped packs (DR 21 I4, I8; W-091, D-653). The personas are DR 04's;
 * each answers every question of the year "no" (and nil agricultural income) unless a case says otherwise. The limits
 * themselves — ₹1,25,000, ₹5,000, ₹50 lakh, eighty years — are proven a rupee either side in {@code ItrForms2026Test}
 * and {@code ItrForms2025Test}; here the whole path from inputs to verdicts is.
 */
class ItrFormChoiceTest {

    private static final TaxYearId TY_2025_26 = TaxYearId.of(2025);
    private static final TaxYearId TY_2026_27 = TaxYearId.of(2026);
    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(TY_2025_26, TY_2026_27)));
    private static final TaxCalculator CALCULATOR = new TaxCalculator(LAW);
    private static final ReturnKind ORIGINAL_2026 = new ReturnKind("S263_1");
    private static final ReturnKind ORIGINAL_2025 = new ReturnKind("S139_1");
    private static final ReturnKind LATE_2025 = new ReturnKind("S139_4");

    /** The inputs with every question of their year answered: "no", nil, or as {@code overrides} says. */
    private static EngineInputs answered(EngineInputs inputs, Map<String, Declaration> overrides) {
        Map<DeclarationCode, Declaration> answers = new HashMap<>();
        LAW.declarations(inputs.taxYear()).forEach(question -> answers.put(new DeclarationCode(question.code()),
                overrides.getOrDefault(question.code(), "AMOUNT".equals(question.answerKind())
                        ? new Declaration.Amount(Money.ZERO) : new Declaration.YesNo(false))));
        return withAnswers(inputs, answers);
    }

    private static EngineInputs withAnswers(EngineInputs inputs, Map<DeclarationCode, Declaration> answers) {
        FilingFacts filed = inputs.filing();
        return new EngineInputs(inputs.taxYear(), inputs.regime(), inputs.temporal(), inputs.entered(),
                inputs.assessee(), inputs.family(), inputs.ledgers(), inputs.elections(), inputs.capitalGains(),
                new FilingFacts(filed.dueDate(), filed.furnishedOn(), filed.advanceTaxPaid(), filed.taxAtSource(),
                        filed.selfAssessmentPaid(), answers, Optional.empty(), filed.revisedReturn()));
    }

    private static ItrFormChoice.Verdict verdict(ItrFormChoice choice, String form) {
        return choice.verdicts().stream().filter(verdict -> verdict.form().equals(form)).findFirst().orElseThrow();
    }

    @Test
    void chooseForm_whenAPensionerHasInterestOnly_choosesItr1AndExcludesItr2() {
        // When — Anand: pension ₹6,00,000, interest ₹1,04,000, 62
        ItrFormChoice choice = CALCULATOR.chooseForm(answered(Fixtures.anand(), Map.of()), ORIGINAL_2026);

        // Then — T21-1: no bar triggered; ITR-2 excluded by r.164(4)
        assertThat(choice.form()).contains("ITR-1");
        assertThat(choice.message()).isEmpty();
        assertThat(verdict(choice, "ITR-1").reasons()).isEmpty();
        assertThat(verdict(choice, "ITR-1").displayName()).isEqualTo("SAHAJ (ITR-1)");
        assertThat(verdict(choice, "ITR-2").standing()).isEqualTo("EXCLUDED");
        assertThat(verdict(choice, "ITR-2").excludedBy()).contains("ITR-1");
        assertThat(choice.furnishing()).containsExactly("DIGITAL_SIGNATURE", "ELECTRONIC_VERIFICATION_CODE",
                "ELECTRONIC_WITH_ITR_V");
        assertThat(choice.taxYear()).isEqualTo("2026-27");
        assertThat(choice.returnKind()).isEqualTo("S263_1");
    }

    @Test
    void chooseForm_whenGainsAreShortTermAndLongTermOverTheLimit_choosesItr2NamingBoth() {
        // When — Ravi: long-term listed equity ₹1,50,000 and short-term ₹40,000
        ItrFormChoice choice = CALCULATOR.chooseForm(answered(Fixtures.ravi(), Map.of()), ORIGINAL_2026);

        // Then — T21-3, T21-4: r.164(2)(d) twice
        assertThat(choice.form()).contains("ITR-2");
        ItrFormChoice.Verdict itr1 = verdict(choice, "ITR-1");
        assertThat(itr1.standing()).isEqualTo("INELIGIBLE");
        assertThat(itr1.reasons()).hasSize(2);
        assertThat(verdict(choice, "ITR-2").standing()).isEqualTo("ELIGIBLE");
    }

    @Test
    void chooseForm_whenTotalIncomeExceedsFiftyLakh_namesTheBar() {
        // When — Meera: total income above ₹50,00,000, long-term gain ₹5,50,000
        ItrFormChoice choice = CALCULATOR.chooseForm(answered(Fixtures.meera(), Map.of()), ORIGINAL_2026);

        // Then
        assertThat(choice.form()).contains("ITR-2");
        assertThat(verdict(choice, "ITR-1").reasons())
                .contains("r.164(3)(k): has total income exceeding fifty lakh rupees");
    }

    @Test
    void chooseForm_whenTheSalariedPersonIsADirector_choosesItr2NamingTheBar() {
        // When — Priya, salary only, answering yes to r.164(3)(f)
        ItrFormChoice choice = CALCULATOR.chooseForm(
                answered(Fixtures.priya(), Map.of("DIRECTOR_IN_COMPANY", new Declaration.YesNo(true))), ORIGINAL_2026);

        // Then — T21-5's shape: one declaration closes ITR-1
        assertThat(choice.form()).contains("ITR-2");
        assertThat(verdict(choice, "ITR-1").reasons()).containsExactly("r.164(3)(f): is a director in any company");
    }

    @Test
    void chooseForm_whenTheYearsQuestionsAreUnanswered_choosesNoneAndAsksThem() {
        // When — C3a: Priya answers nothing
        ItrFormChoice choice = CALCULATOR.chooseForm(Fixtures.priya(), ORIGINAL_2026);

        // Then
        assertThat(choice.form()).isEmpty();
        assertThat(choice.furnishing()).isEmpty();
        assertThat(verdict(choice, "ITR-1").standing()).isEqualTo("UNDETERMINED");
        assertThat(verdict(choice, "ITR-1").unanswered()).contains("DIRECTOR_IN_COMPANY", "AGRICULTURAL_INCOME");
        assertThat(choice.message()).hasValueSatisfying(message -> assertThat(message)
                .startsWith("Answer AGRICULTURAL_INCOME, ASSETS_OUTSIDE_INDIA")
                .endsWith("to settle whether ITR-1 serves this return"));
    }

    @Test
    void chooseForm_whenTheReturnIsForTy2025_usesThatYearsForms() {
        // Given — T21-11: Priya's pay in TY 2025-26, under r.12 of the 1962 Rules (W-090d)
        EngineInputs priya = Fixtures.priya();
        EngineInputs earlier = new EngineInputs(TY_2025_26, priya.regime(),
                TemporalContext.forTaxYear(TY_2025_26, LocalDate.of(2025, 9, 21)), priya.entered(), priya.assessee(),
                priya.family(), priya.ledgers(), priya.elections(), priya.capitalGains(), priya.filing());

        // When
        ItrFormChoice choice = CALCULATOR.chooseForm(answered(earlier, Map.of()), ORIGINAL_2025);

        // Then
        assertThat(choice.form()).contains("ITR-1");
        assertThat(choice.taxYear()).isEqualTo("2025-26");
        assertThatThrownBy(() -> CALCULATOR.chooseForm(answered(earlier, Map.of()), ORIGINAL_2026))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("No form for 2025-26 serves the return kind S263_1; the year's kinds are"
                        + " [S139_1, S139_4, S139_5, S142_1_I, S148]");
    }

    /**
     * Anand in TY 2025-26 under the old regime with an own residence bought with a loan — ₹2,50,000 of interest — and a
     * short-term capital loss of ₹30,000 carried from TY 2023-24 that his year cannot absorb (W-093a C4a).
     */
    private static EngineInputs anandWithLosses() {
        EngineInputs base = anandOldRegimeFiling(LocalDate.of(2026, 7, 31));
        EnteredFacts e = base.entered();
        HouseProperty home = new HouseProperty(
                HouseOccupancy.OWN_RESIDENCE, Money.of("480000"), Money.ZERO,
                Money.ZERO, false, Money.ZERO, Rate.percent("100"), Money.ZERO,
                Optional.of(LocalDate.of(2024, 6, 1)), List.of(new HousingLoan(
                        LoanUse.ACQUISITION_OR_CONSTRUCTION, LocalDate.of(2022, 5, 1),
                        Money.of("250000"), Money.ZERO, Money.ZERO, true, false)));
        EnteredFacts withHome = new EnteredFacts(
                e.employments(), e.tenancies(), e.leaveTravel(), e.allowanceUses(), e.disabledTransport(),
                e.retirementPayments(), e.accommodations(), e.medicalTreatmentAbroad(), e.vehicles(), e.meals(), e.gifts(),
                e.loans(), e.expenseBenefits(), e.assetsLent(), e.assetsTransferred(), e.householdBenefits(),
                e.childEducation(), e.shareAllotments(), e.employerContributions(), e.retirementFundHistory(),
                e.recognisedFundInterest(), e.qualifyingPayments(), e.lifeInsurancePolicies(), e.healthPayments(),
                e.disabledDependantSupport(), e.specifiedDiseaseTreatment(), e.educationLoanInterest(),
                e.purposeLoanInterest(), e.agniveerCorpusFund(), e.rentDeclaration(), e.donations(), List.of(home),
                e.otherSourceItems(), e.providentFundAccounts(), e.giftsReceived(), e.businessTrustUnits(),
                e.lifePolicyReceipts(), e.claimedLifePolicies(), e.absorptionOrder(), e.houseReinvestments(), List.of(), e.lumpSumReceipts(), List.of(), List.of(), List.of(), List.of());
        LedgerSnapshot l = base.ledgers();
        LedgerSnapshot withLoss = new LedgerSnapshot(
                l.leaveTravelByBlock(), l.deductionAllowedIn(), l.retirementAllowedBefore(),
                l.housePropertyLossCarriedForward(), l.educationLoanInterestFirstYear(), Map.of(TaxYearId.of(2023),
                        new CarriedCapitalLoss(Money.of("30000"), Money.ZERO, Money.ZERO,
                                Money.ZERO, true)));
        return new EngineInputs(base.taxYear(), base.regime(), base.temporal(), withHome, base.assessee(), base.family(),
                withLoss, base.elections(), base.capitalGains(), base.filing());
    }

    @Test
    void chooseForm_whenAHousePropertyLossIsSetOffAndACapitalLossCarried_fillsTheSetOffLinesByHand() {
        // When
        ItrFormChoice choice = CALCULATOR.chooseForm(anandWithLosses(), ORIGINAL_2025);

        // Then — by hand from the 2025-26 rows: salary 6,00,000 − 50,000 = 5,50,000 (SAL-STANDARD-DEDUCTION-ANY-OTHER-CASE);
        // other sources 14,000 + 90,000; the own residence's interest 2,50,000 limited to 2,00,000
        // (HP-OWN-RESIDENCE-INTEREST-CAP), a loss set off whole (SETOFF-HOUSE-PROPERTY: least of the loss and 2,00,000);
        // gross total income 4,54,000; Chapter VI-A 40,000 + 50,000; total income 3,64,000. The capital loss still to
        // carry forward bars ITR-1 (r.12(1)(a)(iv)), so ITR-2 is chosen
        assertThat(choice.form()).contains("ITR-2");
        Map<String, String> expected = Map.ofEntries(Map.entry("SALARY_INCOME", "550000"),
                Map.entry("HOUSE_PROPERTY_INCOME", "-200000"), Map.entry("HOUSE_PROPERTY_INCOME_NIL_IF_LOSS", "0"),
                Map.entry("OTHER_SOURCES_INCOME_NIL_IF_LOSS", "104000"), Map.entry("HEADS_TOTAL", "654000"),
                Map.entry("SETOFF_CURRENT_YEAR", "200000"), Map.entry("BALANCE_AFTER_SETOFF", "454000"),
                Map.entry("GROSS_TOTAL_INCOME", "454000"), Map.entry("DEDUCTIONS_VI_A", "90000"),
                Map.entry("TOTAL_INCOME", "364000"));
        expected.forEach((code, rupees) -> assertThat(cell(choice, code).amount()).as(code).contains(Money.of(rupees)));
        assertThat(verdict(choice, "ITR-1").reasons()).isNotEmpty();
        // Schedule HP's group for the one property: an own residence, annual value nil, the interest allowed 2,00,000
        assertThat(choice.cells()).filteredOn(cell -> cell.path().startsWith("HP.1[1]."))
                .extracting(ItrFormChoice.Cell::path).contains("HP.1[1].e", "HP.1[1].h", "HP.1[1].k");
        assertThat(cellAt(choice, "HP.1[1].e").amount()).contains(Money.ZERO);
        assertThat(cellAt(choice, "HP.1[1].h").amount()).contains(Money.of("200000"));
        assertThat(cellAt(choice, "HP.1[1].k").amount()).contains(Money.of("-200000"));
        assertThat(choice.cells()).noneMatch(cell -> cell.path().startsWith("HP.1[2]."));
        // Schedule OS by kind: savings 14,000 at 1b(i), deposits 90,000 at 1b(ii), 1b and 1 their sum
        Map<String, String> os = Map.of("OS.1b.i", "14000", "OS.1b.ii", "90000", "OS.1b", "104000", "OS.1", "104000",
                "OS.6", "104000");
        os.forEach((path, rupees) -> assertThat(cellAt(choice, path).amount()).as(path).contains(Money.of(rupees)));
        // Schedule CYLA (W-093a Q4a): the declared order takes salaries first (SETOFF-ACROSS-HEADS 2025-26), so the
        // 2,00,000 comes off 5,50,000 of salary; other sources stand whole. BFLA: nothing brought forward is set off,
        // so its total is 3,50,000 + 1,04,000 = 4,54,000, the gross total income
        Map<String, String> cyla = Map.ofEntries(Map.entry("CYLA.i.2", "200000"), Map.entry("CYLA.ii.1", "550000"),
                Map.entry("CYLA.ii.2", "200000"), Map.entry("CYLA.ii.4", "350000"), Map.entry("CYLA.x.1", "104000"),
                Map.entry("CYLA.x.2", "0"), Map.entry("CYLA.x.4", "104000"), Map.entry("CYLA.xiii.2", "200000"),
                Map.entry("CYLA.xiv.2", "0"), Map.entry("BFLA.xii.2", "0"), Map.entry("BFLA.xiii.3", "454000"),
                Map.entry("CFL.xi.3", "0"));
        cyla.forEach((path, rupees) -> assertThat(cellAt(choice, path).amount()).as(path).contains(Money.of(rupees)));
        // B-TI 6 reads the SET_OFF lines only: the row's MEASURE line for the amount allowed is the same 2,00,000 (D-658);
        // nothing brought forward is set off, the capital loss having no gain to absorb it
        assertThat(cell(choice, "SETOFF_BROUGHT_FORWARD").unavailableBecause()).contains("None of"
                + " [SETOFF-CARRIED-BUSINESS, SETOFF-CARRIED-CAPITAL-GAINS, SETOFF-CARRIED-HOUSE-PROPERTY, SETOFF-CARRIED-SPECULATION] (SET_OFF lines) applied in this run");
    }

    /** A listed equity share sold on NSE on 1 November 2025, STT paid both sides, no charges entered. */
    private static CapitalGainsInput.Bucket listedEquitySold(String consideration,
            String cost, LocalDate acquired) {
        return listedEquitySold(consideration, cost, acquired, LocalDate.of(2025, 11, 1));
    }

    /** A listed equity share sold on NSE on {@code soldOn}, STT paid both sides, no charges entered. */
    private static CapitalGainsInput.Bucket listedEquitySold(String consideration,
            String cost, LocalDate acquired, LocalDate soldOn) {
        CapitalGainsInput.BucketFacts facts =
                new CapitalGainsInput.BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE",
                        Optional.empty(), acquired, soldOn,
                        CapitalGainsInput.SideVenue.UNRECORDED,
                        new CapitalGainsInput.SideVenue(Optional.of("NSE"), Optional.empty()), Map.of(),
                        Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        return new CapitalGainsInput.Bucket(Money.of(consideration), Money.of(cost),
                List.of(), facts, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    @ParameterizedTest(name = "furnished {0}, revised {1}, as {2}: {3} carried, {4} lines saying it is lost")
    @CsvSource({"2026-07-31, , S139_1, 60000, 0", "2026-08-01, , S139_4, 0, 1",
        // Revised, the loss stays the first return's to carry (W-631)
        "2026-07-20, 2027-01-10, S139_5, 60000, 0", "2026-08-01, 2027-01-10, S139_5, 0, 1"})
    void chooseForm_whenTheYearEndsInACapitalLoss_choosesItr2AndCarriesItOnlyFromAReturnInTime(LocalDate furnishedOn,
            LocalDate revisedOn, String kind, String carried, int lost) {
        // Given — Priya in TY 2025-26, a short-term sale alone: 2,40,000 for 3,00,000, held from 1-6-2025
        EngineInputs priya = answered(Fixtures.priya(), Map.of());
        EngineInputs selling = new EngineInputs(TY_2025_26, priya.regime(),
                TemporalContext.forTaxYear(TY_2025_26, LocalDate.of(2025, 12, 1)), priya.entered(), priya.assessee(), priya.family(),
                priya.ledgers(), priya.elections(),
                CapitalGainsHarness.inputOf(listedEquitySold("240000", "300000", LocalDate.of(2025, 6, 1))),
                new FilingFacts(LocalDate.of(2026, 7, 31), Optional.of(furnishedOn), List.of(), Money.ZERO, List.of(), Map.of(),
                        Optional.empty(), Optional.ofNullable(revisedOn)
                                .map(day -> new FilingFacts.RevisedReturn(day, priya.regime()))));

        // When
        ItrFormChoice choice = CALCULATOR.chooseForm(answered(selling, Map.of()), new ReturnKind(kind));
        ComputedTax tax = CALCULATOR.compute(answered(selling, Map.of()));

        // Then — a loss is no long-term gain within ITR-1's limit, carried or not (r.12(1)(a)(iv)); Schedule CFL holds what is carried
        // (1961 s.80: only from a return in time)
        assertThat(choice.form()).contains("ITR-2");
        assertThat(cellAt(choice, "CFL.xi.4").amount()).contains(Money.of(carried));
        assertThat(tax.workings().trace()).filteredOn(step -> step.rule().equals("SETOFF-CARRIED-CAPITAL-GAINS")).hasSize(lost)
                .allSatisfy(step -> assertThat(step.out()).contains(Money.ZERO));
    }

    @Test
    void chooseForm_whenEquityIsSoldAndABroughtForwardLossAbsorbed_fillsScheduleCgByHand() {
        // Given — Priya in TY 2025-26: a short-term sale (3,00,000 for 2,40,000, held from 1-6-2025) and a long-term one
        // (5,00,000 for 3,00,000, held from 1-4-2023), with a short-term loss of 30,000 carried from TY 2023-24
        EngineInputs priya = answered(Fixtures.priya(), Map.of());
        LedgerSnapshot l = priya.ledgers();
        EngineInputs selling = new EngineInputs(TY_2025_26, priya.regime(),
                TemporalContext.forTaxYear(TY_2025_26, LocalDate.of(2025, 12, 1)), priya.entered(), priya.assessee(),
                priya.family(), new LedgerSnapshot(l.leaveTravelByBlock(),
                        l.deductionAllowedIn(), l.retirementAllowedBefore(), l.housePropertyLossCarriedForward(),
                        l.educationLoanInterestFirstYear(), Map.of(TaxYearId.of(2023),
                                new CarriedCapitalLoss(Money.of("30000"), Money.ZERO,
                                        Money.ZERO, Money.ZERO, true))),
                priya.elections(), CapitalGainsHarness.inputOf(
                        listedEquitySold("300000", "240000", LocalDate.of(2025, 6, 1)),
                        listedEquitySold("500000", "300000", LocalDate.of(2023, 4, 1))),
                priya.filing());

        // When
        ItrFormChoice choice = CALCULATOR.chooseForm(answered(selling, Map.of()), ORIGINAL_2025);

        // Then — a short-term gain bars ITR-1; A2: 3,00,000 − 2,40,000 = 60,000; B3 (s.112A): 5,00,000 − 3,00,000 =
        // 2,00,000; A9 60,000, B12 2,00,000, C1 2,60,000; the carried short-term loss set off against the short-term
        // gain (s.74): B-TI 8 is 30,000
        assertThat(choice.form()).contains("ITR-2");
        Map<String, String> expected = Map.ofEntries(Map.entry("CG.A2.a", "300000"), Map.entry("CG.A2.b.i", "240000"),
                Map.entry("CG.A2.b.iii", "0"), Map.entry("CG.A2.b.iv", "240000"), Map.entry("CG.A2.c", "60000"),
                Map.entry("CG.A2.e", "60000"), Map.entry("CG.A9", "60000"), Map.entry("CG.B3.a", "200000"),
                Map.entry("CG.B3.c", "200000"), Map.entry("CG.B12", "200000"), Map.entry("CG.C1", "260000"),
                Map.entry("CG.A5.a.iii", "0"), Map.entry("CG.B8.e", "0"), Map.entry("B-TI.8", "30000"));
        expected.forEach((path, rupees) -> assertThat(cellAt(choice, path).amount()).as(path).contains(Money.of(rupees)));
        assertThat(cellAt(choice, "CG.A2.b.ii").unavailableBecause()).isPresent();
        // Schedule BFLA: the carried short-term loss of 30,000 comes off the 20% short-term row (s.74)
        Map<String, String> bfla = Map.of("CYLA.iv.1", "60000", "CYLA.iv.4", "60000", "CYLA.viii.1", "200000",
                "BFLA.iii.1", "60000", "BFLA.iii.2", "30000", "BFLA.iii.3", "30000", "BFLA.vii.3", "200000",
                "BFLA.xii.2", "30000");
        bfla.forEach((path, rupees) -> assertThat(cellAt(choice, path).amount()).as(path).contains(Money.of(rupees)));
        // Schedule CG F (W-323 C1a): the 30,000 set off leaves BFLA 3iii at 30,000 against 60,000 of gains, in no period
        // the form names, so row 1 is not split; the long-term sale of 1 November falls in 16/9 to 15/12
        assertThat(cellAt(choice, "CG.F.1.iii").unavailableBecause()).hasValueSatisfying(reason -> assertThat(reason)
                .startsWith("A loss was set off against these gains"));
        Map<String, String> accrual = Map.of("CG.F.5.i", "0", "CG.F.5.ii", "0", "CG.F.5.iii", "200000", "CG.F.5.iv", "0",
                "CG.F.5.v", "0");
        accrual.forEach((path, rupees) -> assertThat(cellAt(choice, path).amount()).as(path).contains(Money.of(rupees)));
    }

    @Test
    void chooseForm_whenGainsAndDividendsAriseThroughTheYear_fillsTheAccrualTablesByPeriod() {
        // Given — Priya in TY 2025-26, nothing carried: short-term sales of 3,00,000 for 2,50,000 (10 May 2025) and
        // 1,30,000 for 1,00,000 (20 January 2026), a long-term one of 5,00,000 for 3,00,000 (1 August 2025); dividends of
        // 10,000 (5 September 2025) and 20,000 (20 March 2026), and a buy-back dividend of 5,000 (1 July 2025)
        EngineInputs priya = answered(Fixtures.priya(), Map.of());
        EngineInputs selling = new EngineInputs(TY_2025_26, priya.regime(),
                TemporalContext.forTaxYear(TY_2025_26, LocalDate.of(2026, 3, 31)),
                priya.entered().withOtherSourceItems(List.of(
                        received(OtherSourceKind.DIVIDEND, "10000", LocalDate.of(2025, 9, 5)),
                        received(OtherSourceKind.DIVIDEND, "20000", LocalDate.of(2026, 3, 20)),
                        received(OtherSourceKind.DEEMED_DIVIDEND, "5000", LocalDate.of(2025, 7, 1)))),
                priya.assessee(), priya.family(), priya.ledgers(), priya.elections(),
                CapitalGainsHarness.inputOf(
                        listedEquitySold("300000", "250000", LocalDate.of(2025, 4, 2), LocalDate.of(2025, 5, 10)),
                        listedEquitySold("130000", "100000", LocalDate.of(2025, 6, 1), LocalDate.of(2026, 1, 20)),
                        listedEquitySold("500000", "300000", LocalDate.of(2023, 4, 1), LocalDate.of(2025, 8, 1))),
                priya.filing());

        // When
        ItrFormChoice choice = CALCULATOR.chooseForm(answered(selling, Map.of()), ORIGINAL_2025);

        // Then — CG F row 1: 50,000 up to 15/6 and 30,000 in 16/12 to 15/3, adding to BFLA 3iii's 80,000; row 5: 2,00,000
        // in 16/6 to 15/9; row 3 holds nothing. OS 10 row 3a: 10,000 in 16/6 to 15/9 and 20,000 in 16/3 to 31/3; row 3b, the
        // buy-back dividend now at 1a(iii) (C4a), 5,000 in 16/6 to 15/9
        assertThat(choice.form()).contains("ITR-2");
        Map<String, String> expected = Map.ofEntries(Map.entry("CG.F.1.i", "50000"), Map.entry("CG.F.1.ii", "0"),
                Map.entry("CG.F.1.iii", "0"), Map.entry("CG.F.1.iv", "30000"), Map.entry("CG.F.1.v", "0"),
                Map.entry("CG.F.3.i", "0"), Map.entry("CG.F.5.i", "0"), Map.entry("CG.F.5.ii", "200000"),
                Map.entry("CG.F.5.iii", "0"), Map.entry("BFLA.iii.3", "80000"), Map.entry("OS.10.3a.i", "0"),
                Map.entry("OS.10.3a.ii", "10000"), Map.entry("OS.10.3a.v", "20000"), Map.entry("OS.10.3b.ii", "5000"),
                Map.entry("OS.10.3b.i", "0"), Map.entry("OS.1a.i", "30000"), Map.entry("OS.1a.iii", "5000"),
                Map.entry("OS.1a", "35000"));
        expected.forEach((path, rupees) -> assertThat(cellAt(choice, path).amount()).as(path).contains(Money.of(rupees)));
        assertThat(cellAt(choice, "OS.1a.ii").unavailableBecause()).hasValueSatisfying(reason -> assertThat(reason)
                .startsWith("A dividend u/s 2(22)(e), a loan or advance to a shareholder"));
        assertThat(cellAt(choice, "CG.F.2,4,6,7").unavailableBecause()).isPresent();
        assertThat(cellAt(choice, "OS.10.1,2,4-10").unavailableBecause()).isPresent();
    }

    private static IncomeOfAnother childReceipt(OtherSourceKind kind, String amount, LocalDate on) {
        return new IncomeOfAnother(IncomeOfAnother.Relation.MINOR_CHILD, Optional.empty(), Optional.of("child"),
                received(kind, amount, on));
    }

    private static ItrFormChoice childReturn(IncomeOfAnother... entries) {
        return familyReturn(inTy2025(Fixtures.salaried("2400000", "0", List.of(), Optional.empty())),
                "FIRST_SCHEDULE_RATES", true, entries);
    }

    private static ItrFormChoice familyReturn(EngineInputs paid, String regime, boolean director, IncomeOfAnother... entries) {
        FamilySnapshot.Member child = new FamilySnapshot.Member("child", FamilySnapshot.Relationship.CHILD,
                LocalDate.of(2015, 3, 1), true, Optional.empty(), Optional.empty(), false, true);
        EngineInputs parent = new EngineInputs(paid.taxYear(), new RegimeCode(regime), paid.temporal(),
                paid.entered().withIncomeOfOthers(List.of(entries)), paid.assessee(), new FamilySnapshot(List.of(child,
                        new FamilySnapshot.Member("second", FamilySnapshot.Relationship.CHILD, LocalDate.of(2016, 4, 1),
                                true, Optional.empty(), Optional.empty(), false, true))),
                paid.ledgers(), paid.elections(), paid.capitalGains(), paid.filing());
        return CALCULATOR.chooseForm(answered(parent, Map.of("DIRECTOR_IN_COMPANY", new Declaration.YesNo(director))), ORIGINAL_2025);
    }

    @Test
    void chooseForm_whenChildInterestIsExemptInPart_reportsOnlyTheBalanceInScheduleOs() {
        // Given
        IncomeOfAnother interest = childReceipt(OtherSourceKind.OTHER_INTEREST, "60000", LocalDate.of(2025, 9, 5));

        // When
        ItrFormChoice choice = childReturn(interest);

        // Then — 60,000 less 1,500, with no expenses
        assertThat(cellAt(choice, "OS.1").amount()).contains(Money.of("58500"));
        assertThat(cellAt(choice, "OS.6").amount()).contains(Money.of("58500"));
    }

    @Test
    void chooseForm_whenExemptionSpansInterestAndDividend_keepsDividendPeriodsInStepWithScheduleOs() {
        // Given — entry order differs from date order
        IncomeOfAnother interest = childReceipt(OtherSourceKind.OTHER_INTEREST, "1000", LocalDate.of(2026, 3, 20));
        IncomeOfAnother first = childReceipt(OtherSourceKind.DIVIDEND, "10000", LocalDate.of(2025, 9, 5));
        IncomeOfAnother second = childReceipt(OtherSourceKind.DIVIDEND, "20000", LocalDate.of(2026, 3, 20));

        // When
        ItrFormChoice choice = childReturn(interest, first, second);

        // Then — the first 1,000 absorbs that much, leaving 500 against only the first dividend
        Map<String, String> expected = Map.of("OS.1", "29500", "OS.6", "29500", "OS.1a", "29500",
                "OS.10.3a.i", "0", "OS.10.3a.ii", "9500", "OS.10.3a.iii", "0", "OS.10.3a.iv", "0", "OS.10.3a.v", "20000");
        expected.forEach((path, rupees) -> assertThat(cellAt(choice, path).amount()).as(path).contains(Money.of(rupees)));
    }

    private static OtherSourceItem received(OtherSourceKind kind, String rupees,
            LocalDate on) {
        return new OtherSourceItem(kind, Money.of(rupees), Money.ZERO, Money.ZERO,
                Money.ZERO, false, Optional.of(on), Money.ZERO);
    }

    @Test
    void chooseForm_whenTheRegimeIsNotTheYears_refusesNamingIt() {
        // Given
        EngineInputs priya = answered(Fixtures.priya(), Map.of());
        EngineInputs unknown = new EngineInputs(priya.taxYear(), new RegimeCode("SYN_NO_SUCH_REGIME"), priya.temporal(),
                priya.entered(), priya.assessee(), priya.family(), priya.ledgers(), priya.elections(), priya.capitalGains(),
                priya.filing());

        // When / Then
        assertThatThrownBy(() -> CALCULATOR.chooseForm(unknown, ORIGINAL_2026))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The tax year has no regime SYN_NO_SUCH_REGIME");
    }

    @Test
    void of_whenNoFormIsOpenAndNoneWaits_saysNoShippedFormServes() {
        // Given — C4a: both forms closed, as for business income, which the engine does not yet compute
        ItrSelection none = new ItrSelection(List.of(
                new FormVerdict(new ItrFormCode("ITR-1"), FormVerdict.Standing.INELIGIBLE, List.of("closed"), List.of(),
                        Optional.empty(), Set.of())), Optional.empty(), List.of());
        var forms = ShippedRulePacks.compile("rulepacks", Set.of(TY_2026_27))
                .load(TY_2026_27).itrForms();

        // When
        ItrFormChoice choice = ItrFormChoice.of(TY_2026_27, new RegimeCode("NEW_TAX_REGIME"), ORIGINAL_2026, none, forms,
                List.of(), List.of());

        // Then
        assertThat(choice.form()).isEmpty();
        assertThat(choice.message()).contains("No form shipped for 2026-27 serves this return; each form's reasons are"
                + " listed");
        assertThat(choice.verdicts()).singleElement().satisfies(verdict -> assertThat(verdict.reasons())
                .containsExactly("closed"));
    }
    /** A persona's inputs moved to TY 2025-26, the year whose forms carry schedules (W-092). */
    private static EngineInputs inTy2025(EngineInputs persona) {
        return new EngineInputs(TY_2025_26, persona.regime(),
                TemporalContext.forTaxYear(TY_2025_26, LocalDate.of(2025, 9, 21)), persona.entered(), persona.assessee(),
                persona.family(), persona.ledgers(), persona.elections(), persona.capitalGains(), persona.filing());
    }

    private static ItrFormChoice.Cell cellAt(ItrFormChoice choice, String path) {
        return choice.cells().stream().filter(cell -> cell.path().equals(path)).findFirst().orElseThrow();
    }

    private static ItrFormChoice.Cell cell(ItrFormChoice choice, String code) {
        return choice.cells().stream().filter(cell -> cell.cell().equals(code)).findFirst().orElseThrow();
    }

    /** Anand in TY 2025-26 with a short-term listed gain of 1,00,000 (3,00,000 sold, 2,00,000 cost) and net agricultural income. */
    private static ItrFormChoice anandWithAGainAndFarming(String netAgricultural) {
        EngineInputs anand = inTy2025(Fixtures.anand());
        EngineInputs selling = new EngineInputs(TY_2025_26, anand.regime(), TemporalContext.forTaxYear(TY_2025_26,
                LocalDate.of(2025, 12, 1)), anand.entered(), anand.assessee(), anand.family(), anand.ledgers(),
                anand.elections(), CapitalGainsHarness.inputOf(
                        listedEquitySold("300000", "200000", LocalDate.of(2025, 6, 1))), anand.filing());
        Declaration farming = new Declaration.Amount(Money.of(netAgricultural));
        return CALCULATOR.chooseForm(answered(selling, Map.of("AGRICULTURAL_INCOME", farming,
                "NET_AGRICULTURAL_INCOME", farming)), ORIGINAL_2025);
    }

    @Test
    void chooseForm_whenNetAgriculturalIncomeIsInTheRates_fillsTheFormsSplitByHand() {
        // Given — new regime: total income 6,29,000 (as below) + the gain 1,00,000 = 7,29,000; slab income 6,29,000
        // exceeds ₹4,00,000 (FA 2026 s.2(2) Table Sl. 4), net agricultural 2,00,000 exceeds ₹5,000.
        // X = tax(6,29,000 + 2,00,000) = 20,000 + 10% of 29,000 = 22,900; Y = tax(2,00,000 + 4,00,000) = 10,000;
        // the gain at 20% = 20,000; 2d = 22,900 + 20,000 − 10,000 = 32,900; B-TI 15 = 7,29,000 − 1,00,000 + 2,00,000
        // When
        ItrFormChoice choice = anandWithAGainAndFarming("200000");

        // Then
        assertThat(choice.form()).contains("ITR-2");
        Map<String, String> expected = Map.ofEntries(Map.entry("B-TTI.2a", "22900"), Map.entry("B-TTI.2b", "20000"),
                Map.entry("B-TTI.2c", "10000"), Map.entry("B-TTI.2d", "32900"), Map.entry("B-TI.12", "729000"),
                Map.entry("B-TI.13", "100000"), Map.entry("B-TI.14", "200000"), Map.entry("B-TI.15", "829000"),
                Map.entry("EI.2.iv", "200000"));
        expected.forEach((path, rupees) -> assertThat(cellAt(choice, path).amount()).as(path).contains(Money.of(rupees)));
        assertThat(cellAt(choice, "EI.2.i").unavailableBecause()).isPresent();
    }

    @Test
    void chooseForm_whenNetAgriculturalIncomeIsNil_readsTheRebateAsNilAndTaxesTheIncomeAlone() {
        // Given — as above with no agricultural income: 2a = tax(6,29,000) = 5% of 2,29,000 = 11,450;
        // 2c nil (no row applied: no integration, not a missing figure); 2d = 11,450 + 20,000 = 31,450
        // When
        ItrFormChoice choice = anandWithAGainAndFarming("0");

        // Then
        Map<String, String> expected = Map.ofEntries(Map.entry("B-TTI.2a", "11450"), Map.entry("B-TTI.2c", "0"),
                Map.entry("B-TTI.2d", "31450"), Map.entry("B-TI.14", "0"), Map.entry("B-TI.15", "629000"));
        expected.forEach((path, rupees) -> assertThat(cellAt(choice, path).amount()).as(path).contains(Money.of(rupees)));
    }

    @Test
    void chooseForm_whenAnandFilesTy2025_fillsItr1sCellsWithTheHandDerivedFigures() {
        // When — Anand: pension ₹6,00,000, interest ₹14,000 + ₹90,000, new regime, TY 2025-26
        ItrFormChoice choice = CALCULATOR.chooseForm(answered(inTy2025(Fixtures.anand()), Map.of()), ORIGINAL_2025);

        // Then — by hand from the 2025-26 rows: SAL-STANDARD-DEDUCTION-NEW-TAX-REGIME ₹75,000; RATE-SLAB-NEW-TAX-REGIME
        // nil to ₹4,00,000 then 5% → (6,29,000 − 4,00,000) × 5% = 11,450; REBATE-NEW-TAX-REGIME (ceiling ₹12,00,000,
        // limited to slab tax) takes all of it
        assertThat(choice.form()).contains("ITR-1");
        Map<String, String> expected = Map.ofEntries(Map.entry("SALARY_GROSS", "600000"),
                Map.entry("SALARY_EXEMPT_U10", "0"), Map.entry("SALARY_NET", "600000"),
                Map.entry("SALARY_DEDUCTIONS_16", "75000"), Map.entry("SALARY_STANDARD_DEDUCTION", "75000"),
                Map.entry("SALARY_INCOME", "525000"), Map.entry("OTHER_SOURCES_INCOME", "104000"),
                Map.entry("GROSS_TOTAL_INCOME", "629000"), Map.entry("TAX_REBATE_87A", "11450"),
                Map.entry("TAX_CESS", "0"), Map.entry("AMOUNT_PAYABLE", "0"), Map.entry("REFUND", "0"));
        expected.forEach((code, rupees) -> assertThat(cell(choice, code).amount()).as(code).contains(Money.of(rupees)));
        assertThat(cell(choice, "SALARY_GROSS").path()).isEqualTo("B1.i");
        assertThat(cell(choice, "SALARY_17_1").unavailableBecause()).hasValueSatisfying(reason -> assertThat(reason)
                .startsWith("Split gross salary between section 17(1) and section 17(3)"));
        assertThat(cell(choice, "SALARY_PROFESSIONAL_TAX").unavailableBecause())
                .contains("None of [SAL-TAX-ON-EMPLOYMENT] applied in this run");
    }

    @Test
    void chooseForm_whenOnePersonFilesEitherForm_showsEachSalaryCellAlikeAtEachFormsPath() {
        // Given — T21-14: Anand as he is (ITR-1), and as a director (ITR-2); the salary figures are the same
        ItrFormChoice itr1 = CALCULATOR.chooseForm(answered(inTy2025(Fixtures.anand()), Map.of()), ORIGINAL_2025);
        ItrFormChoice itr2 = CALCULATOR.chooseForm(answered(inTy2025(Fixtures.anand()),
                Map.of("DIRECTOR_IN_COMPANY", new Declaration.YesNo(true))), ORIGINAL_2025);

        // Then
        assertThat(itr2.form()).contains("ITR-2");
        for (String code : List.of("SALARY_GROSS", "SALARY_EXEMPT_U10", "SALARY_NET", "SALARY_DEDUCTIONS_16",
                "SALARY_STANDARD_DEDUCTION", "SALARY_INCOME")) {
            assertThat(cell(itr2, code).amount()).as(code).isEqualTo(cell(itr1, code).amount());
            assertThat(cell(itr2, code).label()).isEqualTo(cell(itr1, code).label());
        }
        assertThat(cell(itr1, "SALARY_GROSS").path()).isEqualTo("B1.i");
        assertThat(cell(itr2, "SALARY_GROSS").path()).isEqualTo("S.2");
        assertThat(cell(itr2, "SALARY_INCOME").schedule()).isEqualTo("S");
    }

    @Test
    void schedules_whenShipped_readOnlyNodesThePipelineProduces() {
        // Given — I21's node half, which a pack cannot check (it holds no node registry)
        Set<String> produced = ShippedNodes.all().stream().map(ComputationNode::produces).map(Object::toString)
                .collect(Collectors.toSet());
        var forms = ShippedRulePacks.compile("rulepacks", Set.of(TY_2025_26)).load(TY_2025_26).itrForms().values();

        // When
        List<String> read = forms.stream().flatMap(form -> form.schedules().stream())
                .flatMap(schedule -> schedule.fields().stream()).map(field -> field.cell().source())
                .filter(FieldSource.FromNodes.class::isInstance).map(FieldSource.FromNodes.class::cast)
                .flatMap(source -> source.nodes().stream()).map(Object::toString).distinct().toList();

        // Then
        assertThat(read).isNotEmpty();
        assertThat(produced).containsAll(read);
    }

    @Test
    void schedules_whenShipped_readOnlyKindsAndItemFiguresTheEngineReports() {
        // Given — the kinds OtherSourcesHead reports, and the figures each house property (D-658) and each sale (W-634) carries
        Set<String> kinds = new HashSet<>(Arrays.stream(
                OtherSourceKind.values()).map(Enum::name).toList());
        kinds.addAll(Set.of("PROVIDENT_FUND_INTEREST", "GIFTS", "BUSINESS_TRUST", "LIFE_POLICY"));
        Set<String> figures = Arrays.stream(
                HousePropertyHead.PropertyFigures.class.getRecordComponents())
                .map(RecordComponent::getName).filter(name -> !name.equals("position"))
                .collect(Collectors.toSet());
        Set<String> saleFigures = Set.of("received", "stampDutyValue", "consideration", "costOfAcquisition", "costOfImprovement",
                "transferExpenditure", "gain", "exemption", "gainAfterExemption", "indexedCost", "indexedImprovement", "indexedGain",
                "taxOnGain", "taxOnIndexedGain", "excessTax");
        var forms = ShippedRulePacks.compile("rulepacks", Set.of(TY_2025_26)).load(TY_2025_26).itrForms().values();
        List<FieldSource> sources = forms.stream().flatMap(form -> form.schedules().stream())
                .flatMap(schedule -> Stream.concat(schedule.fields().stream(),
                        schedule.groups().stream().flatMap(group -> group.fields().stream())))
                .map(field -> field.cell().source()).toList();

        // When / Then
        assertThat(sources.stream().filter(FieldSource.FromOtherSourceKinds.class::isInstance)
                .map(FieldSource.FromOtherSourceKinds.class::cast).flatMap(source -> source.kinds().stream()))
                .isNotEmpty().allMatch(kinds::contains);
        assertThat(forms.stream().flatMap(form -> form.schedules().stream()).flatMap(schedule -> schedule.groups().stream()))
                .isNotEmpty().allSatisfy(group -> assertThat(group.fields().stream().map(field -> field.cell().source())
                        .filter(FieldSource.FromItemFigure.class::isInstance).map(FieldSource.FromItemFigure.class::cast)
                        .map(FieldSource.FromItemFigure::figure)).isNotEmpty()
                        .isSubsetOf(switch (group.item()) {
                            case "HOUSE_PROPERTY" -> figures;
                            case "INCOME_OF_ANOTHER" -> Set.of("included");
                            default -> saleFigures;
                        }));
    }
    /** Anand in TY 2025-26 under the old regime, filing on {@code furnishedOn} for a due date of 31 July 2026. */
    private static EngineInputs anandOldRegimeFiling(LocalDate furnishedOn) {
        EngineInputs moved = answered(inTy2025(Fixtures.anand()), Map.of());
        FilingFacts filed = moved.filing();
        return new EngineInputs(moved.taxYear(), new RegimeCode("FIRST_SCHEDULE_RATES"), moved.temporal(), moved.entered(),
                moved.assessee(), moved.family(), moved.ledgers(), moved.elections(), moved.capitalGains(),
                new FilingFacts(LocalDate.of(2026, 7, 31), Optional.of(furnishedOn), List.of(), Money.ZERO, List.of(),
                        filed.declarations(), Optional.empty(), Optional.empty()));
    }

    @Test
    void chooseForm_whenAnandFilesTy2025_fillsItr1sPartDByHand() {
        // When — new regime: slab tax ₹11,450, all rebated (as above); nothing paid, nothing late
        ItrFormChoice choice = CALCULATOR.chooseForm(answered(inTy2025(Fixtures.anand()), Map.of()), ORIGINAL_2025);

        // Then — D1 is slab plus special rates (none), D3 = D1 − D2, D5 = D3 + D4, D11 = D5 + D7 + D8 + D9 + D10
        Map<String, String> expected = Map.of("TAX_ON_TOTAL_INCOME", "11450", "TAX_AFTER_REBATE", "0",
                "TAX_AND_CESS", "0", "TOTAL_TAX_FEE_AND_INTEREST", "0", "AMOUNT_PAYABLE", "0", "REFUND", "0");
        expected.forEach((code, rupees) -> assertThat(cell(choice, code).amount()).as(code).contains(Money.of(rupees)));
        assertThat(cell(choice, "TAX_ON_TOTAL_INCOME").path()).isEqualTo("D1");
        assertThat(cell(choice, "RELIEF_89").amount()).contains(Money.ZERO);
        assertThat(cell(choice, "RELIEF_89").path()).isEqualTo("D6");
    }

    @Test
    void chooseForm_whenAnandReceivedArrearsInTy2025_fillsD6WithTheComputedReliefAndTakesItOffD11() {
        // Given — W-089a3 (D-1204): a share of 2,00,000 relating to TY 2023-24 whose tax there was nil, so the whole of
        // the extra tax it costs this year is relieved; filed by the due date, so D7 – D10 are nil
        EngineInputs base = anandOldRegimeFiling(LocalDate.of(2026, 7, 31));
        EnteredFacts e = base.entered();
        EnteredFacts withArrears = new EnteredFacts(
                e.employments(), e.tenancies(), e.leaveTravel(), e.allowanceUses(), e.disabledTransport(),
                e.retirementPayments(), e.accommodations(), e.medicalTreatmentAbroad(), e.vehicles(), e.meals(), e.gifts(),
                e.loans(), e.expenseBenefits(), e.assetsLent(), e.assetsTransferred(), e.householdBenefits(),
                e.childEducation(), e.shareAllotments(), e.employerContributions(), e.retirementFundHistory(),
                e.recognisedFundInterest(), e.qualifyingPayments(), e.lifeInsurancePolicies(), e.healthPayments(),
                e.disabledDependantSupport(), e.specifiedDiseaseTreatment(), e.educationLoanInterest(),
                e.purposeLoanInterest(), e.agniveerCorpusFund(), e.rentDeclaration(), e.donations(), e.houseProperties(),
                e.otherSourceItems(), e.providentFundAccounts(), e.giftsReceived(), e.businessTrustUnits(),
                e.lifePolicyReceipts(), e.claimedLifePolicies(), e.absorptionOrder(), e.houseReinvestments(),
                List.of(new AdditionalSalaryShare(TaxYearId.of(2023),
                        Money.of("200000"), Money.ZERO, Money.ZERO)), e.lumpSumReceipts(), List.of(), List.of(), List.of(), List.of());
        EngineInputs inputs = new EngineInputs(base.taxYear(), base.regime(), base.temporal(), withArrears, base.assessee(),
                base.family(), base.ledgers(), base.elections(), base.capitalGains(), base.filing());

        // When
        ItrFormChoice choice = CALCULATOR.chooseForm(inputs, ORIGINAL_2025);

        // Then — the Gazette's D11 = D5 + D7 + D8 + D9 + D10 − D6, the relief above nil
        Money taxAndCess = cellAt(choice, "D5").amount().orElseThrow();
        Money relief = cellAt(choice, "D6").amount().orElseThrow();
        assertThat(relief.isGreaterThan(Money.ZERO)).isTrue();
        assertThat(cellAt(choice, "D11").amount()).contains(taxAndCess.minus(relief));
    }

    @Test
    void chooseForm_whenAnandClaimsUnderTheOldRegime_placesEachSectionsDeductionAndTheyMakeTheTotal() {
        // When — the probe's lines: 80D ₹40,000 (DED-HEALTH-FAMILY-SENIOR), 80TTB ₹1,04,000 capped at ₹50,000
        ItrFormChoice choice = CALCULATOR.chooseForm(anandOldRegimeFiling(LocalDate.of(2026, 7, 31)), ORIGINAL_2025);

        // Then
        assertThat(choice.form()).contains("ITR-1");
        assertThat(cell(choice, "DED_80D").amount()).contains(Money.of("40000"));
        assertThat(cell(choice, "DED_80TTB").amount()).contains(Money.of("50000"));
        assertThat(cell(choice, "DED_80D").path()).isEqualTo("C.80D");
        Money sections = choice.cells().stream().filter(cell -> cell.cell().startsWith("DED_"))
                .flatMap(cell -> cell.amount().stream()).reduce(Money.ZERO, Money::plus);
        assertThat(sections).isEqualTo(Money.of("90000"));
        assertThat(cell(choice, "DEDUCTIONS_VI_A").amount()).contains(Money.of("90000"));
        assertThat(cell(choice, "DED_80CCC").unavailableBecause()).hasValueSatisfying(reason -> assertThat(reason)
                .startsWith("Included under 80C"));
    }

    @Test
    void chooseForm_whenTheReturnIsLate_carriesInterestAndTheFeeIntoTheAmountPayable() {
        // When — filed 15 September 2026, after the 31 July due date, with nothing paid; round.netpayable rounds the
        // balance with interest and fees (RoundNetPayableNode), so the payable must agree with D11
        ItrFormChoice choice = CALCULATOR.chooseForm(anandOldRegimeFiling(LocalDate.of(2026, 9, 15)), LATE_2025);

        // Then — FEE-LATE-RETURN 2025-26: ₹5,000 where total income exceeds ₹5,00,000 (Anand's is ₹5,64,000)
        assertThat(cell(choice, "FEE_234F").amount()).contains(Money.of("5000"));
        Money tax = cell(choice, "TAX_AND_CESS").amount().orElseThrow();
        Money interestAndFee = Stream.of("INTEREST_234A", "INTEREST_234B", "INTEREST_234C", "FEE_234F")
                .map(code -> cell(choice, code).amount().orElseThrow()).reduce(Money.ZERO, Money::plus);
        assertThat(cell(choice, "TOTAL_TAX_FEE_AND_INTEREST").amount()).contains(tax.plus(interestAndFee));
        // s.288B: to the nearest ₹10, five rupees or more rounding up
        long owed = tax.plus(interestAndFee).toString().contains(".")
                ? new BigDecimal(tax.plus(interestAndFee).toString()).longValue()
                : Long.parseLong(tax.plus(interestAndFee).toString());
        long rounded = owed % 10 >= 5 ? owed - owed % 10 + 10 : owed - owed % 10;
        assertThat(cell(choice, "AMOUNT_PAYABLE").amount()).contains(Money.of(Long.toString(rounded)));
        assertThat(rounded).isGreaterThan(Long.parseLong(new BigDecimal(tax.toString()).setScale(0,
                RoundingMode.DOWN).toPlainString()) + 5000 - 10);
        assertThat(cell(choice, "REFUND").amount()).contains(Money.ZERO);
    }

    @ParameterizedTest
    @CsvSource({"FIRST_SCHEDULE_RATES,58500,1500", "NEW_TAX_REGIME,60000,0"})
    void chooseForm_whenItrTwoIncludesAChild_splitsTaxableAndExemptIncome(String regime, String taxable, String exempt) {
        // Given
        IncomeOfAnother interest = childReceipt(OtherSourceKind.OTHER_INTEREST, "60000", LocalDate.of(2025, 9, 5));

        // When
        ItrFormChoice choice = familyReturn(inTy2025(Fixtures.anand()), regime, true, interest);

        // Then — only the old regime leaves 1,500 of 60,000 exempt
        assertThat(choice.form()).contains("ITR-2");
        assertThat(cellAt(choice, "SPI[1].person").unavailableBecause()).isPresent();
        assertThat(cellAt(choice, "SPI[1].amount").amount()).contains(Money.of(taxable));
        assertThat(cellAt(choice, "EI.3").amount()).contains(Money.of(exempt));
        assertThat(choice.incomeOfOthers()).containsExactly(new ItrFormChoice.IncludedIncome(
                IncomeOfAnother.Relation.MINOR_CHILD, Optional.of("child"), "OTHER_SOURCES", Money.of(taxable)));
    }

    @Test
    void chooseForm_whenItrOneIncludesAChild_reportsExemptionWithoutSpi() {
        // Given
        IncomeOfAnother interest = childReceipt(OtherSourceKind.OTHER_INTEREST, "60000", LocalDate.of(2025, 9, 5));

        // When
        ItrFormChoice choice = familyReturn(inTy2025(Fixtures.anand()), "FIRST_SCHEDULE_RATES", false, interest);

        // Then
        assertThat(choice.form()).contains("ITR-1");
        assertThat(cellAt(choice, "C3").amount()).contains(Money.of("1500"));
        assertThat(choice.cells()).noneMatch(cell -> cell.schedule().equals("SPI"));
        assertThat(choice.incomeOfOthers()).extracting(ItrFormChoice.IncludedIncome::amount).containsExactly(Money.of("58500"));
    }

    @Test
    void chooseForm_whenExpenditureConsumesMostOfTheFirstReceipt_limitsExemptionToItsNet() {
        // Given
        OtherSourceItem item = new OtherSourceItem(OtherSourceKind.OTHER_INTEREST, Money.of("1000"), Money.ZERO,
                Money.ZERO, Money.of("900"), false, Optional.empty(), Money.ZERO);
        IncomeOfAnother first = new IncomeOfAnother(IncomeOfAnother.Relation.MINOR_CHILD, Optional.empty(), Optional.of("child"), item);

        // When
        ItrFormChoice choice = childReturn(first, childReceipt(OtherSourceKind.OTHER_INTEREST, "5000", LocalDate.of(2026, 3, 20)));

        // Then — 100 left on the first entry, so 1,400 of the exemption comes off the second
        assertThat(cellAt(choice, "SPI[1].amount").amount()).contains(Money.ZERO);
        assertThat(cellAt(choice, "SPI[2].amount").amount()).contains(Money.of("3600"));
    }

    @Test
    void chooseForm_whenTwoChildrenAndASpouseReceiveInterest_exemptsEachChildSeparately() {
        // Given
        LocalDate day = LocalDate.of(2025, 9, 5);
        IncomeOfAnother first = childReceipt(OtherSourceKind.OTHER_INTEREST, "30000", day);
        IncomeOfAnother second = new IncomeOfAnother(first.relation(), Optional.empty(), Optional.of("second"), first.item());
        IncomeOfAnother spouse = new IncomeOfAnother(IncomeOfAnother.Relation.SPOUSE, Optional.of(day), Optional.empty(),
                received(OtherSourceKind.OTHER_INTEREST, "100000", day));

        // When
        ItrFormChoice choice = childReturn(first, spouse, second);

        // Then — each child has 30,000 less 1,500, the spouse has no exemption
        assertThat(cellAt(choice, "SPI[1].amount").amount()).contains(Money.of("28500"));
        assertThat(cellAt(choice, "SPI[2].amount").amount()).contains(Money.of("100000"));
        assertThat(cellAt(choice, "SPI[3].amount").amount()).contains(Money.of("28500"));
        assertThat(cellAt(choice, "EI.3").amount()).contains(Money.of("3000"));
    }

    @Test
    void chooseForm_whenDividendInterestIsCapped_sharesTheAllowanceBeforeTheExemption() {
        // Given — the first dividend bears no interest. Each of the next two bears 4,000.
        LocalDate day = LocalDate.of(2025, 9, 5);
        IncomeOfAnother first = childReceipt(OtherSourceKind.DIVIDEND, "10000", day);
        OtherSourceItem dividend = new OtherSourceItem(OtherSourceKind.DIVIDEND, Money.of("10000"), Money.ZERO,
                Money.of("4000"), Money.ZERO, false, Optional.of(day), Money.ZERO);
        IncomeOfAnother financed = new IncomeOfAnother(first.relation(), Optional.empty(), first.childMemberId(), dividend);

        // When
        ItrFormChoice choice = childReturn(first, financed, financed);

        // Then — the year's 6,000 limit on 30,000 is shared equally by the two claims. The first receipt absorbs 1,500.
        assertThat(cellAt(choice, "SPI[1].amount").amount()).contains(Money.of("8500"));
        assertThat(cellAt(choice, "SPI[2].amount").amount()).contains(Money.of("7000"));
        assertThat(cellAt(choice, "SPI[3].amount").amount()).contains(Money.of("7000"));
    }
}
