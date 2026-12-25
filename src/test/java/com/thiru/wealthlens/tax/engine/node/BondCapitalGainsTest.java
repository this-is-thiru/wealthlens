package com.thiru.wealthlens.tax.engine.node;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.SideVenue;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.pipeline.BucketOutcome;
import com.thiru.wealthlens.tax.engine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.test.LockedInstruments;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A bond or debenture's sale or redemption (W-437c, D-1088). Every expected value is read from the law the rows cite, by hand:
 * twelve months for a bond listed on a recognised exchange (1961 s.2(42A) first proviso; 2025 s.2(101)(b)(i)), "not more than"
 * being short-term in calendar months (D-303); an unlisted bond or debenture, and a Market Linked Debenture listed or not,
 * short-term whatever the holding (1961 s.50AA; 2025 s.76(1), (2)); a short-term gain at the slab rates and a long-term one under
 * s.112 / s.197. Listing is the instrument's registered fact, not the sale's venue: an issuer's redemption of a listed bond is
 * off-exchange. Each bucket's gain is its consideration of 1000, at no cost.
 */
class BondCapitalGainsTest {

    private static final String NOT_PAID = "NOT_PAID";

    private static RulePack pack(int year) {
        TaxYearId taxYear = TaxYearId.of(year);
        return new ClasspathRulePackProvider("rulepacks", Set.of(taxYear),
                new JsonPackAssembler(LockedInstruments.of(taxYear))).load(taxYear);
    }

    private static NodeResult result(int year, CapitalGainsInput.Bucket bucket) {
        TaxYearId taxYear = TaxYearId.of(year);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        EngineInputs inputs = new EngineInputs(taxYear, plain.regime(),
                TemporalContext.forTaxYear(taxYear, taxYear.startsOn().plusMonths(5)), plain.entered(),
                plain.assessee(), plain.family(), plain.ledgers(), plain.elections(),
                new CapitalGainsInput(List.of(bucket), Instant.parse("2026-04-15T10:00:00Z"), "run-1"), plain.filing());
        return NodeHarness.with(pack(year)).regime(plain.regime()).inputs(inputs).run(new CapitalGainsNode());
    }

    /** A bond bucket; {@code facts} is listed/market-linked as 0 or 1, as the adapter passes a registered bond's facts. */
    private static CapitalGainsInput.Bucket bond(String acquiredOn, String transferredOn, String sold, String facts) {
        String[] flags = facts.split("/");
        BucketFacts bucketFacts = new BucketFacts("BOND", NOT_PAID, NOT_PAID, "PURCHASE", Optional.empty(), LocalDate.parse(acquiredOn),
                LocalDate.parse(transferredOn), SideVenue.UNRECORDED, new SideVenue(Optional.of(sold), Optional.empty()),
                Map.of("capitalgains.bond.listed", Long.parseLong(flags[0]), "capitalgains.bond.marketlinked", Long.parseLong(flags[1])),
                Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        return new CapitalGainsInput.Bucket(Money.of("1000"), Money.ZERO, List.of(), bucketFacts, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    @ParameterizedTest(name = "TY {0}: {1} → {2} on {3}, listed/linked {4}")
    @CsvSource({
        "2025, 2024-06-02, 2025-06-02, NSE, 1/0, SHORT_TERM_SLAB, CG-TERM-BOND-LISTED",
        "2025, 2024-06-02, 2025-06-03, NSE, 1/0, LONG_TERM_OTHER, CG-TERM-BOND-LISTED",
        "2026, 2025-06-02, 2026-06-02, BSE, 1/0, SHORT_TERM_SLAB, CG-TERM-BOND-LISTED",
        "2026, 2025-06-02, 2026-06-03, BSE, 1/0, LONG_TERM_OTHER, CG-TERM-BOND-LISTED",
        "2025, 2022-06-01, 2025-06-01, OFF_EXCHANGE, 1/0, LONG_TERM_OTHER, CG-TERM-BOND-LISTED",
        "2026, 2023-06-01, 2026-06-01, OFF_EXCHANGE, 1/0, LONG_TERM_OTHER, CG-TERM-BOND-LISTED",
        "2025, 2020-06-01, 2025-06-01, OFF_EXCHANGE, 0/0, SHORT_TERM_SLAB, CG-TERM-BOND-UNLISTED",
        "2026, 2021-06-01, 2026-06-01, OFF_EXCHANGE, 0/0, SHORT_TERM_SLAB, CG-TERM-BOND-UNLISTED",
        "2025, 2020-06-01, 2025-06-01, NSE, 1/1, SHORT_TERM_SLAB, CG-TERM-BOND-MARKET-LINKED",
        "2026, 2021-06-01, 2026-06-01, OFF_EXCHANGE, 0/1, SHORT_TERM_SLAB, CG-TERM-BOND-MARKET-LINKED"
    })
    void evaluate_whenABondIsSoldOrRedeemed_takesTheTermItsFactsGiveAndThePart(int year, String acquiredOn, String transferredOn,
            String sold, String facts, String part, String row) {
        // Given
        CapitalGainsInput.Bucket bucket = bond(acquiredOn, transferredOn, sold, facts);

        // When
        NodeResult result = result(year, bucket);

        // Then
        CapitalGainsHead head = (CapitalGainsHead) result.value();
        BucketOutcome outcome = head.bucketOutcomes().getFirst();
        assertThat(head.part(new CapitalGainsPart(part))).isEqualTo(Money.of("1000"));
        assertThat(head.total()).isEqualTo(Money.of("1000"));
        assertThat(outcome.term().orElseThrow().row().value()).isEqualTo(row);
    }
}
