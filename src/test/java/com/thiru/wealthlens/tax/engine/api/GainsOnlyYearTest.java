package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.node.CapitalGainsNode;
import com.thiru.wealthlens.tax.engine.rules.definition.IndexByYear;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleIds;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.rules.validate.PackValidationException;
import com.thiru.wealthlens.tax.engine.test.CapitalGainsHarness;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import java.time.Instant;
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
 * TY 2023-24 and TY 2024-25, held for capital gains only (W-636, W-637): the periods of 1961 s.2(42A) before and from 23-7-2024, s.50AA with the
 * fund test of the Finance Act, 2023, and buy-backs before and from 1-10-2024. Every term is counted by hand from the dates.
 */
class GainsOnlyYearTest {

    private static final ShippedRulePacks WHOLE = ShippedRulePacks.compile("rulepacks", Set.of(TaxYearId.of(2025)));
    private static final Set<TaxYearId> TY_2024 = Set.of(TaxYearId.of(2024));
    private static final TaxCalculator CALCULATOR =
            new TaxCalculator(new TaxLaw(WHOLE.withGainsOnly("rulepacks", Set.of(TaxYearId.of(2023), TaxYearId.of(2024)),
                    new CapitalGainsNode().ruleSets())));

    private static CapitalGainsInput.Bucket sale(String asset, LocalDate bought, LocalDate sold, String exchange,
            Map<String, Long> counts, Optional<String> action) {
        CapitalGainsInput.SideVenue venue = new CapitalGainsInput.SideVenue(Optional.of(exchange), Optional.of("DELIVERY"));
        CapitalGainsInput.BucketFacts facts = new CapitalGainsInput.BucketFacts(asset, "PAID", "PAID", "PURCHASE", Optional.empty(),
                bought, sold, venue, venue, counts, Optional.empty(), action, CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        return new CapitalGainsInput.Bucket(Money.of("1500"), Money.of("1000"), List.of(), facts, Optional.empty(), Optional.empty(),
                List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    @ParameterizedTest
    @CsvSource({"2023, 2023-08-10", "2024, 2024-07-22", "2024, 2024-07-23"})
    void gains_whenAnIpoOfferPrecedesListing_usesTheHistoricShareValue(int year, LocalDate sold) {
        // Given
        CapitalGainsInput.Bucket share = sale("EQUITY", LocalDate.of(2015, 6, 10), sold, "OFF_EXCHANGE", Map.of(), Optional.empty());
        CapitalGainsInput.OfferForSale offer = new CapitalGainsInput.OfferForSale(sold, sold.plusDays(1), "BSE", Money.of("1400"));
        CapitalGainsInput.InstrumentValues evidence = new CapitalGainsInput.InstrumentValues(List.of("SHARE"), List.of(), Map.of(),
                List.of(), List.of(LocalDate.of(2018, 1, 31)), Optional.of(offer), Optional.empty());
        CapitalGainsInput input = new CapitalGainsInput(List.of(share), Instant.EPOCH, "offer", Map.of(0, evidence));

        // When
        List<ComputedTax.Bucket> gains = CALCULATOR.gains(inputs(year, input));

        // Then — 1,500 less 1,000 × 272 / 254.
        assertThat(gains).singleElement().satisfies(gain -> {
            assertThat(gain.term()).contains("LONG_TERM");
            assertThat(gain.gain()).isEqualTo(Money.of("429.13"));
        });
    }

    private static Map<String, Long> fundWithEquity(long basisPoints) {
        return Map.of("capitalgains.fund.equity.listed", basisPoints, "capitalgains.fund.debt", 10000 - basisPoints,
                "capitalgains.fund.etf.units", 0L, "capitalgains.fund.etf.equity.listed", 0L, "capitalgains.fund.debtfund.units", 0L);
    }

    private static EngineInputs inputs(int year, CapitalGainsInput.Bucket bucket) {
        return inputs(year, CapitalGainsHarness.inputOf(bucket));
    }

    private static EngineInputs inputs(int year, CapitalGainsInput gains) {
        EngineInputs plain = NodeHarness.plainTaxpayer();
        TaxYearId taxYear = TaxYearId.of(year);
        return new EngineInputs(taxYear, plain.regime(), TemporalContext.forTaxYear(taxYear, taxYear.endsOn()), plain.entered(),
                plain.assessee(), plain.family(), plain.ledgers(), plain.elections(), gains, plain.filing());
    }

    @ParameterizedTest(name = "{0} {1}: {2} to {3} is {4}")
    @CsvSource({
        // 1-1-2022 to 22-7-2024 is 30 months: not more than 36, but more than the 24 that apply a day later
        "MUTUAL_FUND, 4000, 2022-01-01, 2024-07-22, SHORT_TERM, CG-TERM-UNIT-OTHER-EARLIER, 500",
        "MUTUAL_FUND, 4000, 2022-01-01, 2024-07-23, LONG_TERM, CG-TERM-UNIT-OTHER, 500",
        // 36 months to the day is not more than 36; one day longer is
        "MUTUAL_FUND, 4000, 2021-07-22, 2024-07-22, SHORT_TERM, CG-TERM-UNIT-OTHER-EARLIER, 500",
        // and its cost is indexed (W-640): 1,000 × 363 (2024-25) ÷ 317 (2021-22) = 1,145.11
        "MUTUAL_FUND, 4000, 2021-07-21, 2024-07-22, LONG_TERM, CG-TERM-UNIT-OTHER-EARLIER, 354.89",
        // 35% in shares is a Specified Mutual Fund, 35.01% is not; bought a day before 1-4-2023, neither is deemed
        "MUTUAL_FUND, 3500, 2023-04-01, 2025-03-31, SHORT_TERM, CG-TERM-UNIT-SPECIFIED, 500",
        "MUTUAL_FUND, 3501, 2023-04-01, 2025-03-31, SHORT_TERM, CG-TERM-UNIT-OTHER, 500",
        "MUTUAL_FUND, 3500, 2023-03-30, 2025-03-31, LONG_TERM, CG-TERM-UNIT-OTHER, 500",
        // an equity-oriented fund's unit takes twelve months on both sides of the day
        "MUTUAL_FUND, 6500, 2023-07-01, 2024-07-22, LONG_TERM, CG-TERM-UNIT-EQUITY-ORIENTED, 500",
        "MUTUAL_FUND, 6500, 2023-07-24, 2024-07-24, SHORT_TERM, CG-TERM-UNIT-EQUITY-ORIENTED, 500"
    })
    void gains_whenAFundUnitIsSold_readsThePeriodOfTheDayOfSale(String asset, long equity, LocalDate bought, LocalDate sold, String term,
            String row, String gained) {
        // When
        List<ComputedTax.Bucket> gains = CALCULATOR.gains(inputs(2024, sale(asset, bought, sold, "OFF_EXCHANGE", fundWithEquity(equity),
                Optional.empty())));

        // Then — 1,500 less 1,000, or less the indexed cost
        assertThat(gains).singleElement().satisfies(gain -> {
            assertThat(gain.term()).contains(term);
            assertThat(gain.termRow()).contains(row);
            assertThat(gain.gain()).isEqualTo(Money.of(gained));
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

    @ParameterizedTest(name = "TY 2023-24: {0} {1}, {3} to {4} is {5}")
    @CsvSource({
        // 36 months to the day is not more than 36; one day longer is, all year
        "MUTUAL_FUND, 4000, OFF_EXCHANGE, 2021-01-01, 2024-01-01, SHORT_TERM, CG-TERM-UNIT-OTHER-EARLIER",
        "MUTUAL_FUND, 4000, OFF_EXCHANGE, 2021-01-01, 2024-01-02, LONG_TERM, CG-TERM-UNIT-OTHER-EARLIER",
        "BUSINESS_TRUST, 0, NSE, 2020-06-01, 2023-06-01, SHORT_TERM, CG-TERM-TRUST-UNIT-EARLIER",
        "BUSINESS_TRUST, 0, NSE, 2020-06-01, 2023-06-02, LONG_TERM, CG-TERM-TRUST-UNIT-EARLIER",
        // bought on the first day of s.50AA with no more than 35% in shares: deemed short-term
        "MUTUAL_FUND, 3500, OFF_EXCHANGE, 2023-04-01, 2024-03-31, SHORT_TERM, CG-TERM-UNIT-SPECIFIED",
        // twelve months for an equity-oriented fund's unit and a listed share
        "MUTUAL_FUND, 6500, OFF_EXCHANGE, 2022-07-01, 2023-07-01, SHORT_TERM, CG-TERM-UNIT-EQUITY-ORIENTED",
        "MUTUAL_FUND, 6500, OFF_EXCHANGE, 2022-07-01, 2023-07-02, LONG_TERM, CG-TERM-UNIT-EQUITY-ORIENTED",
        "EQUITY, 0, NSE, 2022-06-10, 2023-06-10, SHORT_TERM, CG-TERM-LISTED-SECURITY",
        "EQUITY, 0, NSE, 2022-06-10, 2023-06-11, LONG_TERM, CG-TERM-LISTED-SECURITY"
    })
    void gains_whenSoldIn2023_readsThePeriodsBeforeJuly2024(String asset, long equity, String exchange, LocalDate bought, LocalDate sold,
            String term, String row) {
        // Given
        Map<String, Long> counts = "MUTUAL_FUND".equals(asset) ? fundWithEquity(equity) : Map.of();

        // When
        List<ComputedTax.Bucket> gains = CALCULATOR.gains(inputs(2023, sale(asset, bought, sold, exchange, counts, Optional.empty())));

        // Then
        assertThat(gains).singleElement().satisfies(gain -> {
            assertThat(gain.term()).contains(term);
            assertThat(gain.termRow()).contains(row);
        });
    }

    @Test
    void loadForGains_whenTheYearIs2023_holdsItsOwnIndexAndNoRuleOfTheNextYear() {
        // Given
        ShippedRulePacks packs = WHOLE.withGainsOnly("rulepacks", Set.of(TaxYearId.of(2023)), new CapitalGainsNode().ruleSets());

        // When
        RulePack pack = packs.loadForGains(TaxYearId.of(2023));

        // Then — S.O. 2571(E) of 12-6-2023: 348; the 2024-25 index was notified on 24-5-2024
        IndexByYear index = (IndexByYear) pack.rule(RuleIds.RATE_CG_COST_INFLATION_INDEX)
                .versionAt(TemporalContext.forTaxYear(TaxYearId.of(2023), LocalDate.of(2024, 3, 31))).definition().orElseThrow();
        assertThat(index.of(TaxYearId.of(2023))).isEqualTo(348);
        assertThat(index.indexByYear()).doesNotContainKey(TaxYearId.of(2024));
        // periods from 23-7-2024 and the nil buy-back from 1-10-2024
        assertThat(pack.rules().keySet()).doesNotContain(RuleIds.CG_TERM_UNIT_OTHER, RuleIds.CG_TERM_GOLD_BOND_OTHER,
                RuleIds.CG_TERM_BOND_UNLISTED, RuleIds.CG_BUYBACK_NIL);
    }

    @Test
    void gains_whenABuybackIsIn2023_leavesItOutAsExempt() {
        // When
        List<ComputedTax.Bucket> gains = CALCULATOR.gains(inputs(2023, sale("EQUITY", LocalDate.of(2022, 1, 3), LocalDate.of(2024, 3, 28),
                "NSE", Map.of(), Optional.of("BUYBACK"))));

        // Then
        assertThat(gains).singleElement().satisfies(gain -> assertThat(gain.leftOutBy()).contains("CG-BUYBACK-EXEMPT"));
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

    @ParameterizedTest(name = "TY {0}, {1} acquired as {2}: refused {3}")
    @CsvSource({"2023, EQUITY, ESOP, true", "2024, EQUITY, ESOP, true", "2024, BOND, ESOP, true", "2023, EQUITY, PURCHASE, false",
        "2024, EQUITY, PURCHASE, false", "2024, EQUITY, IPO, false"})
    void gains_whenAGiftIsMade_refusesOnlyWhatAnEmployeeStockOptionPlanGave(int year, String asset, String acquiredAs, boolean refused) {
        // Given — 1961 s.47(iii)'s proviso, which ends on 1-4-2025 (W-609): shares, debentures or warrants under the plan
        CapitalGainsInput gift = new CapitalGainsInput(List.of(), Instant.parse("2025-04-15T10:00:00Z"), "run-1", Map.of(),
                List.of(new CapitalGainsInput.GiftMade(asset, acquiredAs, 10.0, LocalDate.of(year, 6, 1))));

        // When / Then
        if (refused) {
            assertThatThrownBy(() -> CALCULATOR.gains(inputs(year, gift))).isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("The gift of 10 " + asset + " acquired as ESOP on " + year + "-06-01 is a transfer under this year's law; its gain is"
                            + " not computed yet");
        } else {
            assertThat(CALCULATOR.gains(inputs(year, gift))).isEmpty();
        }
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
                .hasMessage("Only capital gains are worked out for 2024-25; a whole year's tax, a draft or a form is worked out for"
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
