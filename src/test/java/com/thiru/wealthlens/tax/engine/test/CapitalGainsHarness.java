package com.thiru.wealthlens.tax.engine.test;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.node.CapitalGainsNode;
import com.thiru.wealthlens.tax.engine.node.OtherSourcesNode;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.pipeline.OtherSourcesHead;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * Runs {@link CapitalGainsNode} on the shipped pack of a year for a plain taxpayer, for tests outside
 * {@code CapitalGainsNodeTest} that put buckets to the engine — the charge rows (W-162a) and the path from
 * {@code portfolio}'s summary.
 */
public final class CapitalGainsHarness {

    private CapitalGainsHarness() {
    }

    /** The node's result for {@code input} in the tax year starting in {@code year}. */
    public static NodeResult run(int year, CapitalGainsInput input) {
        TaxYearId taxYear = TaxYearId.of(year);
        return NodeHarness.with(packOf(taxYear)).regime(NodeHarness.plainTaxpayer().regime()).inputs(inputsOf(taxYear, input))
                .run(new CapitalGainsNode());
    }

    /** The other-sources head the same buckets give in that year: a buyback's dividend, where the year's rule makes one. */
    public static OtherSourcesHead otherSources(int year, CapitalGainsInput input) {
        TaxYearId taxYear = TaxYearId.of(year);
        return (OtherSourcesHead) NodeHarness.with(packOf(taxYear)).regime(NodeHarness.plainTaxpayer().regime()).inputs(inputsOf(taxYear, input))
                .run(new OtherSourcesNode()).value();
    }

    private static RulePack packOf(TaxYearId taxYear) {
        return new ClasspathRulePackProvider("rulepacks", Set.of(taxYear),
                new JsonPackAssembler(LockedInstruments.of(taxYear))).load(taxYear);
    }

    private static EngineInputs inputsOf(TaxYearId taxYear, CapitalGainsInput input) {
        EngineInputs plain = NodeHarness.plainTaxpayer();
        return new EngineInputs(taxYear, plain.regime(),
                TemporalContext.forTaxYear(taxYear, taxYear.startsOn().plusMonths(5)), plain.entered(),
                plain.assessee(), plain.family(), plain.ledgers(), plain.elections(), input, plain.filing());
    }

    /** {@code buckets} as one run's input. */
    public static CapitalGainsInput inputOf(CapitalGainsInput.Bucket... buckets) {
        return new CapitalGainsInput(List.of(buckets), Instant.parse("2026-04-15T10:00:00Z"), "run-1");
    }
}
