package com.thiru.wealthlens.tax.engine.node;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.SideVenue;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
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
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A mutual-fund unit's term and part, from the fund's holdings shares and the law's thresholds (W-437a2, D-1073).
 *
 * <p>Expected values by hand from the Acts: equity-oriented — at least 65% of total proceeds in listed domestic equity, or a
 * fund of funds with at least 90% in one exchange-traded fund that itself holds at least 90% (1961 s.112A Explanation (a),
 * read by s.2(42A) Explanation 4; 2025 s.198(8), read by s.2(101)); its unit is short-term for twelve months (s.2(42A) first
 * proviso; s.2(101)(b)(iii)). A Specified Mutual Fund — more than 65% in debt and money-market instruments, or 65% or more in
 * units of such a fund (1961 s.50AA Explanation (ii) as substituted by F(No.2)A 2024 s.21(b), ruled for TY 2025-26 by D-1073;
 * 2025 s.76(5)(b)) — makes a unit acquired on or after 1-4-2023 short-term whatever the holding (s.50AA(a); s.76(2)(a)). Any
 * other unit: twenty-four months. The months are calendar months (D-303): long-term from the day after the same date on.
 * Short-term equity-oriented with STT on the sale is the s.111A / s.196 part; long-term with STT paid on the transfer (the
 * buy not asked: s.112A(1)(iii)(b); s.198(1)(c)(ii)) the s.112A / s.198 part; any other unit the slab or s.112 / s.197 part.
 * Shares are in basis points (6500 = 65%).
 */
class FundUnitCapitalGainsTest {

    private static final String PAID = "PAID";

    private static final String NOT_PAID = "NOT_PAID";

    private static RulePack pack(int year) {
        TaxYearId taxYear = TaxYearId.of(year);
        return new ClasspathRulePackProvider("rulepacks", Set.of(taxYear),
                new JsonPackAssembler(LockedInstruments.of(taxYear))).load(taxYear);
    }

    private static Map<String, Long> shares(long listedEquity, long debt, long etfUnits, long etfEquity, long debtFundUnits) {
        return Map.of("capitalgains.fund.equity.listed", listedEquity, "capitalgains.fund.debt", debt,
                "capitalgains.fund.etf.units", etfUnits, "capitalgains.fund.etf.equity.listed", etfEquity,
                "capitalgains.fund.debtfund.units", debtFundUnits);
    }

    private static CapitalGainsInput.Bucket unit(Map<String, Long> counts, String acquiredOn, String transferredOn,
            String sttOnSale, SideVenue saleVenue) {
        BucketFacts facts = new BucketFacts("MUTUAL_FUND", NOT_PAID, sttOnSale, "PURCHASE", Optional.empty(),
                LocalDate.parse(acquiredOn), LocalDate.parse(transferredOn), SideVenue.UNRECORDED, saleVenue, counts, Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        return new CapitalGainsInput.Bucket(Money.of("1000"), Money.ZERO, List.of(), facts, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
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

    /** Dates written with Y for the tax year's start year, so each case runs in both years. */
    private static String dated(String template, int year) {
        return template.replace("Y-2", String.valueOf(year - 2)).replace("Y-1", String.valueOf(year - 1))
                .replace("Y", String.valueOf(year));
    }

    /** A fund's five shares written listed equity / debt / ETF units / that ETF's equity / debt-fund units. */
    private static Map<String, Long> shares(String written) {
        long[] share = Arrays.stream(written.split("/")).mapToLong(Long::parseLong).toArray();
        return shares(share[0], share[1], share[2], share[3], share[4]);
    }

    @ParameterizedTest(name = "TY {0}: {1}, STT {2} on {3}")
    @CsvSource({
        // a redemption of ₹909 at 0.001% is ₹0.01, nil to the rupee: charged all the same (s.98 Sl. 5; D-1633)
        "2025, 8338/1612/0/0/0, LEVIED_NIL, BSE",
        "2025, 9317/652/0/0/0, UNKNOWN, BMF",
        "2025, 0/0/9000/9000/0, UNKNOWN, NSE",
        "2026, 8338/1612/0/0/0, LEVIED_NIL, BSE",
        "2026, 9317/652/0/0/0, UNKNOWN, BMF",
        "2026, 0/0/9000/9000/0, UNKNOWN, NSE"
    })
    void evaluate_whenNoSttAmountIsRecordedOnAnEquityOrientedUnit_readsItsSaleAsChargeable(int year, String fundShares, String sttOnSale,
            String exchange) {
        // Given
        CapitalGainsInput.Bucket bucket = unit(shares(fundShares), dated("Y-1-06-01", year), dated("Y-06-02", year), sttOnSale,
                new SideVenue(Optional.of(exchange), Optional.of("DELIVERY")));

        // When
        NodeResult result = result(year, bucket);

        // Then
        assertThat(((CapitalGainsHead) result.value()).part(new CapitalGainsPart("LONG_TERM_LISTED_EQUITY"))).isEqualTo(Money.of("1000"));
        assertThat(result.trace()).extracting(line -> line.rule().value()).contains("STT-SALE-DELIVERY");
    }

    @ParameterizedTest(name = "TY {0}: STT {1}")
    @CsvSource({"2025, LEVIED_NIL", "2025, UNKNOWN", "2026, LEVIED_NIL", "2026, UNKNOWN"})
    void evaluate_whenTheFundIsNotEquityOriented_readsNoSttOnItsSale(int year, String sttOnSale) {
        // Given — 64.99% in listed shares is below the least 65%, so Sl. 5 does not reach the unit
        CapitalGainsInput.Bucket bucket = unit(shares("6499/0/0/0/0"), dated("Y-1-06-01", year), dated("Y-06-02", year), sttOnSale,
                new SideVenue(Optional.of("BMF"), Optional.of("DELIVERY")));

        // When
        NodeResult result = result(year, bucket);

        // Then
        assertThat(((CapitalGainsHead) result.value()).part(new CapitalGainsPart("SHORT_TERM_SLAB"))).isEqualTo(Money.of("1000"));
        assertThat(result.trace()).extracting(line -> line.rule().value()).doesNotContain("STT-SALE-DELIVERY");
    }

    @ParameterizedTest(name = "TY {0}: {1}, {2} → {3}, STT {4} → {5} by {6}")
    @CsvSource({
        // equity-oriented, direct: 6500 meets "a minimum of 65%", 6499 does not
        "2025, 6500/0/0/0/0, Y-1-06-01, Y-06-01, PAID, SHORT_TERM_LISTED_EQUITY, CG-TERM-UNIT-EQUITY-ORIENTED",
        "2025, 6500/0/0/0/0, Y-1-06-01, Y-06-02, PAID, LONG_TERM_LISTED_EQUITY, CG-TERM-UNIT-EQUITY-ORIENTED",
        "2025, 6499/0/0/0/0, Y-1-06-01, Y-06-02, NOT_PAID, SHORT_TERM_SLAB, CG-TERM-UNIT-OTHER",
        "2025, 6499/0/0/0/0, Y-2-06-01, Y-06-01, NOT_PAID, SHORT_TERM_SLAB, CG-TERM-UNIT-OTHER",
        "2025, 6499/0/0/0/0, Y-2-06-01, Y-06-02, NOT_PAID, LONG_TERM_OTHER, CG-TERM-UNIT-OTHER",
        // equity-oriented, fund of funds: 9000 and 9000 meet "a minimum of 90%" twice; 8999 on either side does not
        "2025, 0/0/9000/9000/0, Y-1-06-01, Y-06-02, PAID, LONG_TERM_LISTED_EQUITY, CG-TERM-UNIT-EQUITY-ORIENTED",
        "2025, 0/0/8999/9000/0, Y-1-06-01, Y-06-02, NOT_PAID, SHORT_TERM_SLAB, CG-TERM-UNIT-OTHER",
        "2025, 0/0/9000/8999/0, Y-1-06-01, Y-06-02, NOT_PAID, SHORT_TERM_SLAB, CG-TERM-UNIT-OTHER",
        // Specified Mutual Fund: 6501 is "more than 65%" in debt, 6500 is not; 6500 in debt funds is "65% or more"
        "2025, 0/6501/0/0/0, 2023-04-01, Y-06-02, NOT_PAID, SHORT_TERM_SLAB, CG-TERM-UNIT-SPECIFIED",
        "2025, 0/6501/0/0/0, 2023-03-31, Y-06-02, NOT_PAID, LONG_TERM_OTHER, CG-TERM-UNIT-OTHER",
        "2025, 0/6500/0/0/0, 2023-04-01, Y-06-02, NOT_PAID, LONG_TERM_OTHER, CG-TERM-UNIT-OTHER",
        "2025, 0/0/0/0/6500, 2023-04-01, Y-06-02, NOT_PAID, SHORT_TERM_SLAB, CG-TERM-UNIT-SPECIFIED",
        "2025, 0/0/0/0/6499, 2023-04-01, Y-06-02, NOT_PAID, LONG_TERM_OTHER, CG-TERM-UNIT-OTHER",
        "2026, 6500/0/0/0/0, Y-1-06-01, Y-06-01, PAID, SHORT_TERM_LISTED_EQUITY, CG-TERM-UNIT-EQUITY-ORIENTED",
        "2026, 6500/0/0/0/0, Y-1-06-01, Y-06-02, PAID, LONG_TERM_LISTED_EQUITY, CG-TERM-UNIT-EQUITY-ORIENTED",
        "2026, 6499/0/0/0/0, Y-1-06-01, Y-06-02, NOT_PAID, SHORT_TERM_SLAB, CG-TERM-UNIT-OTHER",
        "2026, 6499/0/0/0/0, Y-2-06-01, Y-06-01, NOT_PAID, SHORT_TERM_SLAB, CG-TERM-UNIT-OTHER",
        "2026, 6499/0/0/0/0, Y-2-06-01, Y-06-02, NOT_PAID, LONG_TERM_OTHER, CG-TERM-UNIT-OTHER",
        "2026, 0/0/9000/9000/0, Y-1-06-01, Y-06-02, PAID, LONG_TERM_LISTED_EQUITY, CG-TERM-UNIT-EQUITY-ORIENTED",
        "2026, 0/0/8999/9000/0, Y-1-06-01, Y-06-02, NOT_PAID, SHORT_TERM_SLAB, CG-TERM-UNIT-OTHER",
        "2026, 0/0/9000/8999/0, Y-1-06-01, Y-06-02, NOT_PAID, SHORT_TERM_SLAB, CG-TERM-UNIT-OTHER",
        "2026, 0/6501/0/0/0, 2023-04-01, Y-06-02, NOT_PAID, SHORT_TERM_SLAB, CG-TERM-UNIT-SPECIFIED",
        "2026, 0/6501/0/0/0, 2023-03-31, Y-06-02, NOT_PAID, LONG_TERM_OTHER, CG-TERM-UNIT-OTHER",
        "2026, 0/6500/0/0/0, 2023-04-01, Y-06-02, NOT_PAID, LONG_TERM_OTHER, CG-TERM-UNIT-OTHER",
        "2026, 0/0/0/0/6500, 2023-04-01, Y-06-02, NOT_PAID, SHORT_TERM_SLAB, CG-TERM-UNIT-SPECIFIED",
        "2026, 0/0/0/0/6499, 2023-04-01, Y-06-02, NOT_PAID, LONG_TERM_OTHER, CG-TERM-UNIT-OTHER",
    })
    void evaluate_whenAFundUnitIsSold_takesTheTermAndPartItsSharesMeet(int year, String fundShares, String acquiredOn,
            String transferredOn, String sttOnSale, String part, String termRow) {
        // Given
        CapitalGainsInput.Bucket bucket = unit(shares(fundShares), dated(acquiredOn, year), dated(transferredOn, year), sttOnSale,
                SideVenue.UNRECORDED);

        // When
        NodeResult result = result(year, bucket);

        // Then
        assertThat(((CapitalGainsHead) result.value()).part(new CapitalGainsPart(part))).isEqualTo(Money.of("1000"));
        assertThat(result.trace()).extracting(line -> line.rule().value()).contains(termRow);
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void evaluate_whenAnEquityOrientedUnitIsSoldWithoutStt_isRefused(int year) {
        // Given — s.111A(1)(b) / s.196(1)(b) need the sale chargeable to STT, which every redemption of such a unit is; a
        // record without it means the fund's charge profile and its shares disagree, so neither is taken
        CapitalGainsInput.Bucket bucket = unit(shares(6500, 0, 0, 0, 0), year + "-01-10", year + "-06-02", NOT_PAID,
                SideVenue.UNRECORDED);

        // When / Then
        assertThatThrownBy(() -> result(year, bucket))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no row of RS-CG-PART");
    }

    @ParameterizedTest(name = "TY {0}: {1}, {2} → {3} on {4} → {5} by {6}")
    @CsvSource({
        // a security listed on a recognised stock exchange: twelve months, long-term from the day after (s.2(42A) first proviso;
        // s.2(101)(b)(i)); off the exchange twenty-four; a debt fund's unit bought from 1-4-2023 is short-term either way
        "2025, 0/0/0/0/0, Y-1-06-01, Y-06-01, NSE, SHORT_TERM_SLAB, CG-TERM-UNIT-OTHER-LISTED",
        "2025, 0/0/0/0/0, Y-1-06-01, Y-06-02, NSE, LONG_TERM_OTHER, CG-TERM-UNIT-OTHER-LISTED",
        "2025, 4000/3000/0/0/0, Y-1-06-01, Y-06-02, BSE, LONG_TERM_OTHER, CG-TERM-UNIT-OTHER-LISTED",
        "2025, 0/0/0/0/0, Y-1-06-01, Y-06-02, BMF, SHORT_TERM_SLAB, CG-TERM-UNIT-OTHER",
        "2025, 0/6501/0/0/0, 2023-03-31, Y-06-02, NSE, LONG_TERM_OTHER, CG-TERM-UNIT-OTHER-LISTED",
        "2025, 0/6501/0/0/0, 2023-04-01, Y-06-02, NSE, SHORT_TERM_SLAB, CG-TERM-UNIT-SPECIFIED",
        "2026, 0/0/0/0/0, Y-1-06-01, Y-06-01, NSE, SHORT_TERM_SLAB, CG-TERM-UNIT-OTHER-LISTED",
        "2026, 0/0/0/0/0, Y-1-06-01, Y-06-02, NSE, LONG_TERM_OTHER, CG-TERM-UNIT-OTHER-LISTED",
        "2026, 4000/3000/0/0/0, Y-1-06-01, Y-06-02, BSE, LONG_TERM_OTHER, CG-TERM-UNIT-OTHER-LISTED",
        "2026, 0/0/0/0/0, Y-1-06-01, Y-06-02, BMF, SHORT_TERM_SLAB, CG-TERM-UNIT-OTHER",
        "2026, 0/6501/0/0/0, 2023-03-31, Y-06-02, NSE, LONG_TERM_OTHER, CG-TERM-UNIT-OTHER-LISTED",
        "2026, 0/6501/0/0/0, 2023-04-01, Y-06-02, NSE, SHORT_TERM_SLAB, CG-TERM-UNIT-SPECIFIED"
    })
    void evaluate_whenAUnitOfAnyOtherFundIsSoldOnAnExchange_takesTwelveMonths(int year, String fundShares, String acquiredOn,
            String transferredOn, String exchange, String part, String termRow) {
        // Given
        CapitalGainsInput.Bucket bucket = unit(shares(fundShares), dated(acquiredOn, year), dated(transferredOn, year), NOT_PAID,
                new SideVenue(Optional.of(exchange), Optional.empty()));

        // When
        NodeResult result = result(year, bucket);

        // Then
        assertThat(((CapitalGainsHead) result.value()).part(new CapitalGainsPart(part))).isEqualTo(Money.of("1000"));
        assertThat(result.trace()).extracting(line -> line.rule().value()).contains(termRow);
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void evaluate_whenAUnitCarriesNoShares_isRefusedNamingTheShare(int year) {
        // Given
        CapitalGainsInput.Bucket bucket = unit(Map.of(), (year - 1) + "-06-01", year + "-06-02", PAID, SideVenue.UNRECORDED);

        // When / Then
        assertThatThrownBy(() -> result(year, bucket))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("capitalgains.fund.");
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void evaluate_whenASpecifiedFundUnitIsSold_tracesItDeemedShortTerm(int year) {
        // Given — held more than three years, still short-term (s.50AA; s.76)
        CapitalGainsInput.Bucket bucket = unit(shares(0, 9000, 0, 0, 0), "2023-04-01", year + "-06-02", NOT_PAID,
                SideVenue.UNRECORDED);

        // When
        List<TraceLine> lines = result(year, bucket).trace().stream()
                .filter(line -> line.rule().value().equals("CG-TERM-UNIT-SPECIFIED")).toList();

        // Then
        assertThat(lines).singleElement().satisfies(line ->
                assertThat(line.limitedBy().orElseThrow()).contains("deemed short-term").contains("2023-04-01"));
    }

    @ParameterizedTest(name = "TY 2026, {0}")
    @ValueSource(strings = {"SCHEME_MERGER", "SEGREGATED_PORTFOLIO"})
    void evaluate_whenTheUnitCameFromASchemeAction_isInTheListedLongTermPart(String corporateAction) {
        // Given — an equity-oriented unit held since 1-6-2024 that the scheme action gave, sold 2-6-2026 with STT; s.198(1)(c)(ii)
        // asks for STT on the transfer only, so how the unit was acquired does not matter (W-577)
        BucketFacts facts = new BucketFacts("MUTUAL_FUND", NOT_PAID, PAID, "CORPORATE_ACTION", Optional.of(corporateAction),
                LocalDate.of(2024, 6, 1), LocalDate.of(2026, 6, 2), SideVenue.UNRECORDED, SideVenue.UNRECORDED,
                shares(6500, 0, 0, 0, 0), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        CapitalGainsInput.Bucket bucket = new CapitalGainsInput.Bucket(Money.of("1000"), Money.ZERO, List.of(), facts,
                Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());

        // When
        CapitalGainsHead head = (CapitalGainsHead) result(2026, bucket).value();

        // Then
        assertThat(head.part(new CapitalGainsPart("LONG_TERM_LISTED_EQUITY"))).isEqualTo(Money.of("1000"));
    }
}
