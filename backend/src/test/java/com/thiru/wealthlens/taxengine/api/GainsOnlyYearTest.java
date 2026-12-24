package com.thiru.wealthlens.taxengine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.taxengine.input.CapitalGainsInput;
import com.thiru.wealthlens.taxengine.input.EngineInputs;
import com.thiru.wealthlens.taxengine.node.CapitalGainsNode;
import com.thiru.wealthlens.taxengine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.taxengine.rules.id.RuleSetId;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxengine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.taxengine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.taxengine.rules.validate.PackValidationException;
import com.thiru.wealthlens.taxengine.test.CapitalGainsHarness;
import com.thiru.wealthlens.taxengine.test.NodeHarness;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * TY 2024-25, held for capital gains only (W-636): the periods of 1961 s.2(42A) before and from 23-7-2024, s.50AA with the
 * fund test of the Finance Act, 2023, and buy-backs before and from 1-10-2024. Every term is counted by hand from the dates.
 */
class GainsOnlyYearTest {

    private static final ShippedRulePacks WHOLE = ShippedRulePacks.compile("rulepacks", Set.of(TaxYearId.of(2025)));
    private static final Set<TaxYearId> TY_2024 = Set.of(TaxYearId.of(2024));
    private static final TaxCalculator CALCULATOR =
            new TaxCalculator(new TaxLaw(WHOLE.withGainsOnly("rulepacks", TY_2024, new CapitalGainsNode().ruleSets())));

    private static CapitalGainsInput.Bucket sale(String asset, LocalDate bought, LocalDate sold, String exchange,
            Map<String, Long> counts, Optional<String> action) {
        CapitalGainsInput.SideVenue venue = new CapitalGainsInput.SideVenue(Optional.of(exchange), Optional.of("DELIVERY"));
        CapitalGainsInput.BucketFacts facts = new CapitalGainsInput.BucketFacts(asset, "PAID", "PAID", "PURCHASE", Optional.empty(),
                bought, sold, venue, venue, counts, Optional.empty(), action, CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        return new CapitalGainsInput.Bucket(Money.of("1500"), Money.of("1000"), List.of(), facts, Optional.empty(), Optional.empty(),
                List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static Map<String, Long> fundWithEquity(long basisPoints) {
        return Map.of("capitalgains.fund.equity.listed", basisPoints, "capitalgains.fund.debt", 10000 - basisPoints,
                "capitalgains.fund.etf.units", 0L, "capitalgains.fund.etf.equity.listed", 0L, "capitalgains.fund.debtfund.units", 0L);
    }

    private static EngineInputs inputs(int year, CapitalGainsInput.Bucket bucket) {
        EngineInputs plain = NodeHarness.plainTaxpayer();
        TaxYearId taxYear = TaxYearId.of(year);
        return new EngineInputs(taxYear, plain.regime(), TemporalContext.forTaxYear(taxYear, taxYear.endsOn()), plain.entered(),
                plain.assessee(), plain.family(), plain.ledgers(), plain.elections(), CapitalGainsHarness.inputOf(bucket), plain.filing());
    }

    @ParameterizedTest(name = "{0} {1}: {2} to {3} is {4}")
    @CsvSource({
        // 1-1-2022 to 22-7-2024 is 30 months: not more than 36, but more than the 24 that apply a day later
        "MUTUAL_FUND, 4000, 2022-01-01, 2024-07-22, SHORT_TERM, CG-TERM-UNIT-OTHER-EARLIER",
        "MUTUAL_FUND, 4000, 2022-01-01, 2024-07-23, LONG_TERM, CG-TERM-UNIT-OTHER",
        // 36 months to the day is not more than 36; one day longer is
        "MUTUAL_FUND, 4000, 2021-07-22, 2024-07-22, SHORT_TERM, CG-TERM-UNIT-OTHER-EARLIER",
        "MUTUAL_FUND, 4000, 2021-07-21, 2024-07-22, LONG_TERM, CG-TERM-UNIT-OTHER-EARLIER",
        // 35% in shares is a Specified Mutual Fund, 35.01% is not; bought a day before 1-4-2023, neither is deemed
        "MUTUAL_FUND, 3500, 2023-04-01, 2025-03-31, SHORT_TERM, CG-TERM-UNIT-SPECIFIED",
        "MUTUAL_FUND, 3501, 2023-04-01, 2025-03-31, SHORT_TERM, CG-TERM-UNIT-OTHER",
        "MUTUAL_FUND, 3500, 2023-03-30, 2025-03-31, LONG_TERM, CG-TERM-UNIT-OTHER",
        // an equity-oriented fund's unit takes twelve months on both sides of the day
        "MUTUAL_FUND, 6500, 2023-07-01, 2024-07-22, LONG_TERM, CG-TERM-UNIT-EQUITY-ORIENTED",
        "MUTUAL_FUND, 6500, 2023-07-24, 2024-07-24, SHORT_TERM, CG-TERM-UNIT-EQUITY-ORIENTED"
    })
    void gains_whenAFundUnitIsSold_readsThePeriodOfTheDayOfSale(String asset, long equity, LocalDate bought, LocalDate sold, String term,
            String row) {
        // When
        List<ComputedTax.Bucket> gains = CALCULATOR.gains(inputs(2024, sale(asset, bought, sold, "OFF_EXCHANGE", fundWithEquity(equity),
                Optional.empty())));

        // Then — 1,500 less 1,000
        assertThat(gains).singleElement().satisfies(gain -> {
            assertThat(gain.term()).contains(term);
            assertThat(gain.termRow()).contains(row);
            assertThat(gain.gain()).isEqualTo(Money.of("500"));
        });
    }

    @ParameterizedTest(name = "{0}: {1} to {2} is {3}")
    @CsvSource({
        // a share: twelve months all year. A REIT's unit: "a security (other than a unit)" kept it at 36 until 23-7-2024
        "EQUITY, 2023-07-10, 2024-07-11, LONG_TERM, CG-TERM-LISTED-SECURITY",
        "EQUITY, 2024-04-02, 2025-03-31, SHORT_TERM, CG-TERM-LISTED-SECURITY",
        "BUSINESS_TRUST, 2022-01-01, 2024-07-22, SHORT_TERM, CG-TERM-TRUST-UNIT-EARLIER",
        "BUSINESS_TRUST, 2022-01-01, 2024-07-23, LONG_TERM, CG-TERM-LISTED-SECURITY"
    })
    void gains_whenAListedSecurityIsSold_readsThePeriodOfTheDayOfSale(String asset, LocalDate bought, LocalDate sold, String term, String row) {
        // When
        List<ComputedTax.Bucket> gains = CALCULATOR.gains(inputs(2024, sale(asset, bought, sold, "NSE", Map.of(), Optional.empty())));

        // Then
        assertThat(gains).singleElement().satisfies(gain -> {
            assertThat(gain.term()).contains(term);
            assertThat(gain.termRow()).contains(row);
        });
    }

    @ParameterizedTest(name = "{0} bp of shares: {1} to {2} is {3}")
    @CsvSource({
        // a gold or bond fund's unit sold on NSE: 36 months until 22-7-2024, a listed security's twelve from the next day
        "0, 2023-03-15, 2024-07-22, SHORT_TERM, CG-TERM-UNIT-OTHER-EARLIER",
        "0, 2023-03-15, 2024-07-23, LONG_TERM, CG-TERM-LISTED-SECURITY",
        "4000, 2023-07-24, 2024-07-24, SHORT_TERM, CG-TERM-LISTED-SECURITY",
        "4000, 2023-07-23, 2024-07-24, LONG_TERM, CG-TERM-LISTED-SECURITY",
        // bought on or after 1-4-2023 with no more than 35% in shares: deemed short-term, listed or not
        "0, 2023-04-01, 2025-03-31, SHORT_TERM, CG-TERM-UNIT-SPECIFIED"
    })
    void gains_whenAListedFundUnitIsSold_readsThePeriodOfTheDayOfSale(long equity, LocalDate bought, LocalDate sold, String term, String row) {
        // When
        List<ComputedTax.Bucket> gains = CALCULATOR.gains(inputs(2024, sale("MUTUAL_FUND", bought, sold, "NSE", fundWithEquity(equity),
                Optional.empty())));

        // Then
        assertThat(gains).singleElement().satisfies(gain -> {
            assertThat(gain.term()).contains(term);
            assertThat(gain.termRow()).contains(row);
        });
    }

    @Test
    void gains_whenABuybackIsBeforeOctober_leavesItOutAsExempt() {
        // When
        List<ComputedTax.Bucket> gains = CALCULATOR.gains(inputs(2024, sale("EQUITY", LocalDate.of(2023, 1, 2), LocalDate.of(2024, 9, 30),
                "NSE", Map.of(), Optional.of("BUYBACK"))));

        // Then
        assertThat(gains).singleElement().satisfies(gain -> assertThat(gain.leftOutBy()).contains("CG-BUYBACK-EXEMPT"));
    }

    @Test
    void gains_whenABuybackIsFromOctober_isALossOfItsCost() {
        // When
        List<ComputedTax.Bucket> gains = CALCULATOR.gains(inputs(2024, sale("EQUITY", LocalDate.of(2023, 1, 2), LocalDate.of(2024, 10, 1),
                "NSE", Map.of(), Optional.of("BUYBACK"))));

        // Then — the consideration is nil: 0 less 1,000
        assertThat(gains).singleElement().satisfies(gain -> {
            assertThat(gain.leftOutBy()).isEmpty();
            assertThat(gain.gain()).isEqualTo(Money.ZERO.minus(Money.of("1000")));
        });
    }

    @Test
    void gains_whenTheYearShipsWhole_equalTheComputationsOwn() {
        // Given
        EngineInputs inputs = inputs(2025, sale("EQUITY", LocalDate.of(2023, 1, 2), LocalDate.of(2025, 6, 2), "NSE", Map.of(), Optional.empty()));

        // When / Then
        assertThat(CALCULATOR.gains(inputs)).isEqualTo(CALCULATOR.compute(inputs).workings().capitalGainsBuckets());
    }

    @Test
    void compute_whenTheYearIsForGainsOnly_refusesInPlainWords() {
        // Given
        EngineInputs inputs = inputs(2024, sale("EQUITY", LocalDate.of(2023, 1, 2), LocalDate.of(2024, 6, 3), "NSE", Map.of(), Optional.empty()));

        // When / Then
        assertThatThrownBy(() -> CALCULATOR.compute(inputs)).isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("Only capital gains are worked out for 2024-25, without their tax; a tax, a draft or a form is worked out for"
                        + " [2025-26]");
    }

    @Test
    void withGainsOnly_whenAHeldRuleIsNotOneAGainReads_refusesNamingIt() {
        // Given — the step's sets without the one the cost index is in
        Set<RuleSetId> sets = new HashSet<>(new CapitalGainsNode().ruleSets());
        sets.remove(RuleSetIds.RS_RATE_CG_COST_INFLATION_INDEX);

        // When / Then
        assertThatThrownBy(() -> WHOLE.withGainsOnly("rulepacks", TY_2024, sets)).isInstanceOf(PackValidationException.class)
                .hasMessageContaining("RATE-CG-COST-INFLATION-INDEX is not one a capital gain reads");
    }

    @Test
    void withGainsOnly_whenTheYearShipsWhole_refuses() {
        assertThatThrownBy(() -> WHOLE.withGainsOnly("rulepacks", Set.of(TaxYearId.of(2025)), Set.of()))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("2025-26 ships whole");
    }
}
