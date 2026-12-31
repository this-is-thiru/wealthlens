package com.thiru.wealthlens.tax.engine.golden;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.api.PricedClaim;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.api.TaxOptimiser;
import com.thiru.wealthlens.tax.engine.input.AdditionalSalaryShare;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.LumpSumReceipt;
import com.thiru.wealthlens.tax.engine.input.LumpSumReceipt.EarlierYear;
import com.thiru.wealthlens.tax.engine.input.LumpSumReceipt.Nature;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleIds;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Relief for salary received in arrears, and for a gratuity, compensation or commuted pension received in one sum, run end
 * to end (2025 s.157(1)(a); Rules 2026 r.73(1) Table Sl. 1; W-089a). Every
 * figure is worked by hand in {@code plans/W-089a.md (tag docs-history-m6)} §4 from the TY 2026-27 new-regime slabs (nil to 4,00,000, then 5, 10,
 * 15, 20 per cent by 4,00,000), the 75,000 standard deduction and the 4 per cent cess, never taken from a run.
 *
 * <p>Basic pay of 20,00,000 holds 2,00,000 of arrears for TY 2024-25: total income 19,25,000. C = 1,85,000 + cess 7,400 =
 * 1,92,400; D at 17,25,000 = 1,45,000 + cess 5,800 = 1,50,800; A = 41,600. Form No. 39 gives that year's tax as 1,00,000
 * without the arrears and 1,30,000 with them: B = 30,000, so the relief is 11,600 and the net payable 1,80,800.
 *
 * <p>The receipts (Table Sl. 2 – 5; W-089a1) are worked in {@code plans/W-089a1.md (tag docs-history-m6)} §4: basic pay of 31,00,000 gives a total
 * income of 30,25,000 and tax of 4,87,500 (nil, 20,000, 40,000, 60,000, 80,000, 1,00,000, then 30 per cent of 6,25,000)
 * plus cess 19,500 = 5,07,000, so R1 = 5,07,000 / 30,25,000 = 0.167603305785. Each earlier year is entered as total income
 * 20,00,000; at one-third of 9,00,000 the enhanced income is 23,00,000 and its tax entered as 3,00,000, so E = RAvg =
 * 0.130434782609, and the relief is 9,00,000 × 0.037168523176 = 33,451.67.
 */
class ArrearsReliefGoldenTest {

    private static final GoldenCaseRunner RUNNER = new GoldenCaseRunner();

    private static final TaxYearId TY_2026_27 = TaxYearId.of(2026);

    private static final TaxYearId TY_2025_26 = TaxYearId.of(2025);

    private static final TaxYearId TY_2024_25 = TaxYearId.of(2024);

    @Test
    void run_whenArrearsCostMoreThisYearThanInTheirOwn_relievesTheDifference() {
        // Given
        EngineInputs inputs = inputs(TY_2026_27, share(TY_2024_25, "100000", "130000"));

        // When
        GoldenCaseRunner.ShippedPipelineRun run = RUNNER.run(inputs);

        // Then — A 41,600 less B 30,000
        assertThat(run.result().valueOf(NodeIds.ROUND_TOTALINCOME)).isEqualTo(MoneyValue.of(Money.of("1925000")));
        assertThat(run.result().valueOf(NodeIds.TAX_RELIEF_ARREARS)).isEqualTo(MoneyValue.of(Money.of("11600")));
        assertThat(run.result().valueOf(NodeIds.ROUND_NETPAYABLE)).isEqualTo(MoneyValue.of(Money.of("180800")));
        assertThat(run.result().trace())
                .filteredOn(line -> line.rule().equals(RuleIds.REL_ARREARS_SALARY))
                .singleElement()
                .satisfies(line -> {
                    assertThat(line.kind()).isEqualTo(StepKind.RELIEF);
                    assertThat(line.in()).isEqualTo(MoneyValue.of(Money.of("200000")));
                    assertThat(line.out()).isEqualTo(MoneyValue.of(Money.of("11600")));
                });
    }

    @Test
    void run_whenArrearsCostMoreInTheirOwnYear_givesNoRelief() {
        // Given — B = 1,50,000 − 1,00,000 = 50,000, above A's 41,600
        EngineInputs inputs = inputs(TY_2026_27, share(TY_2024_25, "100000", "150000"));

        // When
        GoldenCaseRunner.ShippedPipelineRun run = RUNNER.run(inputs);

        // Then — C alone: 1,85,000 + 7,400
        assertThat(run.result().valueOf(NodeIds.TAX_RELIEF_ARREARS)).isEqualTo(MoneyValue.of(Money.ZERO));
        assertThat(run.result().valueOf(NodeIds.ROUND_NETPAYABLE)).isEqualTo(MoneyValue.of(Money.of("192400")));
    }

    @Test
    void run_whenNoShareIsEntered_writesNoReliefLine() {
        // Given
        EngineInputs inputs = inputs(TY_2026_27);

        // When
        GoldenCaseRunner.ShippedPipelineRun run = RUNNER.run(inputs);

        // Then
        assertThat(run.result().valueOf(NodeIds.ROUND_NETPAYABLE)).isEqualTo(MoneyValue.of(Money.of("192400")));
        assertThat(run.result().trace()).noneMatch(line -> line.rule().equals(RuleIds.REL_ARREARS_SALARY));
    }

    @Test
    void run_whenArrearsAreReceivedInTaxYear2025_relievesTheDifferenceUnderRule21A() {
        // Given — 1961 s.89, Rules 1962 r.21A(2) (W-089a2): TY 2025-26's slabs, standard deduction and cess are TY
        // 2026-27's, so the case above moved a year back: a share of 2,00,000 relating to TY 2023-24
        EngineInputs inputs = inputs(TY_2025_26, share(TaxYearId.of(2023), "100000", "130000"));

        // When
        GoldenCaseRunner.ShippedPipelineRun run = RUNNER.run(inputs);

        // Then — A: 1,92,400 on 19,25,000 less 1,50,800 on 17,25,000 = 41,600; B 30,000
        assertThat(run.result().valueOf(NodeIds.TAX_RELIEF_ARREARS)).isEqualTo(MoneyValue.of(Money.of("11600")));
        assertThat(run.result().valueOf(NodeIds.ROUND_NETPAYABLE)).isEqualTo(MoneyValue.of(Money.of("180800")));
        assertThat(run.result().trace())
                .filteredOn(line -> line.rule().equals(RuleIds.REL_ARREARS_SALARY))
                .singleElement()
                .satisfies(line -> assertThat(line.provenance().sourceDescription()).contains("r.21A(1)(a), (2)"));
    }

    @Test
    void run_whenAShareNamesTheYearOfReceipt_isRefused() {
        // Given
        EngineInputs inputs = inputs(TY_2026_27, share(TY_2026_27, "100000", "130000"));

        // When / Then
        assertThatThrownBy(() -> RUNNER.run(inputs))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("names " + TY_2026_27.label() + " itself");
    }

    @Test
    void run_whenAGratuityForFifteenYearsOrMoreIsReceived_relievesItAtTheThreeEarlierYearsAverage() {
        // Given — Table Sl. 3, twenty years' service
        EngineInputs inputs = receipts(receipt(Nature.GRATUITY, Optional.of(20), Optional.empty(), false, threeEarlierYears()));

        // When
        GoldenCaseRunner.ShippedPipelineRun run = RUNNER.run(inputs);

        // Then — 9,00,000 × (0.167603305785 − 0.130434782609); net payable 5,07,000 − 33,451.67 = 4,73,548.33 → 4,73,550
        assertThat(run.result().valueOf(NodeIds.ROUND_TOTALINCOME)).isEqualTo(MoneyValue.of(Money.of("3025000")));
        assertThat(run.result().valueOf(NodeIds.TAX_RELIEF_ARREARS)).isEqualTo(MoneyValue.of(Money.of("33451.67")));
        assertThat(run.result().valueOf(NodeIds.ROUND_NETPAYABLE)).isEqualTo(MoneyValue.of(Money.of("473550")));
        assertThat(run.result().trace())
                .filteredOn(line -> line.rule().equals(RuleIds.REL_ARREARS_GRATUITY_LONG))
                .singleElement()
                .satisfies(line -> {
                    assertThat(line.kind()).isEqualTo(StepKind.RELIEF);
                    assertThat(line.in()).isEqualTo(MoneyValue.of(Money.of("900000")));
                    assertThat(line.out()).isEqualTo(MoneyValue.of(Money.of("33451.67")));
                });
    }

    @Test
    void run_whenAGratuityForUnderFifteenYearsIsReceived_relievesItAtTheTwoEarlierYearsAverage() {
        // Given — Table Sl. 2, ten years' service: one-half of 9,00,000 makes each year's income 24,50,000, its tax 3,50,000
        EarlierYear y2 = new EarlierYear(TaxYearId.of(2025), Money.of("2000000"), Money.of("350000"));
        EarlierYear y3 = new EarlierYear(TaxYearId.of(2024), Money.of("2000000"), Money.of("350000"));
        EngineInputs inputs = receipts(receipt(Nature.GRATUITY, Optional.of(10), Optional.empty(), false, List.of(y2, y3)));

        // When
        GoldenCaseRunner.ShippedPipelineRun run = RUNNER.run(inputs);

        // Then — E = 3,50,000 / 24,50,000 = 0.142857142857; 9,00,000 × 0.024746162928 = 22,271.5466 → 22,271.55
        assertThat(run.result().valueOf(NodeIds.TAX_RELIEF_ARREARS)).isEqualTo(MoneyValue.of(Money.of("22271.55")));
        assertThat(run.result().trace()).anyMatch(line -> line.rule().equals(RuleIds.REL_ARREARS_GRATUITY_SHORT));
    }

    @Test
    void run_whenCompensationAndCommutedPensionAreReceived_relievesEachAndAddsThem() {
        // Given — Table Sl. 4 (five years' service, four unexpired) and Sl. 5, each 9,00,000 over the same earlier years
        EngineInputs inputs = receipts(
                receipt(Nature.TERMINATION_COMPENSATION, Optional.of(5), Optional.of(4), false, threeEarlierYears()),
                receipt(Nature.COMMUTED_PENSION, Optional.empty(), Optional.empty(), false, threeEarlierYears()));

        // When
        GoldenCaseRunner.ShippedPipelineRun run = RUNNER.run(inputs);

        // Then — 33,451.67 each
        assertThat(run.result().valueOf(NodeIds.TAX_RELIEF_ARREARS)).isEqualTo(MoneyValue.of(Money.of("66903.34")));
        assertThat(run.result().trace())
                .filteredOn(line -> line.rule().equals(RuleIds.REL_ARREARS_COMPENSATION)
                        || line.rule().equals(RuleIds.REL_ARREARS_COMMUTATION))
                .extracting(line -> line.out())
                .containsExactly(MoneyValue.of(Money.of("33451.67")), MoneyValue.of(Money.of("33451.67")));
    }

    @Test
    void run_whenAReceiptMeetsNoTableRow_givesItNothing() {
        // Given — a gratuity for four years' service (r.73(2), the Board's), and compensation with two years unexpired
        EngineInputs inputs = receipts(
                receipt(Nature.GRATUITY, Optional.of(4), Optional.empty(), false, threeEarlierYears()),
                receipt(Nature.TERMINATION_COMPENSATION, Optional.of(5), Optional.of(2), false, threeEarlierYears()));

        // When
        GoldenCaseRunner.ShippedPipelineRun run = RUNNER.run(inputs);

        // Then — 5,07,000 payable, no relief line
        assertThat(run.result().valueOf(NodeIds.TAX_RELIEF_ARREARS)).isEqualTo(MoneyValue.of(Money.ZERO));
        assertThat(run.result().valueOf(NodeIds.ROUND_NETPAYABLE)).isEqualTo(MoneyValue.of(Money.of("507000")));
        assertThat(run.result().trace()).noneMatch(line -> line.node().equals(NodeIds.TAX_RELIEF_ARREARS));
    }

    @Test
    void run_whenAVoluntaryRetirementDeductionWasClaimedOnTheReceipt_isRefusedNamingSection157Two() {
        // Given
        EngineInputs inputs = receipts(
                receipt(Nature.TERMINATION_COMPENSATION, Optional.of(5), Optional.of(4), true, threeEarlierYears()));

        // When / Then
        assertThatThrownBy(() -> RUNNER.run(inputs))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("REL-ARREARS-BAR-VOLUNTARY")
                .hasMessageContaining("s.157(2)");
    }

    @Test
    void run_whenTheEarlierYearsAreNotTheOnesTheRowAverages_isRefusedNamingThem() {
        // Given — Sl. 3 averages 2025-26, 2024-25 and 2023-24; only the first two are entered
        EngineInputs inputs = receipts(receipt(Nature.COMMUTED_PENSION, Optional.empty(), Optional.empty(), false,
                threeEarlierYears().subList(0, 2)));

        // When / Then
        assertThatThrownBy(() -> RUNNER.run(inputs))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("averages the 3 tax years immediately preceding " + TY_2026_27.label());
    }

    @Test
    void run_whenAGratuityForFifteenYearsOrMoreIsReceivedInTaxYear2025_relievesItAtTheThreeEarlierYearsAverage() {
        // Given — Rules 1962 r.21A(3)(c) (W-089a2): 9,00,000 for 20 years' service; TY 2024-25, 2023-24 and 2022-23 each
        // 20,00,000 with 3,00,000 on it increased by one-third
        List<EarlierYear> earlier = List.of(new EarlierYear(TaxYearId.of(2024), Money.of("2000000"), Money.of("300000")),
                new EarlierYear(TaxYearId.of(2023), Money.of("2000000"), Money.of("300000")),
                new EarlierYear(TaxYearId.of(2022), Money.of("2000000"), Money.of("300000")));
        EngineInputs inputs = inputs(TY_2025_26, "3100000", List.of(),
                List.of(receipt(Nature.GRATUITY, Optional.of(20), Optional.empty(), false, earlier)));

        // When
        GoldenCaseRunner.ShippedPipelineRun run = RUNNER.run(inputs);

        // Then — R1 = 5,07,000 / 30,25,000 = 0.167603305785, RAvg = 3,00,000 / 23,00,000 = 0.130434782609:
        // 9,00,000 × 0.037168523176 = 33,451.67
        assertThat(run.result().valueOf(NodeIds.TAX_RELIEF_ARREARS)).isEqualTo(MoneyValue.of(Money.of("33451.67")));
        assertThat(run.result().trace())
                .filteredOn(line -> line.node().equals(NodeIds.TAX_RELIEF_ARREARS))
                .extracting(line -> line.rule())
                .containsExactly(RuleIds.REL_ARREARS_GRATUITY_LONG);
    }

    @Test
    void run_whenAVoluntaryRetirementExemptionWasClaimedInTaxYear2025_isRefusedNamingTheSection89Proviso() {
        // Given — 1961 s.89 proviso: an exemption under s.10(10C) claimed on the compensation (W-089a2 C2a)
        List<EarlierYear> earlier = List.of(new EarlierYear(TaxYearId.of(2024), Money.of("2000000"), Money.of("300000")),
                new EarlierYear(TaxYearId.of(2023), Money.of("2000000"), Money.of("300000")),
                new EarlierYear(TaxYearId.of(2022), Money.of("2000000"), Money.of("300000")));
        EngineInputs inputs = inputs(TY_2025_26, "3100000", List.of(),
                List.of(receipt(Nature.TERMINATION_COMPENSATION, Optional.of(5), Optional.of(4), true, earlier)));

        // When / Then
        assertThatThrownBy(() -> RUNNER.run(inputs))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("REL-ARREARS-BAR-VOLUNTARY")
                .hasMessageContaining("1961 s.89 proviso");
    }

    @Test
    void run_whenArrearsAndACommutedPensionAreReceived_addsTheTwoReliefs() {
        // Given — the arrears case above (relief 11,600, tax 1,92,400 on 19,25,000) and 3,00,000 commuted pension, each
        // earlier year entered as 10,00,000 with the tax on 11,00,000 as 55,000
        List<EarlierYear> earlier = List.of(new EarlierYear(TaxYearId.of(2025), Money.of("1000000"), Money.of("55000")),
                new EarlierYear(TaxYearId.of(2024), Money.of("1000000"), Money.of("55000")),
                new EarlierYear(TaxYearId.of(2023), Money.of("1000000"), Money.of("55000")));
        LumpSumReceipt pension = new LumpSumReceipt(Nature.COMMUTED_PENSION, Money.of("300000"), Optional.empty(),
                Optional.empty(), false, earlier);
        EngineInputs inputs = inputs(TY_2026_27, "2000000", List.of(share(TY_2024_25, "100000", "130000")),
                List.of(pension));

        // When
        GoldenCaseRunner.ShippedPipelineRun run = RUNNER.run(inputs);

        // Then — R1 = 1,92,400 / 19,25,000 = 0.0999480519481, E = 0.05: 3,00,000 × 0.0499480519481 = 14,984.42; with
        // 11,600, 26,584.42
        assertThat(run.result().valueOf(NodeIds.TAX_RELIEF_ARREARS)).isEqualTo(MoneyValue.of(Money.of("26584.42")));
        assertThat(run.result().trace())
                .filteredOn(line -> line.node().equals(NodeIds.TAX_RELIEF_ARREARS))
                .extracting(line -> line.rule())
                .containsExactly(RuleIds.REL_ARREARS_SALARY, RuleIds.REL_ARREARS_COMMUTATION);
    }

    @Test
    void priceClaims_whenAGratuityIsRelieved_pricesTheReliefAgainstTheRunWithoutIt() {
        // Given — the case above: relief 33,451.67, net payable 4,73,550 with it and 5,07,000 without it
        EngineInputs inputs = receipts(receipt(Nature.GRATUITY, Optional.of(20), Optional.empty(), false, threeEarlierYears()));
        TaxOptimiser optimiser = new TaxOptimiser(new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(TY_2026_27))));

        // When — W-493: the receipt's row is withheld for the run without the claim, and still chosen
        PricedClaim relief = optimiser.priceClaims(inputs).stream()
                .filter(claim -> claim.playbook().rule().equals("REL-ARREARS-SALARY")).findFirst().orElseThrow();

        // Then — the run without the claim gives no relief
        assertThat(relief.finalAmount()).isEqualTo(Money.of("473550"));
        assertThat(relief.finalAmountWithout()).isEqualTo(Money.of("507000"));
    }

    /** The three years before TY 2026-27, each total income 20,00,000 and tax 3,00,000 on it increased by one-third. */
    private static List<EarlierYear> threeEarlierYears() {
        return List.of(new EarlierYear(TaxYearId.of(2025), Money.of("2000000"), Money.of("300000")),
                new EarlierYear(TaxYearId.of(2024), Money.of("2000000"), Money.of("300000")),
                new EarlierYear(TaxYearId.of(2023), Money.of("2000000"), Money.of("300000")));
    }

    private static LumpSumReceipt receipt(Nature nature, Optional<Integer> serviceYears, Optional<Integer> unexpiredTermYears,
            boolean voluntaryRetirementDeductionClaimed, List<EarlierYear> earlierYears) {
        return new LumpSumReceipt(nature, Money.of("900000"), serviceYears, unexpiredTermYears,
                voluntaryRetirementDeductionClaimed, earlierYears);
    }

    /** TY 2026-27, basic pay of 31,00,000: total income 30,25,000, tax payable 5,07,000. */
    private static EngineInputs receipts(LumpSumReceipt... receipts) {
        return inputs(TY_2026_27, "3100000", List.of(), List.of(receipts));
    }

    private static AdditionalSalaryShare share(TaxYearId relatesTo, String taxWithout, String taxWith) {
        return new AdditionalSalaryShare(relatesTo, Money.of("200000"), Money.of(taxWithout), Money.of(taxWith));
    }

    /** The harness's resident taxpayer in the default regime, paid 20,00,000 of basic pay, with these shares. */
    private static EngineInputs inputs(TaxYearId year, AdditionalSalaryShare... shares) {
        return inputs(year, "2000000", List.of(shares), List.of());
    }

    /** The harness's resident taxpayer in the default regime, paid this basic pay, with these shares and receipts. */
    private static EngineInputs inputs(TaxYearId year, String basicPay, List<AdditionalSalaryShare> shares,
            List<LumpSumReceipt> receipts) {
        EngineInputs plain = NodeHarness.plainTaxpayer();
        EnteredFacts entered = new EnteredFacts(List.of(T13RebateAndSpecialRateTest.basicPay(basicPay)), List.of(),
                List.of(), List.of(), Optional.empty(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), Optional.empty(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), Optional.empty(),
                Optional.empty(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                Optional.empty(), List.of(), shares, receipts, List.of(), List.of(), List.of(), List.of());
        return new EngineInputs(year, plain.regime(), TemporalContext.forTaxYear(year, year.startsOn()), entered,
                plain.assessee(), plain.family(), plain.ledgers(), plain.elections(), plain.capitalGains(), plain.filing());
    }
}
