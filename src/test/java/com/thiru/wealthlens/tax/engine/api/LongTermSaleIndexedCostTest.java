package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.DateBound;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.Individual;
import com.thiru.wealthlens.tax.engine.node.CapitalGainsNode;
import com.thiru.wealthlens.tax.engine.rules.condition.ResidentialStatus;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleIds;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.test.CapitalGainsHarness;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The gain of a long-term sale before 23-7-2024, measured with the indexed cost (1961 s.48 second proviso; W-640). The index is
 * 100 for 2001-02, 117 for 2005-06, 254 for 2015-16, 289 for 2019-20, 348 for 2023-24 and 363 for 2024-25; every figure is worked
 * by hand from those.
 */
class LongTermSaleIndexedCostTest {

    private static final ShippedRulePacks PACKS = ShippedRulePacks.compile("rulepacks", Set.of(TaxYearId.of(2025)))
            .withGainsOnly("rulepacks", Set.of(TaxYearId.of(2023), TaxYearId.of(2024)), new CapitalGainsNode().ruleSets());
    private static final TaxCalculator CALCULATOR = new TaxCalculator(new TaxLaw(PACKS));
    private static final LocalDate SOLD = LocalDate.of(2023, 6, 5);

    private static CapitalGainsInput.BucketFacts facts(String asset, String stt, String mode, LocalDate bought, LocalDate sold,
            DateBound bound) {
        boolean traded = !Set.of("LAND_OR_BUILDING", "MUTUAL_FUND").contains(asset);
        CapitalGainsInput.SideVenue venue = new CapitalGainsInput.SideVenue(Optional.of(traded ? "NSE" : "OFF_EXCHANGE"),
                Optional.of("DELIVERY"));
        Map<String, Map<String, Long>> counts = Map.of("MUTUAL_FUND", Map.of("capitalgains.fund.equity.listed", 0L,
                "capitalgains.fund.debt", 10000L, "capitalgains.fund.etf.units", 0L, "capitalgains.fund.etf.equity.listed", 0L,
                "capitalgains.fund.debtfund.units", 0L), "BOND", Map.of("capitalgains.bond.listed", 1L, "capitalgains.bond.marketlinked", 0L));
        return new CapitalGainsInput.BucketFacts(asset, stt, stt, mode, Optional.empty(), bought, sold, venue, venue,
                counts.getOrDefault(asset, Map.of()), Optional.empty(), Optional.empty(), bound, "UNSTATED");
    }

    private static CapitalGainsInput.Bucket sale(String price, CapitalGainsInput.BucketFacts facts,
            List<CapitalGainsInput.Improvement> improvements, Optional<CapitalGainsInput.PreviousOwner> previousOwner) {
        return new CapitalGainsInput.Bucket(Money.of(price), Money.of("1000"), List.of(), facts, Optional.empty(), Optional.empty(),
                improvements, Optional.empty(), previousOwner, Optional.empty(), Optional.empty());
    }

    private static CapitalGainsInput.Bucket sale(String asset, String stt, LocalDate bought, LocalDate sold, String price) {
        return sale(price, facts(asset, stt, "PURCHASE", bought, sold, DateBound.EXACT), List.of(), Optional.empty());
    }

    private static EngineInputs inputs(ResidentialStatus residence, CapitalGainsInput.Bucket bucket) {
        EngineInputs plain = NodeHarness.plainTaxpayer();
        TaxYearId year = TaxYearId.containing(bucket.facts().transferredOn());
        return new EngineInputs(year, plain.regime(), TemporalContext.forTaxYear(year, year.endsOn()), plain.entered(),
                new Individual(LocalDate.of(1985, 6, 15), residence, Optional.empty(), Optional.empty()), plain.family(),
                plain.ledgers(), plain.elections(), CapitalGainsHarness.inputOf(bucket), plain.filing());
    }

    private static ComputedTax.Bucket gainOf(ResidentialStatus residence, CapitalGainsInput.Bucket bucket) {
        return CALCULATOR.gains(inputs(residence, bucket)).getFirst();
    }

    @ParameterizedTest(name = "{0}, STT {1}, {2} to {3} for {4}: {5} {6}")
    @CsvSource({
        // 1,000 × 348 ÷ 289 = 1,204.15, so 1,500 leaves 295.85
        "MUTUAL_FUND, NOT_PAID, 2020-01-01, 2023-06-01, 1500, LONG_TERM, 295.85",
        "GOLD_BOND, NOT_PAID, 2019-06-03, 2023-06-05, 1500, LONG_TERM, 295.85",
        "EQUITY, NOT_PAID, 2019-06-03, 2023-06-05, 1500, LONG_TERM, 295.85",
        // the last day: 1,000 × 363 ÷ 289 = 1,256.06; from the next day the price paid
        "MUTUAL_FUND, NOT_PAID, 2020-01-01, 2024-07-22, 1500, LONG_TERM, 243.94",
        "MUTUAL_FUND, NOT_PAID, 2020-01-01, 2024-07-23, 1500, LONG_TERM, 500",
        // 1,000 × 348 ÷ 254 = 1,370.08
        "LAND_OR_BUILDING, NOT_PAID, 2015-06-01, 2023-06-01, 1500, LONG_TERM, 129.92",
        // held before 2001-02, the divisor is that year's: 1,000 × 348 ÷ 100 = 3,480
        "LAND_OR_BUILDING, NOT_PAID, 1995-06-01, 2023-06-01, 5000, LONG_TERM, 1520",
        // the indexed cost above the price is a loss (C1a): 1,100 less 1,204.15
        "MUTUAL_FUND, NOT_PAID, 2020-01-01, 2023-06-01, 1100, LONG_TERM, -104.15",
        // s.112A's share, a bond and a short-term sale keep the price paid
        "EQUITY, PAID, 2019-06-03, 2023-06-05, 1500, LONG_TERM, 500",
        "BOND, NOT_PAID, 2019-06-03, 2023-06-05, 1500, LONG_TERM, 500",
        "MUTUAL_FUND, NOT_PAID, 2021-06-01, 2023-06-01, 1500, SHORT_TERM, 500"
    })
    void gains_whenSoldAroundJuly2024_takesTheIndexedCostOnlyWhereTheProvisoReaches(String asset, String stt, LocalDate bought,
            LocalDate sold, String price, String term, String gained) {
        // When
        ComputedTax.Bucket gain = gainOf(ResidentialStatus.RESIDENT, sale(asset, stt, bought, sold, price));

        // Then
        assertThat(gain.term()).contains(term);
        assertThat(gain.gain()).isEqualTo(Money.of(gained));
    }

    @ParameterizedTest(name = "a non-resident''s {0}: {1}")
    @CsvSource({
        // shares are computed in the currency they were bought in, not with the index; a fund's unit is not a share
        "EQUITY, 500",
        "MUTUAL_FUND, 295.85"
    })
    void gains_whenTheSellerIsNotResident_leavesOnlySharesWithoutTheIndex(String asset, String gained) {
        // When
        ComputedTax.Bucket gain = gainOf(ResidentialStatus.NON_RESIDENT, sale(asset, "NOT_PAID", LocalDate.of(2019, 6, 3), SOLD, "1500"));

        // Then
        assertThat(gain.gain()).isEqualTo(Money.of(gained));
    }

    @Test
    void gains_whenAPropertyWasImproved_indexesTheImprovementFromItsOwnYear() {
        // Given
        CapitalGainsInput.Improvement improvement = new CapitalGainsInput.Improvement(LocalDate.of(2015, 6, 1), Money.of("200"));

        // When
        ComputedTax.Bucket gain = gainOf(ResidentialStatus.RESIDENT, sale("5000", facts("LAND_OR_BUILDING", "NOT_PAID", "PURCHASE",
                LocalDate.of(2005, 6, 1), SOLD, DateBound.EXACT), List.of(improvement), Optional.empty()));

        // Then — 1,000 × 348 ÷ 117 = 2,974.36 and 200 × 348 ÷ 254 = 274.02, from 5,000
        assertThat(gain.gain()).isEqualTo(Money.of("1751.62"));
    }

    @Test
    void gains_whenAPropertyWasInherited_indexesFromThePreviousOwnersYear() {
        // Given
        CapitalGainsInput.PreviousOwner parent = new CapitalGainsInput.PreviousOwner(LocalDate.of(2005, 6, 1),
                Optional.of(Money.of("1000")), Optional.empty(), List.of(), List.of());

        // When
        ComputedTax.Bucket gain = gainOf(ResidentialStatus.RESIDENT, sale("5000", facts("LAND_OR_BUILDING", "NOT_PAID", "INHERITANCE",
                LocalDate.of(2019, 6, 3), SOLD, DateBound.EXACT), List.of(), Optional.of(parent)));

        // Then — from 2005-06, not from 2019-20: 5,000 less 2,974.36
        assertThat(gain.gain()).isEqualTo(Money.of("2025.64"));
    }

    @Test
    void gains_whenOnlyALatestDateOfPurchaseIsKnown_refusesSoNoYearIsGuessed() {
        // Given — the year the index starts from could be any before it
        CapitalGainsInput.Bucket bucket = sale("1500", facts("MUTUAL_FUND", "NOT_PAID", "PURCHASE", LocalDate.of(2019, 6, 3), SOLD,
                DateBound.ON_OR_BEFORE), List.of(), Optional.empty());

        // When / Then
        assertThatThrownBy(() -> gainOf(ResidentialStatus.RESIDENT, bucket)).isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("acquired on or before 2019-06-03 is not decided");
    }

    @Test
    void evaluate_whenTheCostIsIndexed_tracesTheRuleTheCostAndBothYears() {
        // Given
        EngineInputs inputs = inputs(ResidentialStatus.RESIDENT, sale("MUTUAL_FUND", "NOT_PAID", LocalDate.of(2020, 1, 1), SOLD, "1500"));

        // When / Then
        assertThat(NodeHarness.with(PACKS.loadForGains(TaxYearId.of(2023))).regime(inputs.regime()).inputs(inputs)
                .run(new CapitalGainsNode()).trace()).filteredOn(line -> line.rule().equals(RuleIds.CG_INDEXED_COST_LONG_TERM))
                .singleElement().satisfies(line -> assertThat(line.limitedBy()).contains("the cost 1000.00 indexed by the index for"
                        + " 2023-24 (348) over that for 2019-20 (289): 1204.15"));
    }
}
