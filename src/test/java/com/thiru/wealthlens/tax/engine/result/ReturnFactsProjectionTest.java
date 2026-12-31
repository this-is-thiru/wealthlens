package com.thiru.wealthlens.tax.engine.result;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.InputsFingerprint;
import com.thiru.wealthlens.tax.engine.input.OtherSourceItem;
import com.thiru.wealthlens.tax.engine.input.OtherSourceKind;
import com.thiru.wealthlens.tax.engine.node.ShippedNodes;
import com.thiru.wealthlens.tax.engine.pipeline.BusinessHead;
import com.thiru.wealthlens.tax.engine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.tax.engine.pipeline.HeadsAfterSetOff;
import com.thiru.wealthlens.tax.engine.pipeline.HousePropertyHead;
import com.thiru.wealthlens.tax.engine.pipeline.LossesAcrossYears;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeRegistry;
import com.thiru.wealthlens.tax.engine.pipeline.NodeValue;
import com.thiru.wealthlens.tax.engine.pipeline.OtherSourcesHead;
import com.thiru.wealthlens.tax.engine.pipeline.PipelineRunner;
import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.condition.ReturnFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.registry.Provenance;
import com.thiru.wealthlens.tax.engine.rules.registry.VerificationLevel;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.net.URI;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * A run's {@link ReturnFacts} (W-090c1b1): the four heads before set-off, the capital-gains parts, and the rows whose
 * {@code DEDUCTION} line allowed more than nil, and {@code setoff}'s losses across years (W-090c1b2). A hand-built run fixes every figure; one run of the whole shipped
 * engine shows a real deduction line read the same way.
 */
class ReturnFactsProjectionTest {

    private static final TaxYearId TY_2026_27 = TaxYearId.of(2026);
    private static final CapitalGainsPart LONG_LISTED = new CapitalGainsPart("LONG_TERM_LISTED_EQUITY");
    private static final RuleId COMMISSION = new RuleId("OS-BANKER-COMMISSION");
    private static final RuleId EXPENDITURE = new RuleId("OS-OTHER-EXPENDITURE");
    private static final Provenance SOURCE = new Provenance(URI.create("https://example.invalid/w-090c1b1"),
            "Synthetic, tests only", LocalDate.of(2026, 11, 9), VerificationLevel.UNVERIFIED, "Nothing: synthetic");

    private static TraceLine deduction(int sequence, RuleId row, String claimed, String allowed) {
        return TraceLine.of(sequence, NodeIds.OTHERSOURCES_INCOME, row, StepKind.DEDUCTION,
                MoneyValue.of(Money.of(claimed)), MoneyValue.of(Money.of(allowed)), SOURCE);
    }

    private static PipelineRunner.Result handBuilt() {
        Map<NodeId, NodeValue> values = new LinkedHashMap<>();
        values.put(NodeIds.SALARY_INCOME, MoneyValue.of(Money.of("900000")));
        values.put(NodeIds.HOUSEPROPERTY_INCOME, new HousePropertyHead(Money.of("-20000"), List.of()));
        values.put(NodeIds.OTHERSOURCES_INCOME, new OtherSourcesHead(Money.of("48000"), Map.of("DEPOSIT_INTEREST",
                Money.of("48000"))));
        values.put(NodeIds.CAPITALGAINS_INCOME, new CapitalGainsHead(Map.of(LONG_LISTED, Money.of("125000")), Map.of(),
                Money.ZERO, Money.ZERO, List.of()));
        // House property ₹40,000 brought forward, ₹10,000 of it still carried; a capital loss of ₹15,000 left
        values.put(NodeIds.BUSINESS_INCOME, BusinessHead.NONE);
        values.put(NodeIds.SETOFF, new HeadsAfterSetOff(Money.of("1053000"), Map.of(LONG_LISTED, Money.of("125000")),
                Map.of(), new LossesAcrossYears(Map.of(HeadCode.HOUSE_PROPERTY, Money.of("40000")),
                        Map.of(HeadCode.HOUSE_PROPERTY, Money.of("10000"), HeadCode.CAPITAL_GAINS, Money.of("15000")), Map.of())));
        // A banker's commission of ₹2,000 allowed in full; ₹1,000 of expenditure refused (a nil line)
        List<TraceLine> trace = List.of(deduction(1, COMMISSION, "2000", "2000"), deduction(2, EXPENDITURE, "1000", "0"));
        return new PipelineRunner.Result(List.copyOf(values.keySet()), values, trace, List.of(),
                InputsFingerprint.of(NodeHarness.plainTaxpayer()), Map.of());
    }

    @Test
    void of_whenTheRunHoldsEveryHead_carriesEachBeforeSetOff() {
        // Given / When
        ReturnFacts facts = ReturnFactsProjection.of(handBuilt());

        // Then
        assertThat(facts.incomeUnder(HeadCode.SALARIES)).isEqualTo(Money.of("900000"));
        assertThat(facts.incomeUnder(HeadCode.HOUSE_PROPERTY)).isEqualTo(Money.of("-20000"));
        assertThat(facts.incomeUnder(HeadCode.OTHER_SOURCES)).isEqualTo(Money.of("48000"));
        assertThat(facts.incomeUnder(HeadCode.CAPITAL_GAINS)).isEqualTo(Money.of("125000"));
        assertThat(facts.capitalGains().get(LONG_LISTED)).isEqualTo(Money.of("125000"));
    }

    @Test
    void of_whenAHeadHoldsNoAmount_refusesNamingWhatItHolds() {
        // Given — the salary head holding a capital-gains head, which no run produces
        PipelineRunner.Result built = handBuilt();
        Map<NodeId, NodeValue> values = new LinkedHashMap<>(built.values());
        values.put(NodeIds.SALARY_INCOME, CapitalGainsHead.none());
        PipelineRunner.Result wrong = new PipelineRunner.Result(built.order(), values, built.trace(), List.of(),
                built.inputs(), Map.of());

        // When / Then
        Assertions.assertThatThrownBy(() -> ReturnFactsProjection.of(wrong))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("salary.income holds a CapitalGainsHead, not an amount");
    }

    @Test
    void of_whenTheSetOffRecordsLossesAcrossYears_carriesThemByHead() {
        // Given / When
        ReturnFacts facts = ReturnFactsProjection.of(handBuilt());

        // Then — as setoff published them (W-090c1b2)
        assertThat(facts.lossBroughtForward(HeadCode.HOUSE_PROPERTY)).isEqualTo(Money.of("40000"));
        assertThat(facts.lossToCarryForward(HeadCode.HOUSE_PROPERTY)).isEqualTo(Money.of("10000"));
        assertThat(facts.lossToCarryForward(HeadCode.CAPITAL_GAINS)).isEqualTo(Money.of("15000"));
    }

    @Test
    void of_whenOneDeductionIsAllowedAndOneRefused_listsTheAllowedRowOnly() {
        // Given / When
        ReturnFacts facts = ReturnFactsProjection.of(handBuilt());

        // Then
        assertThat(facts.allowedDeductionUnder(COMMISSION)).isTrue();
        assertThat(facts.allowedDeductionUnder(EXPENDITURE)).isFalse();
        assertThat(facts.deductionsAllowed()).containsExactly(COMMISSION);
    }

    @Test
    void of_whenTheShippedEngineDeductsAFamilyPensionsShare_listsItsRow() {
        // Given — ₹3,00,000 of family pension in the new regime: s.93(1)(d)(i)'s share is deducted
        RulePack pack = ShippedRulePacks.compile("rulepacks", Set.of(TY_2026_27)).load(TY_2026_27);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        OtherSourceItem pension = new OtherSourceItem(OtherSourceKind.FAMILY_PENSION, Money.of("300000"), Money.ZERO,
                Money.ZERO, Money.ZERO, false, Optional.empty(), Money.ZERO);
        EngineInputs inputs = new EngineInputs(plain.taxYear(), plain.regime(), plain.temporal(),
                new EnteredFacts(List.of(), List.of(), List.of(), List.of(), Optional.empty(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), Optional.empty(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), Optional.empty(), Optional.empty(), List.of(), List.of(), List.of(pension), List.of(), List.of(), List.of(), List.of(), List.of(), Optional.empty(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of()),
                plain.assessee(), plain.family(), plain.ledgers(), plain.elections(), plain.capitalGains(),
                plain.filing());

        // When
        ReturnFacts facts = ReturnFactsProjection.of(PipelineRunner.run(NodeRegistry.of(ShippedNodes.all()), pack,
                pack.regimes().get(new RegimeCode("NEW_TAX_REGIME")), inputs));

        // Then
        assertThat(facts.deductionsAllowed()).containsExactly(new RuleId("OS-FAMILY-PENSION-NEW-TAX-REGIME"));
        assertThat(facts.incomeUnder(HeadCode.OTHER_SOURCES).isGreaterThan(Money.ZERO)).isTrue();
    }
}
