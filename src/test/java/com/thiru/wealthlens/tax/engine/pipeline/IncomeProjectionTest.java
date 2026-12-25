package com.thiru.wealthlens.tax.engine.pipeline;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.SideVenue;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.node.CapitalGainsNode;
import com.thiru.wealthlens.tax.engine.node.OtherSourcesNode;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.regime.PipelineSpec;
import com.thiru.wealthlens.tax.engine.rules.regime.RegimeSpec;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.test.CapitalGainsHarness;
import com.thiru.wealthlens.tax.engine.test.LockedInstruments;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class IncomeProjectionTest {
    private static final NodeId COMBINED = new NodeId("probe.combined");
    private static final NodeId PROJECTED = new NodeId("probe.projected");

    private record Combined() implements ComputationNode {
        public NodeId produces() { return COMBINED; }
        public Set<NodeId> requires() { return Set.of(NodeIds.CAPITALGAINS_INCOME, NodeIds.OTHERSOURCES_INCOME); }
        public Set<RuleSetId> ruleSets() { return Set.of(); }
        public NodeResult evaluate(NodeContext ctx) {
            CapitalGainsHead gains = ctx.get(NodeIds.CAPITALGAINS_INCOME, CapitalGainsHead.class);
            Money gain = gains.bucketOutcomes().isEmpty() ? Money.ZERO : gains.bucketOutcomes().getFirst().gain();
            return NodeResult.untraced(MoneyValue.of(gain.plus(ctx.get(NodeIds.OTHERSOURCES_INCOME).asMoney())));
        }
    }

    private record Projected(IncomeProjection projection) implements ComputationNode {
        public NodeId produces() { return PROJECTED; }
        public Set<NodeId> requires() { return Set.of(COMBINED); }
        public Set<RuleSetId> ruleSets() { return Set.of(); }
        public NodeResult evaluate(NodeContext ctx) {
            return NodeResult.untraced(ctx.recomputedOn(COMBINED, ctx.inputs(), projection));
        }
    }

    private static Money projected(IncomeProjection projection) {
        TaxYearId year = TaxYearId.of(2025);
        RulePack pack = new ClasspathRulePackProvider("rulepacks", Set.of(year),
                new JsonPackAssembler(LockedInstruments.of(year))).load(year);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        SideVenue exchange = new SideVenue(Optional.of("NSE"), Optional.empty());
        BucketFacts facts = new BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(),
                LocalDate.of(2023, 4, 1), LocalDate.of(2025, 12, 20), SideVenue.UNRECORDED, exchange,
                Map.of(), Optional.empty(), Optional.of("BUYBACK"), CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        CapitalGainsInput.Bucket bucket = new CapitalGainsInput.Bucket(Money.of("100000"), Money.of("60000"),
                List.of(), facts, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty());
        EngineInputs inputs = new EngineInputs(year, plain.regime(), TemporalContext.forTaxYear(year, year.startsOn()),
                plain.entered(), plain.assessee(), plain.family(), plain.ledgers(), plain.elections(),
                CapitalGainsHarness.inputOf(bucket), plain.filing());
        List<ComputationNode> nodes = List.of(new CapitalGainsNode(), new OtherSourcesNode(), new Combined(), new Projected(projection));
        RegimeSpec original = pack.regimes().get(plain.regime());
        RegimeSpec regime = new RegimeSpec(original.code(), original.displayName(), original.provision1961(),
                original.provision2025(), original.appliesTo(), original.rateTable(), original.disallowances(),
                original.eligibility(), original.election(), original.lifecycle(), original.isDefault(),
                new PipelineSpec(nodes.stream().map(ComputationNode::produces).toList()), original.provenance());
        return PipelineRunner.run(NodeRegistry.of(nodes), pack, regime, inputs).valueOf(PROJECTED).asMoney();
    }

    @Test
    void recomputedOn_whenEachIncomeIsExcluded_recomputesThemIndependently() {
        assertThat(projected(IncomeProjection.ALL)).isEqualTo(Money.of("40000"));
        assertThat(projected(new IncomeProjection(Set.of(0), Set.of()))).isEqualTo(Money.of("100000"));
        assertThat(projected(new IncomeProjection(Set.of(), Set.of(0)))).isEqualTo(Money.of("-60000"));
        assertThat(projected(new IncomeProjection(Set.of(0), Set.of(0)))).isEqualTo(Money.ZERO);
    }
}
