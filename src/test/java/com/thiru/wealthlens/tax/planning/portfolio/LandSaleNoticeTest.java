package com.thiru.wealthlens.tax.planning.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.SideVenue;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.node.CapitalGainsNode;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.test.CapitalGainsHarness;
import com.thiru.wealthlens.tax.engine.test.LockedInstruments;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import com.thiru.wealthlens.tax.engine.trace.Notice;
import com.thiru.wealthlens.tax.engine.trace.Severity;
import com.thiru.wealthlens.tax.engine.trace.TraceAnnotation;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * The notices a land or building sale carries (W-088g4, D-432): for land held before 1-4-2001 with no value entered, the
 * option to take its fair market value then as its cost (2025 s.90(9); 1961 s.55(2)(b); W-088g8), which is
 * {@code RS-CG-FAIR-MARKET-VALUE}'s row. The agreement-date stamp-duty value is built (W-088g6b), so no
 * {@code RS-CG-NOT-MODELLED} row is left to reach a land sale ({@link NotModelledNoticeTest} keeps that notice proven). A
 * notice moves no number.
 */
class LandSaleNoticeTest {

    private static final RuleId FAIR_MARKET_VALUE = new RuleId("CG-COST-FAIR-MARKET-VALUE");

    private static final RuleId LAND_TERM = new RuleId("CG-TERM-LAND-BUILDING");

    private static final LocalDate SOLD_2026 = LocalDate.of(2026, 9, 1);

    private static RulePack pack(TaxYearId taxYear) {
        return new ClasspathRulePackProvider("rulepacks", Set.of(taxYear),
                new JsonPackAssembler(LockedInstruments.of(taxYear))).load(taxYear);
    }

    private static CapitalGainsInput.Bucket land(LocalDate bought, LocalDate sold) {
        BucketFacts facts = new BucketFacts("LAND_OR_BUILDING", "UNKNOWN", "UNKNOWN", "PURCHASE", Optional.empty(),
                bought, sold, SideVenue.UNRECORDED, SideVenue.UNRECORDED, Map.of(), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        // The stamp duty value is entered and equals the price, so the deeming row moves nothing and files no notice.
        return new CapitalGainsInput.Bucket(Money.of("4000000"), Money.of("1000000"), List.of(), facts,
                Optional.of(Money.of("4000000")), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static NodeResult run(int year, CapitalGainsInput.Bucket bucket) {
        return run(year, CapitalGainsHarness.inputOf(bucket));
    }

    private static NodeResult run(int year, CapitalGainsInput capitalGains) {
        TaxYearId taxYear = TaxYearId.of(year);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        EngineInputs inputs = new EngineInputs(taxYear, plain.regime(),
                TemporalContext.forTaxYear(taxYear, taxYear.startsOn().plusMonths(5)), plain.entered(),
                plain.assessee(), plain.family(), plain.ledgers(), plain.elections(),
                capitalGains, plain.filing());
        return NodeHarness.with(pack(taxYear)).regime(plain.regime()).inputs(inputs).run(new CapitalGainsNode());
    }

    /** Each notice's rule and severity. */
    private static Map<RuleId, Severity> severities(NodeResult result) {
        return result.annotations().stream()
                .flatMap(annotation -> annotation.notices().stream())
                .collect(Collectors.toMap(notice -> notice.relatedRules().getFirst(), Notice::severity));
    }

    private static int termLine(NodeResult result) {
        return result.trace().stream().filter(line -> line.rule().equals(LAND_TERM)).map(TraceLine::sequence)
                .findFirst().orElseThrow();
    }

    @Test
    void evaluate_whenLandBoughtAfter2001IsSold_noticesNothing() {
        // Given / When — a plot bought 2015-06-01 and sold in TY 2026-27
        NodeResult result = run(2026, land(LocalDate.of(2015, 6, 1), SOLD_2026));

        // Then — the agreement-date stamp-duty value (W-088g6b) and the cost of improvement (W-088g7) are computed, so no
        // notice stands for either
        assertThat(result.annotations()).isEmpty();
    }

    @Test
    void evaluate_whenLandBoughtBefore2001IsSold_noticesTheFairMarketValueOptionToo() {
        // Given / When — bought the day before 1-4-2001
        NodeResult result = run(2026, land(LocalDate.of(2001, 3, 31), SOLD_2026));

        // Then
        assertThat(severities(result)).containsExactlyInAnyOrderEntriesOf(Map.of(FAIR_MARKET_VALUE, Severity.ATTENTION));
        assertThat(result.annotations()).extracting(TraceAnnotation::sequence).containsOnly(termLine(result));
    }

    @Test
    void evaluate_whenLandBoughtOn1April2001IsSold_leavesTheFairMarketValueOptionOut() {
        // Given / When — bought on the day itself: "before" does not reach it
        NodeResult result = run(2026, land(LocalDate.of(2001, 4, 1), SOLD_2026));

        // Then
        assertThat(result.annotations()).isEmpty();
    }

    @Test
    void evaluate_whenEquityIsSold_noticesNothing() {
        // Given — listed equity sold on NSE with STT paid both sides
        SideVenue nse = new SideVenue(Optional.of("NSE"), Optional.empty());
        CapitalGainsInput.Bucket shares = new CapitalGainsInput.Bucket(Money.of("2000000"), Money.of("1000000"),
                List.of(), new BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(),
                        LocalDate.of(1999, 6, 1), SOLD_2026, nse, nse, Map.of(), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED"), Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());

        // When
        CapitalGainsInput input = CapitalGainsHarness.inputOf(shares);
        var valuation = new CapitalGainsInput.Valuation(LocalDate.of(2018, 1, 31), shares.cost(), Optional.empty());
        var values = new CapitalGainsInput.InstrumentValues(List.of("INFY"), List.of(valuation), Map.of(), List.of(), List.of());
        NodeResult result = run(2026, new CapitalGainsInput(input.buckets(), input.asOf(), input.portfolioComputationRef(),
                Map.of(0, values)));

        // Then
        assertThat(result.annotations()).isEmpty();
    }
}
