package com.thiru.wealthlens.taxengine.node;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.taxengine.input.CapitalGainsInput;
import com.thiru.wealthlens.taxengine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.taxengine.input.CapitalGainsInput.SideVenue;
import com.thiru.wealthlens.taxengine.input.EngineInputs;
import com.thiru.wealthlens.taxengine.input.FilingFacts;
import com.thiru.wealthlens.taxengine.input.OtherSourceItem;
import com.thiru.wealthlens.taxengine.input.OtherSourceKind;
import com.thiru.wealthlens.taxengine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.taxengine.pipeline.ComputationNode;
import com.thiru.wealthlens.taxengine.pipeline.MoneyValue;
import com.thiru.wealthlens.taxengine.pipeline.NodeContext;
import com.thiru.wealthlens.taxengine.pipeline.NodeRegistry;
import com.thiru.wealthlens.taxengine.pipeline.NodeResult;
import com.thiru.wealthlens.taxengine.pipeline.OtherSourcesHead;
import com.thiru.wealthlens.taxengine.pipeline.PipelineRunner;
import com.thiru.wealthlens.taxengine.rules.definition.DefermentInterest;
import com.thiru.wealthlens.taxengine.rules.definition.DefermentInterest.RelievedIncome;
import com.thiru.wealthlens.taxengine.rules.generated.NodeIds;
import com.thiru.wealthlens.taxengine.rules.generated.RuleIds;
import com.thiru.wealthlens.taxengine.rules.id.NodeId;
import com.thiru.wealthlens.taxengine.rules.id.RegimeCode;
import com.thiru.wealthlens.taxengine.rules.id.RuleSetId;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxengine.rules.money.Rate;
import com.thiru.wealthlens.taxengine.rules.pack.RulePack;
import com.thiru.wealthlens.taxengine.rules.regime.PipelineSpec;
import com.thiru.wealthlens.taxengine.rules.regime.RegimeSpec;
import com.thiru.wealthlens.taxengine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.taxengine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.taxengine.test.CapitalGainsHarness;
import com.thiru.wealthlens.taxengine.test.LockedInstruments;
import com.thiru.wealthlens.taxengine.test.NodeHarness;
import com.thiru.wealthlens.taxengine.trace.Severity;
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
                exchange, Map.of(), Optional.empty(), action);
        return new CapitalGainsInput.Bucket(Money.of("100000"), Money.of("60000"), List.of(), facts,
                Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static OtherSourcesHead otherSources(int year, CapitalGainsInput input) {
        TaxYearId taxYear = TaxYearId.of(year);
        RulePack pack = new ClasspathRulePackProvider("rulepacks", Set.of(taxYear),
                new JsonPackAssembler(LockedInstruments.of(taxYear))).load(taxYear);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        EngineInputs inputs = new EngineInputs(taxYear, plain.regime(),
                TemporalContext.forTaxYear(taxYear, taxYear.startsOn().plusMonths(5)), plain.entered(),
                plain.assessee(), plain.family(), plain.ledgers(), plain.elections(), input, plain.filing());
        return (OtherSourcesHead) NodeHarness.with(pack).regime(plain.regime()).inputs(inputs)
                .run(new OtherSourcesNode()).value();
    }

    @Test
    void run_whenBuybackIn2025_chargesDividendAndCapitalLoss() {
        CapitalGainsInput input = CapitalGainsHarness.inputOf(bucket(2025, Optional.of("BUYBACK")));
        NodeResult gainsResult = CapitalGainsHarness.run(2025, input);
        CapitalGainsHead gains = (CapitalGainsHead) gainsResult.value();
        assertThat(gains.bucketOutcomes().getFirst().consideration()).isEqualTo(Money.ZERO);
        assertThat(gains.bucketOutcomes().getFirst().gain()).isEqualTo(Money.of("-60000"));
        assertThat(gainsResult.trace()).anySatisfy(line -> assertThat(line.rule()).isEqualTo(RuleIds.CG_BUYBACK_NIL));
        OtherSourcesHead other = otherSources(2025, input);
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
            assertThat(otherSources(year, sale).derivedReceipts()).isEmpty();
        }
        CapitalGainsInput buyback = CapitalGainsHarness.inputOf(bucket(2026, Optional.of("BUYBACK")));
        NodeResult gainsResult = CapitalGainsHarness.run(2026, buyback);
        CapitalGainsHead gains = (CapitalGainsHead) gainsResult.value();
        assertThat(gains.bucketOutcomes().getFirst().gain()).isEqualTo(Money.of("40000"));
        assertThat(otherSources(2026, buyback).derivedReceipts()).isEmpty();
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
                Money.of("5000"), Money.ZERO, false, Optional.of(LocalDate.of(2025, 7, 1)));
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
                Money.ZERO, Money.ZERO, false, Optional.of(LocalDate.of(2025, 5, 1)));

        SideVenue exchange = new SideVenue(Optional.of("NSE"), Optional.empty());
        BucketFacts facts = new BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(),
                LocalDate.of(2023, 4, 1), LocalDate.of(2025, 12, 20), SideVenue.UNRECORDED, exchange,
                Map.of(), Optional.empty(), Optional.of("BUYBACK"));
        CapitalGainsInput buybackInput = CapitalGainsHarness.inputOf(new CapitalGainsInput.Bucket(
                Money.of("10000000"), Money.of("1000000"), List.of(), facts,
                Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()));
        EngineInputs withBuyback = new EngineInputs(year, regime, TemporalContext.forTaxYear(year, year.startsOn()),
                plain.entered().withOtherSourceItems(List.of(base)), plain.assessee(), plain.family(), plain.ledgers(),
                plain.elections(), buybackInput, plain.filing());

        OtherSourceItem extraInterest = new OtherSourceItem(OtherSourceKind.OTHER_INTEREST, Money.of("10000000"), Money.ZERO,
                Money.ZERO, Money.ZERO, false, Optional.of(LocalDate.of(2025, 12, 20)));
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

        assertThat(surchargeBuyback).isLessThan(surchargeInterest);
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
                Money.ZERO, Money.ZERO, false, Optional.of(LocalDate.of(2025, 5, 1)));
        SideVenue exchange = new SideVenue(Optional.of("NSE"), Optional.empty());
        BucketFacts facts = new BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(),
                LocalDate.of(2023, 4, 1), LocalDate.of(2025, 12, 20), SideVenue.UNRECORDED, exchange,
                Map.of(), Optional.empty(), Optional.of("BUYBACK"));
        CapitalGainsInput buybackInput = CapitalGainsHarness.inputOf(new CapitalGainsInput.Bucket(
                Money.of("500000"), Money.of("200000"), List.of(), facts,
                Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()));
        FilingFacts paidByMarch = new FilingFacts(plain.filing().dueDate(), plain.filing().furnishedOn(),
                List.of(new FilingFacts.Payment(LocalDate.of(2026, 3, 25), Money.of("500000"))),
                plain.filing().taxAtSource(), plain.filing().selfAssessmentPaid(),
                plain.filing().declarations(), plain.filing().refundGrantedOn());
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

        assertThat(reliefLeftOut(List.of(RelievedIncome.DIVIDEND), before)).isGreaterThan(Money.ZERO);
        assertThat(reliefLeftOut(List.of(RelievedIncome.DIVIDEND), after)).isEqualTo(Money.ZERO);
        assertThat(reliefLeftOut(List.of(RelievedIncome.CAPITAL_GAINS), before)).isEqualTo(Money.ZERO);
        assertThat(reliefLeftOut(List.of(RelievedIncome.CAPITAL_GAINS, RelievedIncome.DIVIDEND), before))
                .isGreaterThan(Money.ZERO);
        assertThat(reliefLeftOut(List.of(RelievedIncome.CAPITAL_GAINS, RelievedIncome.DIVIDEND), after))
                .isEqualTo(Money.ZERO);
    }
}
