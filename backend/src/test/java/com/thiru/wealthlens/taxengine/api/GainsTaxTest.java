package com.thiru.wealthlens.taxengine.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.taxengine.input.CapitalGainsInput;
import com.thiru.wealthlens.taxengine.input.EngineInputs;
import com.thiru.wealthlens.taxengine.node.CapitalGainsNode;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxengine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.taxengine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.taxengine.test.CapitalGainsHarness;
import com.thiru.wealthlens.taxengine.test.NodeHarness;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The flat-rate tax on TY 2024-25's gains by the day of sale (W-639): Finance (No. 2) Act, 2024 ss.29 – 31. Every figure is worked by
 * hand from the Act's rates: before 23-7-2024 and from it, 15% and 20% (short-term), 10% and 12.5% (s.112A, over ₹1,25,000 in the
 * year), 20% and 12.5% (other long-term).
 */
class GainsTaxTest {

    private static final LocalDate BEFORE = LocalDate.of(2024, 7, 22);
    private static final LocalDate FROM = LocalDate.of(2024, 7, 23);
    private static final LocalDate LONG_AGO = LocalDate.of(2021, 1, 4);
    private static final LocalDate RECENTLY = LocalDate.of(2024, 4, 3);

    private static final TaxCalculator CALCULATOR = new TaxCalculator(new TaxLaw(
            ShippedRulePacks.compile("rulepacks", Set.of(TaxYearId.of(2025))).withGainsOnly("rulepacks",
                    Set.of(TaxYearId.of(2023), TaxYearId.of(2024)), new CapitalGainsNode().ruleSets())));

    private static CapitalGainsInput.Bucket share(LocalDate bought, LocalDate sold, long gain) {
        return sale("EQUITY", "PAID", bought, sold, gain, Map.of());
    }

    /** A sale at a cost of ₹10,00,000, so a loss leaves a consideration above nil. */
    private static CapitalGainsInput.Bucket sale(String asset, String stt, LocalDate bought, LocalDate sold, long gain,
            Map<String, Long> counts) {
        CapitalGainsInput.SideVenue venue = new CapitalGainsInput.SideVenue(Optional.of("NSE"), Optional.of("DELIVERY"));
        CapitalGainsInput.BucketFacts facts = new CapitalGainsInput.BucketFacts(asset, stt, stt, "PURCHASE", Optional.empty(),
                bought, sold, venue, venue, counts, Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        return new CapitalGainsInput.Bucket(Money.ofExact(BigDecimal.valueOf(1_000_000 + gain)), Money.of("1000000"), List.of(), facts,
                Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static Optional<GainsTax> taxOf(int year, CapitalGainsInput.Bucket... buckets) {
        EngineInputs plain = NodeHarness.plainTaxpayer();
        TaxYearId taxYear = TaxYearId.of(year);
        return CALCULATOR.gainsTax(new EngineInputs(taxYear, plain.regime(), TemporalContext.forTaxYear(taxYear, taxYear.endsOn()),
                plain.entered(), plain.assessee(), plain.family(), plain.ledgers(), plain.elections(),
                CapitalGainsHarness.inputOf(buckets), plain.filing()));
    }

    private static GainsTax tax(CapitalGainsInput.Bucket... buckets) {
        return taxOf(2024, buckets).orElseThrow();
    }

    @Test
    void gainsTax_whenListedLongTermGainsFallOnBothSides_sharesOneExemptAmountBetweenThem() {
        // When — 2,00,000 before the day and 1,00,000 from it
        GainsTax tax = tax(share(LONG_AGO, BEFORE, 200_000), share(LONG_AGO, FROM, 100_000));

        // Then — the later 1,00,000 is untaxed, and 25,000 of the earlier: 1,75,000 at 10%
        assertThat(tax.tax()).contains(Money.of("17500"));
        assertThat(tax.lines()).extracting(GainsTax.Line::exempt).containsExactly(Money.of("100000"), Money.of("25000"));
        assertThat(tax.lines()).extracting(line -> line.rate().orElseThrow()).containsExactly("12.5%", "10%");
        assertThat(tax.leavesOut()).contains("surcharge and cess");
    }

    @Test
    void gainsTax_whenShortTermGainsFallOnBothSides_taxesEachAtItsDaysRate() {
        // When / Then — 10,000 at 15% and 10,000 at 20%
        assertThat(tax(share(RECENTLY, BEFORE, 10_000), share(RECENTLY, FROM, 10_000)).tax()).contains(Money.of("3500"));
    }

    @Test
    void gainsTax_whenAShortTermLossMeetsAGainOfTheOtherSide_taxesWhatIsLeft() {
        // When / Then — 50,000 less 30,000 is 20,000 at 15%
        GainsTax tax = tax(share(RECENTLY, BEFORE, 50_000), share(RECENTLY, FROM, -30_000));
        assertThat(tax.tax()).contains(Money.of("3000"));
        assertThat(tax.shortTermLossLeft()).isEqualTo(Money.ZERO);
    }

    @Test
    void gainsTax_whenALongTermLossMeetsAShortTermGain_leavesTheLossUnused() {
        // When / Then — a long-term loss reaches long-term gains only: 50,000 at 15%
        GainsTax tax = tax(share(RECENTLY, BEFORE, 50_000), share(LONG_AGO, FROM, -40_000));
        assertThat(tax.tax()).contains(Money.of("7500"));
        assertThat(tax.longTermLossLeft()).isEqualTo(Money.of("40000"));
    }

    @ParameterizedTest(name = "{0} STT {1}, listed {2}, sold {3}: {4}")
    @CsvSource({
        // a listed bond: 10% of the gain before the day, 12.5% from it
        "BOND, NOT_PAID, 1, 2024-07-22, 1000",
        "BOND, NOT_PAID, 1, 2024-07-23, 1250",
        // a share on which no STT was paid, from the day
        "EQUITY, NOT_PAID, 0, 2024-07-23, 1250"
    })
    void gainsTax_whenAnotherLongTermGainIsMade_readsItsDaysRate(String asset, String stt, long listed, LocalDate sold, String expected) {
        // Given
        Map<String, Long> counts = "BOND".equals(asset) ? Map.of("capitalgains.bond.listed", listed, "capitalgains.bond.marketlinked", 0L)
                : Map.of();

        // When / Then
        assertThat(tax(sale(asset, stt, LONG_AGO, sold, 10_000, counts)).tax()).contains(Money.of(expected));
    }

    @Test
    void gainsTax_whenTheActLimitsASalesTaxBySecondCalculation_saysSoAndShowsNoTax() {
        // When — a share sold without STT before the day: 20% of the indexed gain, but no more than 10% of the gain before indexing
        GainsTax tax = tax(sale("EQUITY", "NOT_PAID", LONG_AGO, BEFORE, 900_000, Map.of()), share(RECENTLY, FROM, 10_000));

        // Then
        assertThat(tax.tax()).isEmpty();
        assertThat(tax.lines()).isEmpty();
        assertThat(tax.notWorkedOut().orElseThrow()).contains("The sale on 2024-07-22").contains("not worked out");
    }

    @Test
    void gainsTax_whenAGainIsTaxedAtSlabRates_showsItWithNoRateOrTax() {
        // When / Then
        GainsTax tax = tax(sale("EQUITY", "NOT_PAID", RECENTLY, FROM, 10_000, Map.of()));
        assertThat(tax.lines()).singleElement().satisfies(line -> {
            assertThat(line.gain()).isEqualTo(Money.of("10000"));
            assertThat(line.rate()).isEmpty();
            assertThat(line.tax()).isEmpty();
        });
        assertThat(tax.tax()).contains(Money.ZERO);
    }

    @ParameterizedTest
    @CsvSource({"2023, 2023-07-10", "2025, 2025-07-10"})
    void gainsTax_whenTheYearsRatesDoNotTurnOnTheDay_isEmpty(int year, LocalDate sold) {
        assertThat(taxOf(year, share(LONG_AGO, sold, 10_000))).isEmpty();
    }
}
