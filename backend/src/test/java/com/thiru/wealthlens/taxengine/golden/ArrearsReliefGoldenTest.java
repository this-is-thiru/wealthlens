package com.thiru.wealthlens.taxengine.golden;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.taxengine.input.AdditionalSalaryShare;
import com.thiru.wealthlens.taxengine.input.EngineInputs;
import com.thiru.wealthlens.taxengine.input.EnteredFacts;
import com.thiru.wealthlens.taxengine.pipeline.MoneyValue;
import com.thiru.wealthlens.taxengine.rules.generated.NodeIds;
import com.thiru.wealthlens.taxengine.rules.generated.RuleIds;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxengine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.taxengine.test.NodeHarness;
import com.thiru.wealthlens.taxengine.trace.StepKind;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Relief for salary received in arrears, run end to end (2025 s.157(1)(a); Rules 2026 r.73(1) Table Sl. 1; W-089a). Every
 * figure is worked by hand in {@code plans/W-089a.md} §4 from the TY 2026-27 new-regime slabs (nil to 4,00,000, then 5, 10,
 * 15, 20 per cent by 4,00,000), the 75,000 standard deduction and the 4 per cent cess, never taken from a run.
 *
 * <p>Basic pay of 20,00,000 holds 2,00,000 of arrears for TY 2024-25: total income 19,25,000. C = 1,85,000 + cess 7,400 =
 * 1,92,400; D at 17,25,000 = 1,45,000 + cess 5,800 = 1,50,800; A = 41,600. Form No. 39 gives that year's tax as 1,00,000
 * without the arrears and 1,30,000 with them: B = 30,000, so the relief is 11,600 and the net payable 1,80,800.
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
    void run_whenAShareIsEnteredForTaxYear2025_isRefusedNamingTheYear() {
        // Given — TY 2025-26 is 1961 s.89, not modelled (W-089a2)
        EngineInputs inputs = inputs(TY_2025_26, share(TY_2024_25, "100000", "130000"));

        // When / Then
        assertThatThrownBy(() -> RUNNER.run(inputs))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not computed for " + TY_2025_26.label());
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

    private static AdditionalSalaryShare share(TaxYearId relatesTo, String taxWithout, String taxWith) {
        return new AdditionalSalaryShare(relatesTo, Money.of("200000"), Money.of(taxWithout), Money.of(taxWith));
    }

    /** The harness's resident taxpayer in the default regime, paid 20,00,000 of basic pay, with these shares. */
    private static EngineInputs inputs(TaxYearId year, AdditionalSalaryShare... shares) {
        EngineInputs plain = NodeHarness.plainTaxpayer();
        EnteredFacts entered = new EnteredFacts(List.of(T13RebateAndSpecialRateTest.basicPay("2000000")), List.of(),
                List.of(), List.of(), Optional.empty(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), Optional.empty(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), Optional.empty(),
                Optional.empty(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                Optional.empty(), List.of(), List.of(shares));
        return new EngineInputs(year, plain.regime(), TemporalContext.forTaxYear(year, year.startsOn()), entered,
                plain.assessee(), plain.family(), plain.ledgers(), plain.elections(), plain.capitalGains(), plain.filing());
    }
}
