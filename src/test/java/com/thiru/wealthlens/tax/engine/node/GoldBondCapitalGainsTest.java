package com.thiru.wealthlens.tax.engine.node;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.Assessee;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.SideVenue;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.Huf;
import com.thiru.wealthlens.tax.engine.pipeline.BucketOutcome;
import com.thiru.wealthlens.tax.engine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.rules.condition.ResidentialStatus;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleIds;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A sovereign gold bond's sale or RBI redemption (W-437b, D-1086). Every expected value is read from the law the rows cite, by
 * hand: twelve months for a bond sold on a recognised exchange, twenty-four otherwise (1961 s.2(42A); 2025 s.2(101)), "not more
 * than" being short-term in calendar months (D-303); a short-term gain at the slab rates and a long-term one under s.112 /
 * s.197; an individual's redemption no transfer (1961 s.47(viic)), and from TY 2026-27 only when held from original issue till
 * maturity (2025 s.70(1)(x) as substituted by FA 2026 s.43). Each bucket's gain is its consideration of 1000, at no cost.
 */
class GoldBondCapitalGainsTest {

    private static final String NOT_PAID = "NOT_PAID";

    private static final String OFF_EXCHANGE = "OFF_EXCHANGE";

    private static final CapitalGainsPart SHORT_TERM_SLAB = new CapitalGainsPart("SHORT_TERM_SLAB");

    private static final CapitalGainsPart LONG_TERM_OTHER = new CapitalGainsPart("LONG_TERM_OTHER");

    private static final Assessee HUF = new Huf(ResidentialStatus.RESIDENT);

    private static RulePack pack(int year) {
        TaxYearId taxYear = TaxYearId.of(year);
        return new ClasspathRulePackProvider("rulepacks", Set.of(taxYear),
                new JsonPackAssembler(LockedInstruments.of(taxYear))).load(taxYear);
    }

    private static NodeResult result(int year, CapitalGainsInput.Bucket bucket) {
        return result(year, Optional.empty(), bucket);
    }

    private static NodeResult result(int year, Optional<Assessee> assessee, CapitalGainsInput.Bucket bucket) {
        TaxYearId taxYear = TaxYearId.of(year);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        EngineInputs inputs = new EngineInputs(taxYear, plain.regime(),
                TemporalContext.forTaxYear(taxYear, taxYear.startsOn().plusMonths(5)), plain.entered(),
                assessee.orElse(plain.assessee()), plain.family(), plain.ledgers(), plain.elections(),
                new CapitalGainsInput(List.of(bucket), Instant.parse("2026-04-15T10:00:00Z"), "run-1"), plain.filing());
        return NodeHarness.with(pack(year)).regime(plain.regime()).inputs(inputs).run(new CapitalGainsNode());
    }

    private static CapitalGainsInput.Bucket bond(String acquiredOn, String transferredOn, String bought, String sold,
            Optional<LocalDate> maturesOn) {
        return bond("PURCHASE", acquiredOn, transferredOn, bought, sold, maturesOn);
    }

    private static CapitalGainsInput.Bucket bond(String mode, String acquiredOn, String transferredOn, String bought, String sold,
            Optional<LocalDate> maturesOn) {
        BucketFacts facts = new BucketFacts("GOLD_BOND", NOT_PAID, NOT_PAID, mode, Optional.empty(), LocalDate.parse(acquiredOn),
                LocalDate.parse(transferredOn), venue(bought), venue(sold), Map.of(), maturesOn, Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        return new CapitalGainsInput.Bucket(Money.of("1000"), Money.ZERO, List.of(), facts, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static SideVenue venue(String exchange) {
        return "-".equals(exchange) ? SideVenue.UNRECORDED : new SideVenue(Optional.of(exchange), Optional.empty());
    }

    private static CapitalGainsHead head(NodeResult result) {
        return (CapitalGainsHead) result.value();
    }

    private static BucketOutcome outcome(NodeResult result) {
        return head(result).bucketOutcomes().getFirst();
    }

    @ParameterizedTest(name = "TY {0}: {1} → {2} on {3}")
    @CsvSource({
        "2025, 2024-06-02, 2025-06-02, NSE, SHORT_TERM_SLAB",
        "2025, 2024-06-02, 2025-06-03, NSE, LONG_TERM_OTHER",
        "2026, 2025-06-02, 2026-06-02, BSE, SHORT_TERM_SLAB",
        "2026, 2025-06-02, 2026-06-03, BSE, LONG_TERM_OTHER"
    })
    void evaluate_whenAGoldBondIsSoldOnAnExchange_isLongTermOnlyAfterTwelveMonths(int year, String acquiredOn, String transferredOn,
            String exchange, String part) {
        // Given — exactly twelve months is "not more than", so short-term; a day more is long-term
        CapitalGainsInput.Bucket bucket = bond(acquiredOn, transferredOn, "-", exchange, Optional.empty());

        // When
        NodeResult result = result(year, bucket);

        // Then
        assertThat(head(result).part(new CapitalGainsPart(part))).isEqualTo(Money.of("1000"));
        assertThat(head(result).total()).isEqualTo(Money.of("1000"));
        assertThat(outcome(result).term().orElseThrow().row()).isEqualTo(RuleIds.CG_TERM_GOLD_BOND_LISTED);
        assertThat(outcome(result).term().orElseThrow().months()).contains(12);
    }

    @ParameterizedTest(name = "TY {0}: {1} → {2}")
    @CsvSource({
        "2025, 2023-06-02, 2025-06-02, SHORT_TERM_SLAB",
        "2025, 2023-06-01, 2025-06-02, LONG_TERM_OTHER",
        "2026, 2024-06-02, 2026-06-02, SHORT_TERM_SLAB",
        "2026, 2024-06-01, 2026-06-02, LONG_TERM_OTHER"
    })
    void evaluate_whenAHufRedeemsAGoldBond_isTakenByTheHeadAfterTwentyFourMonths(int year, String acquiredOn, String transferredOn,
            String part) {
        // Given — a redemption by a HUF is a transfer in both years (by "an individual" only), and an off-exchange transfer is
        // not shown listed, so twenty-four months
        CapitalGainsInput.Bucket bucket = bond(acquiredOn, transferredOn, OFF_EXCHANGE, OFF_EXCHANGE,
                Optional.of(LocalDate.parse(transferredOn)));

        // When
        NodeResult result = result(year, Optional.of(HUF), bucket);

        // Then
        assertThat(head(result).part(new CapitalGainsPart(part))).isEqualTo(Money.of("1000"));
        assertThat(outcome(result).leftOutBy()).isEmpty();
        assertThat(outcome(result).term().orElseThrow().row()).isEqualTo(RuleIds.CG_TERM_GOLD_BOND_OTHER);
        assertThat(outcome(result).term().orElseThrow().months()).contains(24);
    }

    @ParameterizedTest(name = "bought on {0}")
    @ValueSource(strings = {"-", "NSE", OFF_EXCHANGE})
    void evaluate_whenAnIndividualRedeemsAGoldBondInTy2025_leavesItOutWithANilLine(String bought) {
        // Given — 1961 s.47(viic) asks only that an individual's bond is redeemed: neither how it was bought nor its maturity
        CapitalGainsInput.Bucket bucket = bond("2018-06-01", "2025-06-02", bought, OFF_EXCHANGE, Optional.empty());

        // When
        NodeResult result = result(2025, bucket);

        // Then
        assertLeftOutByTheRedemptionRow(result);
    }

    @ParameterizedTest(name = "sold on {0}")
    @ValueSource(strings = {"2026-06-01", "2026-07-01"})
    void evaluate_whenAnIndividualRedeemsAnIssuedBondAtOrAfterMaturityInTy2026_leavesItOutWithANilLine(String transferredOn) {
        // Given — subscribed off-exchange (from the date of original issue) and redeemed on or after its maturity date
        CapitalGainsInput.Bucket bucket = bond("2018-06-01", transferredOn, OFF_EXCHANGE, OFF_EXCHANGE,
                Optional.of(LocalDate.parse("2026-06-01")));

        // When
        NodeResult result = result(2026, bucket);

        // Then
        assertLeftOutByTheRedemptionRow(result);
    }

    @ParameterizedTest(name = "acquired by {0}, redeemed {1}: left out {2}")
    @CsvSource({
        "IPO, 2026-06-01, true",
        "IPO, 2026-05-31, false",
        "GIFT, 2026-06-01, false",
        "INHERITANCE, 2026-06-01, false"
    })
    void evaluate_whenATy2026RedemptionsLotWasNotBought_isLeftOutOnlyWhenTheIssueAllottedItAndItMatured(String mode,
            String transferredOn, boolean leftOut) {
        // Given — W-540q12: an allotted lot names no venue; the issue itself credited it, so it is held from original issue
        CapitalGainsInput.Bucket bucket = bond(mode, "2018-06-01", transferredOn, "-", OFF_EXCHANGE,
                Optional.of(LocalDate.parse("2026-06-01")));

        // When
        NodeResult result = result(2026, bucket);

        // Then
        assertThat(outcome(result).leftOutBy().isPresent()).isEqualTo(leftOut);
        assertThat(head(result).total()).isEqualTo(leftOut ? Money.ZERO : Money.of("1000"));
    }

    @ParameterizedTest(name = "bought on {0}, sold {1}")
    @CsvSource({
        "OFF_EXCHANGE, 2026-05-31",
        "NSE, 2026-06-01",
        "-, 2026-06-01"
    })
    void evaluate_whenATy2026RedemptionIsNotHeldFromIssueTillMaturity_isTakenByTheHead(String bought, String transferredOn) {
        // Given — a day before maturity, or a bond not shown subscribed: a transfer under the substituted s.70(1)(x); held some
        // eight years and sold off-exchange, so long-term on the twenty-four-month row
        CapitalGainsInput.Bucket bucket = bond("2018-06-01", transferredOn, bought, OFF_EXCHANGE,
                Optional.of(LocalDate.parse("2026-06-01")));

        // When
        NodeResult result = result(2026, bucket);

        // Then
        assertThat(head(result).part(LONG_TERM_OTHER)).isEqualTo(Money.of("1000"));
        assertThat(outcome(result).leftOutBy()).isEmpty();
        assertThat(outcome(result).term().orElseThrow().row()).isEqualTo(RuleIds.CG_TERM_GOLD_BOND_OTHER);
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void evaluate_whenAGoldBondIsSoldOnAnExchange_isNeverLeftOut(int year) {
        // Given — a market sale is a transfer whoever sells: only a redemption (off-exchange, D-1086 Q1) is not
        CapitalGainsInput.Bucket bucket = bond("2018-06-01", year + "-06-01", OFF_EXCHANGE, "NSE",
                Optional.of(LocalDate.parse(year + "-06-01")));

        // When
        NodeResult result = result(year, bucket);

        // Then
        assertThat(head(result).part(LONG_TERM_OTHER)).isEqualTo(Money.of("1000"));
        assertThat(outcome(result).leftOutBy()).isEmpty();
    }

    @Test
    void evaluate_whenATy2026RedemptionHasNoRecordedMaturity_isRefusedNamingTheFact() {
        // Given — subscribed off-exchange and redeemed, but recorded before V19 kept the maturity: whether it was held till
        // maturity cannot be read
        CapitalGainsInput.Bucket bucket = bond("2018-06-01", "2026-06-01", OFF_EXCHANGE, OFF_EXCHANGE, Optional.empty());

        // When / Then
        assertThatThrownBy(() -> result(2026, bucket))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("capitalgains.matures.on");
    }

    private static void assertLeftOutByTheRedemptionRow(NodeResult result) {
        RuleId row = RuleIds.CG_GOLD_BOND_REDEMPTION;
        assertThat(head(result).total()).isEqualTo(Money.ZERO);
        assertThat(outcome(result).leftOutBy()).contains(row);
        assertThat(result.trace()).filteredOn(line -> line.rule().equals(row)).singleElement()
                .satisfies(line -> {
                    assertThat(line.out()).isEqualTo(MoneyValue.of(Money.ZERO));
                    assertThat(line.reason()).contains(new Reason(ReasonCodes.CG_NOT_A_TRANSFER, Map.of()));
                });
    }
}
