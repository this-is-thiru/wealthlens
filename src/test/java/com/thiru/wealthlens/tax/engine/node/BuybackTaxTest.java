package com.thiru.wealthlens.tax.engine.node;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.SideVenue;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.input.OtherSourceItem;
import com.thiru.wealthlens.tax.engine.input.OtherSourceKind;
import com.thiru.wealthlens.tax.engine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.tax.engine.pipeline.ComputationNode;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.pipeline.NodeRegistry;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.pipeline.OtherSourcesHead;
import com.thiru.wealthlens.tax.engine.pipeline.PipelineRunner;
import com.thiru.wealthlens.tax.engine.rules.definition.DefermentInterest;
import com.thiru.wealthlens.tax.engine.rules.definition.DefermentInterest.RelievedIncome;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleIds;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.regime.PipelineSpec;
import com.thiru.wealthlens.tax.engine.rules.regime.RegimeSpec;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.test.CapitalGainsHarness;
import com.thiru.wealthlens.tax.engine.test.LockedInstruments;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import com.thiru.wealthlens.tax.engine.trace.Severity;
import java.time.LocalDate;
import java.time.MonthDay;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BuybackTaxTest {
    private static final NodeId RELIEF_PROBE = new NodeId("probe.deferment.relief");

    private static CapitalGainsInput.Bucket bucket(int year, Optional<String> action) {
        SideVenue exchange = new SideVenue(Optional.of("NSE"), Optional.empty());
        BucketFacts facts = new BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(),
                LocalDate.of(year - 2, 4, 1), LocalDate.of(year, 12, 20), SideVenue.UNRECORDED,
                exchange, Map.of(), Optional.empty(), action, CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        return new CapitalGainsInput.Bucket(Money.of("100000"), Money.of("60000"), List.of(), facts,
                Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    @Test
    void run_whenBuybackIn2025_chargesDividendAndCapitalLoss() {
        CapitalGainsInput input = CapitalGainsHarness.inputOf(bucket(2025, Optional.of("BUYBACK")));
        NodeResult gainsResult = CapitalGainsHarness.run(2025, input);
        CapitalGainsHead gains = (CapitalGainsHead) gainsResult.value();
        assertThat(gains.bucketOutcomes().getFirst().consideration()).isEqualTo(Money.ZERO);
        assertThat(gains.bucketOutcomes().getFirst().gain()).isEqualTo(Money.of("-60000"));
        assertThat(gainsResult.trace()).anySatisfy(line -> assertThat(line.rule()).isEqualTo(RuleIds.CG_BUYBACK_NIL));
        OtherSourcesHead other = CapitalGainsHarness.otherSources(2025, input);
        assertThat(other.total()).isEqualTo(Money.of("100000"));
        assertThat(other.grossByKind()).containsEntry("DEEMED_DIVIDEND", Money.of("100000"));
        assertThat(other.derivedReceipts().getFirst().item().receivedOn()).contains(LocalDate.of(2025, 12, 20));
    }

    @Test
    void run_whenBuybackIn2026_chargesCapitalGainAndLeavesOrdinarySalesAlone() {
        for (int year : List.of(2025, 2026)) {
            CapitalGainsInput sale = CapitalGainsHarness.inputOf(bucket(year, Optional.empty()));
            CapitalGainsHead gains = (CapitalGainsHead) CapitalGainsHarness.run(year, sale).value();
            assertThat(gains.bucketOutcomes().getFirst().gain()).isEqualTo(Money.of("40000"));
            assertThat(CapitalGainsHarness.otherSources(year, sale).derivedReceipts()).isEmpty();
        }
        CapitalGainsInput buyback = CapitalGainsHarness.inputOf(bucket(2026, Optional.of("BUYBACK")));
        NodeResult gainsResult = CapitalGainsHarness.run(2026, buyback);
        CapitalGainsHead gains = (CapitalGainsHead) gainsResult.value();
        assertThat(gains.bucketOutcomes().getFirst().gain()).isEqualTo(Money.of("40000"));
        assertThat(CapitalGainsHarness.otherSources(2026, buyback).derivedReceipts()).isEmpty();
        assertThat(gainsResult.annotations().stream().flatMap(annotation -> annotation.notices().stream()).toList())
                .anySatisfy(notice -> {
                    assertThat(notice.severity()).isEqualTo(Severity.ACTION_REQUIRED);
                    assertThat(notice.relatedRules()).contains(RuleIds.CG_BUYBACK_PROMOTER);
                });
    }

    @Test
    void run_whenOrdinaryDividendHasInterestBeside2025Buyback_capsInterestAtOrdinaryDividendOnly() {
        TaxYearId year = TaxYearId.of(2025);
        RulePack pack = new ClasspathRulePackProvider("rulepacks", Set.of(year),
                new JsonPackAssembler(LockedInstruments.of(year))).load(year);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        OtherSourceItem ordinary = new OtherSourceItem(OtherSourceKind.DIVIDEND, Money.of("10000"), Money.ZERO,
                Money.of("5000"), Money.ZERO, false, Optional.of(LocalDate.of(2025, 7, 1)), Money.ZERO);
        CapitalGainsInput buyback = CapitalGainsHarness.inputOf(bucket(2025, Optional.of("BUYBACK")));
        EngineInputs inputs = new EngineInputs(year, plain.regime(),
                TemporalContext.forTaxYear(year, year.startsOn().plusMonths(5)),
                plain.entered().withOtherSourceItems(List.of(ordinary)),
                plain.assessee(), plain.family(), plain.ledgers(), plain.elections(), buyback, plain.filing());

        NodeResult result = NodeHarness.with(pack).regime(plain.regime()).inputs(inputs)
                .run(new OtherSourcesNode());
        OtherSourcesHead other = (OtherSourcesHead) result.value();

        // Ordinary dividend 10,000 minus 20% cap (2,000) = 8,000; buyback deemed dividend 1,00,000 with 0 s.57 deduction.
        assertThat(other.total()).isEqualTo(Money.of("108000"));
        assertThat(result.trace()).anySatisfy(line -> assertThat(line.rule()).isEqualTo(RuleIds.OS_BUYBACK_DIVIDEND));
    }

    @Test
    void run_whenBuybackIn2025PushesIncomeAboveTwoCrore_surchargeCapsBuybackDividendAtFifteenPercent() {
        TaxYearId year = TaxYearId.of(2025);
        RulePack pack = new ClasspathRulePackProvider("rulepacks", Set.of(year),
                new JsonPackAssembler(LockedInstruments.of(year))).load(year);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        RegimeCode regime = plain.regime();
        OtherSourceItem base = new OtherSourceItem(OtherSourceKind.OTHER_INTEREST, Money.of("25000000"), Money.ZERO,
                Money.ZERO, Money.ZERO, false, Optional.of(LocalDate.of(2025, 5, 1)), Money.ZERO);

        SideVenue exchange = new SideVenue(Optional.of("NSE"), Optional.empty());
        BucketFacts facts = new BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(),
                LocalDate.of(2023, 4, 1), LocalDate.of(2025, 12, 20), SideVenue.UNRECORDED, exchange,
                Map.of(), Optional.empty(), Optional.of("BUYBACK"), CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        CapitalGainsInput buybackInput = CapitalGainsHarness.inputOf(new CapitalGainsInput.Bucket(
                Money.of("10000000"), Money.of("1000000"), List.of(), facts,
                Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()));
        EngineInputs withBuyback = new EngineInputs(year, regime, TemporalContext.forTaxYear(year, year.startsOn()),
                plain.entered().withOtherSourceItems(List.of(base)), plain.assessee(), plain.family(), plain.ledgers(),
                plain.elections(), buybackInput, plain.filing());

        OtherSourceItem extraInterest = new OtherSourceItem(OtherSourceKind.OTHER_INTEREST, Money.of("10000000"), Money.ZERO,
                Money.ZERO, Money.ZERO, false, Optional.of(LocalDate.of(2025, 12, 20)), Money.ZERO);
        EngineInputs withInterest = new EngineInputs(year, regime, TemporalContext.forTaxYear(year, year.startsOn()),
                plain.entered().withOtherSourceItems(List.of(base, extraInterest)), plain.assessee(), plain.family(),
                plain.ledgers(), plain.elections(),
                CapitalGainsInput.none(year.startsOn().atStartOfDay().toInstant(ZoneOffset.UTC), "none"),
                plain.filing());

        NodeRegistry registry = NodeRegistry.of(ShippedNodes.all());
        Money surchargeBuyback = PipelineRunner.run(registry, pack, pack.regimes().get(regime), withBuyback)
                .valueOf(NodeIds.TAX_SURCHARGE).asMoney();
        Money surchargeInterest = PipelineRunner.run(registry, pack, pack.regimes().get(regime), withInterest)
                .valueOf(NodeIds.TAX_SURCHARGE).asMoney();

        // Total income 3,50,00,000. Tax on it, new regime slabs: up to 24,00,000 = 20,000 + 40,000 + 60,000 + 80,000
        // + 1,00,000 = 3,00,000; 30% of 3,26,00,000 = 97,80,000; together 1,00,80,000.
        // All interest: 25% of 1,00,80,000 = 25,20,000.
        assertThat(surchargeInterest).isEqualTo(Money.of("2520000"));
        // Buyback: its share of the tax, 1,00,80,000 × 1,00,00,000 ÷ 3,50,00,000 = 28,80,000, bears 15% = 4,32,000; the
        // other 72,00,000 bears 25% = 18,00,000; together 22,32,000.
        assertThat(surchargeBuyback).isEqualTo(Money.of("2232000"));
    }

    @Test
    void run_whenADividendIsEnteredBesideA2025Buyback_saysBothAmountsAndRemovesNeither() {
        // Given — ₹1,00,000 entered as a dividend, and the same ₹1,00,000 buyback in the portfolio
        OtherSourceItem entered = new OtherSourceItem(OtherSourceKind.DIVIDEND, Money.of("100000"), Money.ZERO,
                Money.ZERO, Money.ZERO, false, Optional.of(LocalDate.of(2025, 12, 20)), Money.ZERO);

        // When
        NodeResult result = otherSourcesWith(List.of(entered));

        // Then — both stand, and the notice names each
        assertThat(((OtherSourcesHead) result.value()).total()).isEqualTo(Money.of("200000"));
        assertThat(result.annotations().stream().flatMap(annotation -> annotation.notices().stream()).toList())
                .singleElement().satisfies(notice -> {
                    assertThat(notice.severity()).isEqualTo(Severity.ATTENTION);
                    assertThat(notice.message()).contains("₹1,00,000 was entered").contains("₹1,00,000 from a buyback")
                            .contains("counted twice");
                    assertThat(notice.relatedRules()).containsExactly(RuleIds.OS_BUYBACK_DIVIDEND);
                });
    }

    @Test
    void run_whenOnlyInterestIsEnteredBesideA2025Buyback_saysNothing() {
        // Given
        OtherSourceItem interest = new OtherSourceItem(OtherSourceKind.OTHER_INTEREST, Money.of("5000"), Money.ZERO,
                Money.ZERO, Money.ZERO, false, Optional.of(LocalDate.of(2025, 7, 1)), Money.ZERO);

        // When / Then
        assertThat(otherSourcesWith(List.of(interest)).annotations()).isEmpty();
    }

    private static NodeResult otherSourcesWith(List<OtherSourceItem> entered) {
        TaxYearId year = TaxYearId.of(2025);
        RulePack pack = new ClasspathRulePackProvider("rulepacks", Set.of(year),
                new JsonPackAssembler(LockedInstruments.of(year))).load(year);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        EngineInputs inputs = new EngineInputs(year, plain.regime(),
                TemporalContext.forTaxYear(year, year.startsOn().plusMonths(5)),
                plain.entered().withOtherSourceItems(entered), plain.assessee(), plain.family(), plain.ledgers(),
                plain.elections(), CapitalGainsHarness.inputOf(bucket(2025, Optional.of("BUYBACK"))), plain.filing());
        return NodeHarness.with(pack).regime(plain.regime()).inputs(inputs).run(new OtherSourcesNode());
    }

    private record ReliefProbe(List<RelievedIncome> relieved, LocalDate instalmentDate) implements ComputationNode {
        @Override
        public NodeId produces() {
            return RELIEF_PROBE;
        }

        @Override
        public Set<NodeId> requires() {
            return Set.of(NodeIds.TAX_NETPAYABLE);
        }

        @Override
        public Set<RuleSetId> ruleSets() {
            return Set.of();
        }

        @Override
        public NodeResult evaluate(NodeContext ctx) {
            Money due = ctx.get(NodeIds.TAX_NETPAYABLE).asMoney();
            DefermentInterest rule = new DefermentInterest(
                    List.of(new DefermentInterest.Step(MonthDay.of(9, 15), Rate.percent("45"), Rate.percent("3"), Optional.empty())),
                    relieved, MonthDay.of(3, 31));
            return NodeResult.untraced(MoneyValue.of(new DefermentRelief(ctx, rule, due).at(instalmentDate).leftOut()));
        }
    }

    private static Money reliefLeftOut(List<RelievedIncome> relieved, LocalDate instalmentDate) {
        TaxYearId year = TaxYearId.of(2025);
        RulePack pack = new ClasspathRulePackProvider("rulepacks", Set.of(year),
                new JsonPackAssembler(LockedInstruments.of(year))).load(year);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        RegimeCode regime = plain.regime();
        OtherSourceItem base = new OtherSourceItem(OtherSourceKind.OTHER_INTEREST, Money.of("1500000"), Money.ZERO,
                Money.ZERO, Money.ZERO, false, Optional.of(LocalDate.of(2025, 5, 1)), Money.ZERO);
        SideVenue exchange = new SideVenue(Optional.of("NSE"), Optional.empty());
        BucketFacts facts = new BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(),
                LocalDate.of(2023, 4, 1), LocalDate.of(2025, 12, 20), SideVenue.UNRECORDED, exchange,
                Map.of(), Optional.empty(), Optional.of("BUYBACK"), CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        CapitalGainsInput buybackInput = CapitalGainsHarness.inputOf(new CapitalGainsInput.Bucket(
                Money.of("500000"), Money.of("200000"), List.of(), facts,
                Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()));
        FilingFacts paidByMarch = new FilingFacts(plain.filing().dueDate(), plain.filing().furnishedOn(),
                List.of(new FilingFacts.Payment(LocalDate.of(2026, 3, 25), Money.of("500000"))),
                plain.filing().taxAtSource(), plain.filing().selfAssessmentPaid(),
                plain.filing().declarations(), plain.filing().refundGrantedOn(), Optional.empty());
        EngineInputs inputs = new EngineInputs(year, regime, TemporalContext.forTaxYear(year, year.startsOn()),
                plain.entered().withOtherSourceItems(List.of(base)), plain.assessee(), plain.family(), plain.ledgers(),
                plain.elections(), buybackInput, paidByMarch);

        List<ComputationNode> nodes = new ArrayList<>(ShippedNodes.all());
        nodes.add(new ReliefProbe(relieved, instalmentDate));
        RegimeSpec original = pack.regimes().get(regime);
        List<NodeId> pipelineIds = new ArrayList<>(original.pipeline().nodeRefs());
        pipelineIds.add(RELIEF_PROBE);
        RegimeSpec spec = new RegimeSpec(original.code(), original.displayName(), original.provision1961(),
                original.provision2025(), original.appliesTo(), original.rateTable(), original.disallowances(),
                original.eligibility(), original.election(), original.lifecycle(), original.isDefault(),
                new PipelineSpec(pipelineIds), original.provenance());
        return PipelineRunner.run(NodeRegistry.of(nodes), pack, spec, inputs).valueOf(RELIEF_PROBE).asMoney();
    }

    @Test
    void defermentRelief_whenBuybackArisesAfterInstalment_separatesDividendAndCapitalGainsCategories() {
        LocalDate before = LocalDate.of(2025, 9, 15);
        LocalDate after = LocalDate.of(2026, 3, 15);

        // With the buyback, total income 20,00,000: 20,000 + 40,000 + 60,000 + 80,000 = 2,00,000, with 4% cess 2,08,000.
        // Without it, 15,00,000: 20,000 + 40,000 + 45,000 = 1,05,000, with cess 1,09,200. Left out: 98,800.
        Money dividendTax = Money.of("98800");
        assertThat(reliefLeftOut(List.of(RelievedIncome.DIVIDEND), before)).isEqualTo(dividendTax);
        assertThat(reliefLeftOut(List.of(RelievedIncome.DIVIDEND), after)).isEqualTo(Money.ZERO);
        assertThat(reliefLeftOut(List.of(RelievedIncome.CAPITAL_GAINS), before)).isEqualTo(Money.ZERO);
        assertThat(reliefLeftOut(List.of(RelievedIncome.CAPITAL_GAINS, RelievedIncome.DIVIDEND), before))
                .isEqualTo(dividendTax);
        assertThat(reliefLeftOut(List.of(RelievedIncome.CAPITAL_GAINS, RelievedIncome.DIVIDEND), after))
                .isEqualTo(Money.ZERO);
    }
}
