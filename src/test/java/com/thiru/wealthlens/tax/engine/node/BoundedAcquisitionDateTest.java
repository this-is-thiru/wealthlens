package com.thiru.wealthlens.tax.engine.node;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.DateBound;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.SideVenue;
import com.thiru.wealthlens.tax.engine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.test.CapitalGainsHarness;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Hand figures 1 – 4 of W-597 (D-1432): a bounded acquisition date decided by the tax year's pack rules. */
class BoundedAcquisitionDateTest {

    private static final SideVenue NSE_DELIVERY = new SideVenue(Optional.of("NSE"), Optional.of("DELIVERY"));

    @Test
    void evaluate_whenBoundIsOnOrBefore20190502_refusesNaming20180201() {
        // Given — W-597 figure 1: listed equity, STT paid both sides, ON_OR_BEFORE 2019-05-02, sold 2024-08-01 (NSE)
        CapitalGainsInput input = CapitalGainsHarness.inputOf(equityBucket(
                LocalDate.of(2019, 5, 2), DateBound.ON_OR_BEFORE, LocalDate.of(2024, 8, 1)));

        // When / Then — latest pack ItemDateBefore <= 2019-05-02 is 2018-02-01 since W-586d's CG-COST-GRANDFATHER (D-1441 C5)
        assertThatThrownBy(() -> CapitalGainsHarness.run(2025, input))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("2019-05-02")
                .hasMessageContaining("2018-02-01");
    }

    @Test
    void evaluate_whenBoundIsOnOrBefore20040930_refusesNaming20010401() {
        // Given — W-597 figure 2a: bound tightened before 2004-10-01, still at or after 2001-04-01
        CapitalGainsInput input = CapitalGainsHarness.inputOf(equityBucket(
                LocalDate.of(2004, 9, 30), DateBound.ON_OR_BEFORE, LocalDate.of(2024, 8, 1)));

        // When / Then — latest pack ItemDateBefore <= 2004-09-30 is 2001-04-01
        assertThatThrownBy(() -> CapitalGainsHarness.run(2025, input))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("2004-09-30")
                .hasMessageContaining("2001-04-01");
    }

    @Test
    void evaluate_whenBoundIsOnOrBefore20010331_computesAsExactBucket() {
        // Given — W-597 figure 2b: no pack ItemDateBefore <= 2001-03-31, and 2001-03-31 + 12m + 1d <= 2024-08-01 (long-term)
        // A pre-2018 listed share needs its 31-Jan-2018 value (W-586d); ₹1 is below its cost, so the cost stands
        CapitalGainsInput bounded = valuedBelowCost(CapitalGainsHarness.inputOf(equityBucket(
                LocalDate.of(2001, 3, 31), DateBound.ON_OR_BEFORE, LocalDate.of(2024, 8, 1))));
        CapitalGainsInput exact = valuedBelowCost(CapitalGainsHarness.inputOf(equityBucket(
                LocalDate.of(2001, 3, 31), DateBound.EXACT, LocalDate.of(2024, 8, 1))));

        // When
        CapitalGainsHead boundedHead = (CapitalGainsHead) CapitalGainsHarness.run(2025, bounded).value();
        CapitalGainsHead exactHead = (CapitalGainsHead) CapitalGainsHarness.run(2025, exact).value();

        // Then — computed identically to the exact bucket dated 2001-03-31
        assertThat(boundedHead.parts()).isEqualTo(exactHead.parts());
        assertThat(boundedHead.bucketOutcomes().getFirst().gain()).isEqualTo(Money.of("32000"));
    }

    @Test
    void evaluate_whenBoundIsShortTermAtBoundDate_refusesNamingThePeriod() {
        // Given — W-597 figure 3: ON_OR_BEFORE 2026-03-01, sold 2026-06-01 (listed equity, 12-month period)
        CapitalGainsInput input = CapitalGainsHarness.inputOf(equityBucket(
                LocalDate.of(2026, 3, 1), DateBound.ON_OR_BEFORE, LocalDate.of(2026, 6, 1)));

        // When / Then — refused naming the 12-month holding period
        assertThatThrownBy(() -> CapitalGainsHarness.run(2026, input))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("2026-03-01")
                .hasMessageContaining("more than 12 months");
    }

    @Test
    void evaluate_whenExactBucketHasDateAfterPackThresholds_computesUnchanged() {
        // Given — W-597 figure 4: exact buckets are unaffected
        CapitalGainsInput input = CapitalGainsHarness.inputOf(equityBucket(
                LocalDate.of(2019, 5, 2), DateBound.EXACT, LocalDate.of(2024, 8, 1)));

        // When
        CapitalGainsHead head = (CapitalGainsHead) CapitalGainsHarness.run(2025, input).value();

        // Then
        assertThat(head.bucketOutcomes()).hasSize(1);
        assertThat(head.bucketOutcomes().getFirst().gain()).isEqualTo(Money.of("32000"));
    }

    @Test
    void evaluate_whenDeemedShortTermBoundClearsAllPackThresholds_computesAsExactBucket() {
        // Given — W-597 C2 (b): a market-linked debenture is deemed short-term (no period), so before 2001-04-01 it is decided
        BucketFacts boundedFacts = new BucketFacts("BOND", "NOT_PAID", "NOT_PAID", "PURCHASE", Optional.empty(),
                LocalDate.of(2001, 3, 31), LocalDate.of(2025, 6, 1), SideVenue.UNRECORDED, SideVenue.UNRECORDED,
                Map.of("capitalgains.bond.listed", 1L, "capitalgains.bond.marketlinked", 1L),
                Optional.empty(), Optional.empty(), DateBound.ON_OR_BEFORE, "UNSTATED");
        BucketFacts exactFacts = new BucketFacts("BOND", "NOT_PAID", "NOT_PAID", "PURCHASE", Optional.empty(),
                LocalDate.of(2001, 3, 31), LocalDate.of(2025, 6, 1), SideVenue.UNRECORDED, SideVenue.UNRECORDED,
                Map.of("capitalgains.bond.listed", 1L, "capitalgains.bond.marketlinked", 1L),
                Optional.empty(), Optional.empty(), DateBound.EXACT, "UNSTATED");
        CapitalGainsInput bounded = CapitalGainsHarness.inputOf(new CapitalGainsInput.Bucket(
                Money.of("50000"), Money.of("40000"), List.of(), boundedFacts, Optional.empty(), Optional.empty(),
                List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()));
        CapitalGainsInput exact = CapitalGainsHarness.inputOf(new CapitalGainsInput.Bucket(
                Money.of("50000"), Money.of("40000"), List.of(), exactFacts, Optional.empty(), Optional.empty(),
                List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()));

        // When
        CapitalGainsHead boundedHead = (CapitalGainsHead) CapitalGainsHarness.run(2025, bounded).value();
        CapitalGainsHead exactHead = (CapitalGainsHead) CapitalGainsHarness.run(2025, exact).value();

        // Then
        assertThat(boundedHead.parts()).isEqualTo(exactHead.parts());
    }

    private static CapitalGainsInput.Bucket equityBucket(LocalDate acquiredOn, DateBound bound, LocalDate transferredOn) {
        BucketFacts facts = new BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(),
                acquiredOn, transferredOn, NSE_DELIVERY, NSE_DELIVERY, Map.of(), Optional.empty(), Optional.empty(), bound, "UNSTATED");
        return new CapitalGainsInput.Bucket(Money.of("72000"), Money.of("40000"), List.of(), facts,
                Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty());
    }

    private static CapitalGainsInput valuedBelowCost(CapitalGainsInput input) {
        return new CapitalGainsInput(input.buckets(), input.asOf(), input.portfolioComputationRef(), Map.of(0,
                new CapitalGainsInput.InstrumentValues(List.of("ACME"), List.of(new CapitalGainsInput.Valuation(
                        LocalDate.of(2018, 1, 31), Money.of("1"), Optional.empty())), Map.of(), List.of(), List.of())));
    }
}
