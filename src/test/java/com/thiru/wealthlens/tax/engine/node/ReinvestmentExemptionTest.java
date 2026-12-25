package com.thiru.wealthlens.tax.engine.node;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.SideVenue;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.input.HouseReinvestment;
import com.thiru.wealthlens.tax.engine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.tax.engine.pipeline.IndexedGain;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.pipeline.NodeValue;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.definition.ExemptReinvestment;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleIds;
import com.thiru.wealthlens.tax.engine.rules.id.ReasonCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.test.LockedInstruments;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The house-reinvestment exemption on the node's own cases (2025 s.86; 1961 s.54F; W-088i): the cap on the new house's
 * cost, the bar on other houses, the construction limb, and a window missed on each side. Every figure is worked by
 * hand in {@code docs/modules/taxengine.md} §11 (W-088i) from the row the case's own facts meet, never taken from a run.
 */
class ReinvestmentExemptionTest {

    private static final CapitalGainsPart LONG_TERM_LISTED_EQUITY = new CapitalGainsPart("LONG_TERM_LISTED_EQUITY");

    private static final CapitalGainsPart LONG_TERM_OTHER = new CapitalGainsPart("LONG_TERM_OTHER");

    private static final CapitalGainsPart SHORT_TERM_LISTED_EQUITY = new CapitalGainsPart("SHORT_TERM_LISTED_EQUITY");

    private static final SideVenue SOLD_ON_NSE = new SideVenue(Optional.of("NSE"), Optional.empty());

    private static final LocalDate SOLD = LocalDate.of(2026, 9, 1);

    private static RulePack pack(int year) {
        TaxYearId taxYear = TaxYearId.of(year);
        return new ClasspathRulePackProvider("rulepacks", Set.of(taxYear),
                new JsonPackAssembler(LockedInstruments.of(taxYear))).load(taxYear);
    }

    /**
     * An equity lot bought on {@code acquiredOn} for {@code cost} and sold on NSE for {@code consideration} on
     * {@code soldOn}, STT paid on both sides and no charge recorded — so the net consideration is the consideration.
     */
    private static CapitalGainsInput.Bucket bucket(String consideration, String cost, LocalDate acquiredOn,
            LocalDate soldOn) {
        BucketFacts facts = new BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(), acquiredOn,
                soldOn, SideVenue.UNRECORDED, SOLD_ON_NSE, Map.of(), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        return new CapitalGainsInput.Bucket(Money.of(consideration), Money.of(cost), List.of(), facts, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty());
    }

    /** A lot of the golden's figures, bought 2024-05-01 and sold on {@code soldOn}. */
    private static CapitalGainsInput.Bucket goldenBucket(LocalDate soldOn) {
        return bucket("12000000", "4000000", LocalDate.of(2024, 5, 1), soldOn);
    }

    /** A house bought for {@code cost} on {@code newAssetOn}, with no other house in the way. */
    private static HouseReinvestment house(LocalDate transfer, LocalDate newAssetOn, String cost) {
        return new HouseReinvestment(transfer, Optional.of(newAssetOn), false, Money.of(cost), 0, 0, List.of());
    }

    /** The head on {@code buckets}, the taxpayer having entered {@code reinvestments}. */
    private static NodeResult result(int year, List<HouseReinvestment> reinvestments,
            List<CapitalGainsInput.Bucket> buckets) {
        TaxYearId taxYear = TaxYearId.of(year);
        RulePack pack = pack(year);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        EnteredFacts entered = EnteredFacts.none().withHouseReinvestments(reinvestments);
        EngineInputs inputs = new EngineInputs(taxYear, plain.regime(),
                TemporalContext.forTaxYear(taxYear, taxYear.startsOn().plusMonths(5)), entered, plain.assessee(),
                plain.family(), plain.ledgers(), plain.elections(),
                new CapitalGainsInput(buckets, Instant.parse("2026-04-15T10:00:00Z"), "run-1"),
                plain.filing());
        return NodeHarness.with(pack).regime(plain.regime()).inputs(inputs).run(new CapitalGainsNode());
    }

    private static NodeResult result(int year, List<HouseReinvestment> reinvestments, CapitalGainsInput.Bucket bucket) {
        return result(year, reinvestments, List.of(bucket));
    }

    private static NodeResult result(int year, HouseReinvestment reinvestment, CapitalGainsInput.Bucket bucket) {
        return result(year, List.of(reinvestment), bucket);
    }

    /** The head on several buckets, one house claimed for {@link #SOLD}. */
    private static NodeResult result(HouseReinvestment reinvestment, CapitalGainsInput.Bucket... buckets) {
        return result(2026, List.of(reinvestment), List.of(buckets));
    }

    /** A lot of {@code consideration} on {@code cost}, bought on {@code acquiredOn} and sold on {@link #SOLD}. */
    private static CapitalGainsInput.Bucket lot(String consideration, String cost, LocalDate acquiredOn) {
        return bucket(consideration, cost, acquiredOn, SOLD);
    }

    private static CapitalGainsHead head(NodeResult result) {
        return (CapitalGainsHead) result.value();
    }

    /** The exemption lines' gains in and out, in the order written. */
    private static List<List<NodeValue>> exemptionFigures(NodeResult result) {
        return result.trace().stream()
                .filter(line -> line.rule().equals(RuleIds.CG_EXEMPT_RESIDENTIAL_HOUSE))
                .filter(line -> line.kind() == StepKind.EXEMPTION)
                .map(line -> List.of(line.in(), line.out()))
                .toList();
    }

    private static List<NodeValue> inOut(String in, String out) {
        return List.<NodeValue>of(MoneyValue.of(Money.of(in)), MoneyValue.of(Money.of(out)));
    }

    /** The one exemption line, its figures the gain before and after; the reason it exempted nothing is its own. */
    private static TraceLine exemptionLine(NodeResult result, Money before, Money after) {
        return result.trace().stream()
                .filter(line -> line.rule().equals(RuleIds.CG_EXEMPT_RESIDENTIAL_HOUSE))
                .filter(line -> line.kind() == StepKind.EXEMPTION)
                .findFirst()
                .map(line -> {
                    assertThat(line.in()).isEqualTo(MoneyValue.of(before));
                    assertThat(line.out()).isEqualTo(MoneyValue.of(after));
                    return line;
                })
                .orElseThrow(() -> new AssertionError("no exemption line in " + result.trace()));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void evaluate_whenTheNewHouseIsBoughtInsideTheWindow_exemptsTheCostsShareOfTheGain(int year) {
        // Given — a gain of 80,00,000 on an equity lot, and 60,00,000 of it put into a house after the sale
        LocalDate sold = year == 2026 ? SOLD : LocalDate.of(2025, 9, 1);
        LocalDate bought = year == 2026 ? LocalDate.of(2027, 1, 15) : LocalDate.of(2026, 1, 15);
        LocalDate acquired = year == 2026 ? LocalDate.of(2024, 5, 1) : LocalDate.of(2023, 5, 1);

        // When
        NodeResult result = result(year, house(sold, bought, "6000000"),
                bucket("12000000", "4000000", acquired, sold));

        // Then — 80,00,000 × 60,00,000 / 1,20,00,000, and the rest charged in the listed-equity part
        assertThat(exemptionLine(result, Money.of("8000000"), Money.of("4000000")).reason())
                .contains(costAgainst(ReasonCodes.CG_REINVESTMENT_SHARE, "6000000", "12000000"));
        assertThat(((CapitalGainsHead) result.value()).part(LONG_TERM_LISTED_EQUITY)).isEqualTo(Money.of("4000000"));
    }

    @Test
    void evaluate_whenTheNewHouseCostsMoreThanTheNetConsideration_exemptsTheWholeGain() {
        // Given — a gain of 30,00,000 and a house of 45,00,000 against a net consideration of 40,00,000
        // When
        NodeResult result = result(2026, house(SOLD, LocalDate.of(2027, 1, 15), "4500000"),
                bucket("4000000", "1000000", LocalDate.of(2024, 5, 1), SOLD));

        // Then — s.86(1)(ii) / s.54F(1)(a): the whole gain is exempt and no part is charged
        assertThat(exemptionLine(result, Money.of("3000000"), Money.ZERO).reason())
                .contains(costAgainst(ReasonCodes.CG_REINVESTMENT_WHOLE, "4500000", "4000000"));
        assertThat(((CapitalGainsHead) result.value()).part(LONG_TERM_LISTED_EQUITY)).isEqualTo(Money.ZERO);
    }

    @Test
    void evaluate_whenTheNewHouseCostsMoreThanTheCap_exemptsTheCappedSharesOfTheGain() {
        // Given — a gain of 15,00,00,000, a net consideration of 20,00,00,000, and a house of 12,00,00,000 whose
        // cost the row caps at 10,00,00,000
        // When
        NodeResult result = result(2026, house(SOLD, LocalDate.of(2027, 1, 15), "120000000"),
                bucket("200000000", "50000000", LocalDate.of(2024, 5, 1), SOLD));

        // Then — 15,00,00,000 × 10,00,00,000 / 20,00,00,000 = 7,50,00,000 exempt, and it says the cost was capped
        TraceLine line = exemptionLine(result, Money.of("150000000"), Money.of("75000000"));
        assertThat(line.limitedBy()).hasValueSatisfying(reason -> assertThat(reason).contains("capped at"));
        assertThat(line.reason()).contains(costAgainst(ReasonCodes.CG_REINVESTMENT_SHARE, "100000000", "200000000"));
        assertThat(((CapitalGainsHead) result.value()).part(LONG_TERM_LISTED_EQUITY)).isEqualTo(Money.of("75000000"));
    }

    @Test
    void evaluate_whenTheTaxpayerOwnsTwoOtherHouses_chargesTheWholeGain() {
        // Given — the golden's figures, and two other residential houses on the transfer date
        HouseReinvestment barred = new HouseReinvestment(SOLD, Optional.of(LocalDate.of(2027, 1, 15)), false,
                Money.of("6000000"), 2, 0, List.of());

        // When
        NodeResult result = result(2026, barred, goldenBucket(SOLD));

        // Then — the row's bar is not met, so the node writes no exemption line and charges 80,00,000
        assertThat(result.trace()).noneMatch(line -> line.rule().equals(RuleIds.CG_EXEMPT_RESIDENTIAL_HOUSE));
        assertThat(((CapitalGainsHead) result.value()).part(LONG_TERM_LISTED_EQUITY)).isEqualTo(Money.of("8000000"));
    }

    @Test
    void evaluate_whenAnotherHouseIsBoughtInsideTheWindow_chargesTheWholeGain() {
        // Given — the golden's figures, and a second house bought after the sale inside the two-year window
        HouseReinvestment barred = new HouseReinvestment(SOLD, Optional.of(LocalDate.of(2027, 1, 15)), false,
                Money.of("6000000"), 1, 1, List.of());

        // When
        NodeResult result = result(2026, barred, goldenBucket(SOLD));

        // Then
        assertThat(result.trace()).noneMatch(line -> line.rule().equals(RuleIds.CG_EXEMPT_RESIDENTIAL_HOUSE));
        assertThat(((CapitalGainsHead) result.value()).part(LONG_TERM_LISTED_EQUITY)).isEqualTo(Money.of("8000000"));
    }

    @ParameterizedTest(name = "the house bought on {0} is outside the window")
    @ValueSource(strings = {"2025-08-31", "2028-09-02"})
    void evaluate_whenTheNewHouseIsBoughtOutsideTheWindow_exemptsNothing(String boughtOn) {
        // Given — the golden's figures; the window runs from 2025-09-01 (a year before the sale) to 2028-09-01 (two
        // years after it)
        // When
        NodeResult result = result(2026, house(SOLD, LocalDate.parse(boughtOn), "6000000"), goldenBucket(SOLD));

        // Then — the row is met, so the line is written, and it says why nothing is exempt
        TraceLine line = exemptionLine(result, Money.of("8000000"), Money.of("8000000"));
        assertThat(line.limitedBy()).hasValueSatisfying(reason -> assertThat(reason).contains("outside the window"));
        assertThat(line.reason()).contains(outsideWindow(boughtOn, "2025-09-01", "2028-09-01"));
    }

    @ParameterizedTest(name = "the house bought on {0} is on the window's edge")
    @ValueSource(strings = {"2025-09-01", "2028-09-01"})
    void evaluate_whenTheNewHouseIsBoughtOnTheWindowsEdge_exemptsTheCostsShare(String boughtOn) {
        // Given — the same figures, a year before or two years after the sale to the day
        // When
        NodeResult result = result(2026, house(SOLD, LocalDate.parse(boughtOn), "6000000"), goldenBucket(SOLD));

        // Then
        exemptionLine(result, Money.of("8000000"), Money.of("4000000"));
    }

    @Test
    void evaluate_whenTheHouseIsBuiltInsideThreeYears_exemptsTheCostsShare() {
        // Given — the golden's figures, a house built 2027-01-15
        HouseReinvestment built = new HouseReinvestment(SOLD, Optional.of(LocalDate.of(2027, 1, 15)), true,
                Money.of("6000000"), 0, 0, List.of());

        // When
        NodeResult result = result(2026, built, goldenBucket(SOLD));

        // Then — built within three years of the sale, so the same share is exempt
        exemptionLine(result, Money.of("8000000"), Money.of("4000000"));
    }

    @Test
    void evaluate_whenTheHouseIsBuiltAfterThreeYears_exemptsNothing() {
        // Given — the golden's figures, a house built 2029-09-02, past the three years the row gives
        HouseReinvestment built = new HouseReinvestment(SOLD, Optional.of(LocalDate.of(2029, 9, 2)), true,
                Money.of("6000000"), 0, 0, List.of());

        // When
        NodeResult result = result(2026, built, goldenBucket(SOLD));

        // Then
        TraceLine line = exemptionLine(result, Money.of("8000000"), Money.of("8000000"));
        assertThat(line.limitedBy()).hasValueSatisfying(reason -> assertThat(reason).contains("outside the window"));
        assertThat(line.reason()).contains(outsideWindow("2029-09-02", "2026-09-01", "2029-09-01"));
    }

    @Test
    void evaluate_whenTheSaleShowsNoGainTogether_exemptsNothingAndSaysSo() {
        // Given — W-327d2: a lot gaining 10,00,000 (30,00,000 on 20,00,000) and a lot losing 20,00,000 (20,00,000
        // on 40,00,000), sold together, and a house of 60,00,000
        HouseReinvestment house = house(SOLD, LocalDate.of(2027, 1, 15), "6000000");

        // When
        NodeResult result = result(house, lot("3000000", "2000000", LocalDate.of(2023, 5, 1)),
                lot("2000000", "4000000", LocalDate.of(2024, 5, 1)));

        // Then — together −10,00,000, so nothing is exempt; the gaining lot's line says why
        assertThat(exemptionFigures(result)).containsExactly(inOut("1000000", "1000000"));
        assertThat(exemptionLine(result, Money.of("1000000"), Money.of("1000000")).reason())
                .contains(new Reason(ReasonCodes.CG_REINVESTMENT_NO_GAIN, Map.of()));
    }

    private static Reason costAgainst(ReasonCode code, String cost, String consideration) {
        return new Reason(code, Map.of("cost", new ReasonFact.MoneyFact(Money.of(cost)),
                "consideration", new ReasonFact.MoneyFact(Money.of(consideration))));
    }

    private static Reason outsideWindow(String house, String from, String to) {
        return new Reason(ReasonCodes.CG_REINVESTMENT_OUTSIDE_WINDOW, Map.of(
                "house", new ReasonFact.DateFact(LocalDate.parse(house)),
                "from", new ReasonFact.DateFact(LocalDate.parse(from)), "to", new ReasonFact.DateFact(LocalDate.parse(to))));
    }

    @ParameterizedTest(name = "a house of {0} against {1} exempts {2} of a gain of 30,000")
    @CsvSource({"10000, 40000, 7500", "39999, 40000, 29999.25", "30000, 40000, 22500"})
    void evaluate_whenTheNewHouseCostsLessThanTheNetConsideration_exemptsItsProportion(String cost,
            String netConsideration, String exempt) {
        // Given — a gain of 30,000: the consideration 40,000 less the cost 10,000
        // When
        NodeResult result = result(2026, house(SOLD, LocalDate.of(2027, 1, 15), cost),
                bucket(netConsideration, "10000", LocalDate.of(2024, 5, 1), SOLD));

        // Then — 30,000 × cost / net consideration, to the paisa
        exemptionLine(result, Money.of("30000"), Money.of("30000").minus(Money.of(exempt)));
    }

    @Test
    void evaluate_whenTwoReinvestmentsNameTheSameTransfer_refusesTheComputation() {
        // Given — the golden's bucket, and two entries for its transfer date
        List<HouseReinvestment> two = List.of(house(SOLD, LocalDate.of(2027, 1, 15), "6000000"),
                house(SOLD, LocalDate.of(2027, 2, 1), "2000000"));

        // When / Then — neither is chosen for the other
        assertThatThrownBy(() -> result(2026, two, goldenBucket(SOLD)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("2 reinvestments name the transfer");
    }

    @Test
    void evaluate_whenOneHouseIsClaimedForASaleOfTwoLots_measuresTheSaleOnce() {
        // Given — two long-term lots sold together, each 60,00,000 on a cost of 20,00,000, and one house of 60,00,000
        HouseReinvestment house = house(SOLD, LocalDate.of(2027, 1, 15), "6000000");

        // When
        NodeResult result = result(house, lot("6000000", "2000000", LocalDate.of(2023, 5, 1)),
                lot("6000000", "2000000", LocalDate.of(2024, 5, 1)));

        // Then — 80,00,000 × 60,00,000 / 1,20,00,000 = 40,00,000 exempt, 20,00,000 from each lot by its gain
        assertThat(exemptionFigures(result)).containsExactly(inOut("4000000", "2000000"), inOut("4000000", "2000000"));
        assertThat(exemptionLine(result, Money.of("4000000"), Money.of("2000000")).limitedBy()).hasValueSatisfying(
                reason -> assertThat(reason).contains("measured with the 2 buckets transferred on 2026-09-01"));
        assertThat(head(result).part(LONG_TERM_LISTED_EQUITY)).isEqualTo(Money.of("4000000"));
    }

    @Test
    void evaluate_whenTheSameSaleIsOneBucketOrTwo_chargesTheSameGain() {
        // Given — the sale of the case above, once as two lots and once as the single bucket portfolio makes when
        // both lots share a key
        HouseReinvestment house = house(SOLD, LocalDate.of(2027, 1, 15), "6000000");

        // When
        Money asTwo = head(result(house, lot("6000000", "2000000", LocalDate.of(2023, 5, 1)),
                lot("6000000", "2000000", LocalDate.of(2024, 5, 1)))).part(LONG_TERM_LISTED_EQUITY);
        Money asOne = head(result(house, lot("12000000", "4000000", LocalDate.of(2023, 5, 1))))
                .part(LONG_TERM_LISTED_EQUITY);

        // Then — 40,00,000 either way
        assertThat(asTwo).isEqualTo(Money.of("4000000"));
        assertThat(asOne).isEqualTo(asTwo);
    }

    @Test
    void evaluate_whenAShortTermLotIsSoldTheSameDay_leavesItOutOfTheMeasure() {
        // Given — a long-term lot of 60,00,000 on 20,00,000, a lot bought six months earlier on the same figures, and
        // a house of 60,00,000
        HouseReinvestment house = house(SOLD, LocalDate.of(2027, 1, 15), "6000000");

        // When
        NodeResult result = result(house, lot("6000000", "2000000", LocalDate.of(2023, 5, 1)),
                lot("6000000", "2000000", LocalDate.of(2026, 3, 1)));

        // Then — the row reaches the long-term lot alone; 60,00,000 ≥ its net consideration, so its 40,00,000 is
        // exempt, and the short-term 40,00,000 is charged
        assertThat(exemptionFigures(result)).containsExactly(inOut("4000000", "0"));
        assertThat(head(result).part(LONG_TERM_LISTED_EQUITY)).isEqualTo(Money.ZERO);
        assertThat(head(result).part(SHORT_TERM_LISTED_EQUITY)).isEqualTo(Money.of("4000000"));
    }

    @Test
    void evaluate_whenALotOfTheSaleMadeALoss_measuresTheSaleOnItsNetGain() {
        // Given — a lot gaining 40,00,000 (60,00,000 on 20,00,000), a lot losing 10,00,000 (30,00,000 on 40,00,000),
        // and a house of 45,00,000
        HouseReinvestment house = house(SOLD, LocalDate.of(2027, 1, 15), "4500000");

        // When
        NodeResult result = result(house, lot("6000000", "2000000", LocalDate.of(2023, 5, 1)),
                lot("3000000", "4000000", LocalDate.of(2024, 5, 1)));

        // Then — 30,00,000 × 45,00,000 / 90,00,000 = 15,00,000 exempt, all of it from the gaining lot; 25,00,000
        // less the 10,00,000 loss leaves 15,00,000, as the sale in one bucket would
        assertThat(exemptionFigures(result)).containsExactly(inOut("4000000", "2500000"));
        assertThat(head(result).part(LONG_TERM_LISTED_EQUITY)).isEqualTo(Money.of("1500000"));
    }

    @Test
    void evaluate_whenTheSalesLotsTogetherShowNoGain_exemptsNothing() {
        // Given — a lot gaining 10,00,000 (30,00,000 on 20,00,000), a lot losing 20,00,000 (20,00,000 on 40,00,000),
        // and a house of 50,00,000
        HouseReinvestment house = house(SOLD, LocalDate.of(2027, 1, 15), "5000000");

        // When
        NodeResult result = result(house, lot("3000000", "2000000", LocalDate.of(2023, 5, 1)),
                lot("2000000", "4000000", LocalDate.of(2024, 5, 1)));

        // Then — the sale lost 10,00,000, so nothing is exempt and the loss is carried
        assertThat(exemptionFigures(result)).containsExactly(inOut("1000000", "1000000"));
        assertThat(exemptionLine(result, Money.of("1000000"), Money.of("1000000")).limitedBy()).hasValueSatisfying(
                reason -> assertThat(reason).contains("show no gain"));
        assertThat(head(result).longTermLossLeft()).isEqualTo(Money.of("1000000"));
    }

    @Test
    void evaluate_whenTheExemptionSplitsUnevenly_givesTheLastLotTheRemainder() {
        // Given — three lots of 30,00,000 on 20,00,000 and a house of 10,00,001
        HouseReinvestment house = house(SOLD, LocalDate.of(2027, 1, 15), "1000001");

        // When
        NodeResult result = result(house, lot("3000000", "2000000", LocalDate.of(2023, 5, 1)),
                lot("3000000", "2000000", LocalDate.of(2023, 6, 1)), lot("3000000", "2000000", LocalDate.of(2023, 7, 1)));

        // Then — 30,00,000 × 10,00,001 / 90,00,000 = 3,33,333.67 exempt: 1,11,111.22 from the first two lots and the
        // remaining 1,11,111.23 from the last, so 26,66,666.33 is charged
        assertThat(exemptionFigures(result)).containsExactly(inOut("1000000", "888888.78"),
                inOut("1000000", "888888.78"), inOut("1000000", "888888.77"));
        assertThat(head(result).part(LONG_TERM_LISTED_EQUITY)).isEqualTo(Money.of("2666666.33"));
    }

    @Test
    void evaluate_whenAnotherLotIsSoldOnAnotherDate_leavesItCharged() {
        // Given — a lot sold on the claim's date and a lot sold a month later, each 60,00,000 on 20,00,000, and a
        // house of 60,00,000 claimed for the first sale
        HouseReinvestment house = house(SOLD, LocalDate.of(2027, 1, 15), "6000000");

        // When
        NodeResult result = result(house, lot("6000000", "2000000", LocalDate.of(2023, 5, 1)),
                bucket("6000000", "2000000", LocalDate.of(2023, 5, 1), LocalDate.of(2026, 10, 1)));

        // Then — the first sale's whole 40,00,000 is exempt; the second's 40,00,000 is charged
        assertThat(exemptionFigures(result)).containsExactly(inOut("4000000", "0"));
        assertThat(head(result).part(LONG_TERM_LISTED_EQUITY)).isEqualTo(Money.of("4000000"));
    }

    // -- W-088i6 & W-088i4: non-residential land/building against the shipped pack (residential house excluded) ----

    @Test
    void evaluate_whenLandHasPartialReinvestment_exemptsSameProportionOfIndexedGain() {
        // Given — TY 2026-27 non-residential plot bought 2012-06-01 (CII 200) for 25,00,000, sold 2026-09-01 (CII 384)
        // for 1,00,00,000 → indexed cost 48,00,000; raw gain 75,00,000; raw indexed gain 52,00,000; house 50,00,000
        CapitalGainsInput.Bucket land = landBucket("10000000", "2500000", LocalDate.of(2012, 6, 1), SOLD, false);
        HouseReinvestment house = house(SOLD, LocalDate.of(2027, 1, 15), "5000000");

        // When
        NodeResult result = result(2026, List.of(house), land);

        // Then — 50% off each measure: unindexed 37,50,000, indexed 26,00,000 (not 14,50,000)
        CapitalGainsHead computed = head(result);
        assertThat(computed.part(LONG_TERM_OTHER)).isEqualTo(Money.of("3750000"));
        assertThat(computed.indexedGains(LONG_TERM_OTHER))
                .containsExactly(new IndexedGain(Money.of("3750000"), Money.of("2600000")));
    }

    @Test
    void evaluate_whenLandHasHighIndexedCostAndPartialReinvestment_keepsProportionalIndexedGain() {
        // Given — 1,00,00,000 sale on 40,00,000 cost (indexed cost 76,80,000 → raw gain 60,00,000, raw indexed
        // 23,20,000); house 50,00,000 (50%): amount-subtraction would have wiped out indexed gain to 0
        CapitalGainsInput.Bucket land = landBucket("10000000", "4000000", LocalDate.of(2012, 6, 1), SOLD, false);
        HouseReinvestment house = house(SOLD, LocalDate.of(2027, 1, 15), "5000000");

        // When
        NodeResult result = result(2026, List.of(house), land);

        // Then — 50% off each measure: unindexed 30,00,000, indexed 11,60,000 (20% = 2,32,000 still wins over 3,75,000)
        CapitalGainsHead computed = head(result);
        assertThat(computed.part(LONG_TERM_OTHER)).isEqualTo(Money.of("3000000"));
        assertThat(computed.indexedGains(LONG_TERM_OTHER))
                .containsExactly(new IndexedGain(Money.of("3000000"), Money.of("1160000")));
    }

    @Test
    void evaluate_whenLandHasFullReinvestment_exemptsBothMeasuresInFull() {
        // Given — 1,00,00,000 sale on 25,00,000 cost, house 1,00,00,000 (100%)
        CapitalGainsInput.Bucket land = landBucket("10000000", "2500000", LocalDate.of(2012, 6, 1), SOLD, false);
        HouseReinvestment house = house(SOLD, LocalDate.of(2027, 1, 15), "10000000");

        // When
        NodeResult result = result(2026, List.of(house), land);

        // Then
        CapitalGainsHead computed = head(result);
        assertThat(computed.part(LONG_TERM_OTHER)).isEqualTo(Money.ZERO);
        assertThat(computed.indexedGains(LONG_TERM_OTHER)).isEmpty();
    }

    @Test
    void evaluate_whenLandHasNoReinvestment_leavesIndexedGainUnchanged() {
        // Given — 1,00,00,000 sale on 25,00,000 cost, no reinvestment
        CapitalGainsInput.Bucket land = landBucket("10000000", "2500000", LocalDate.of(2012, 6, 1), SOLD, false);

        // When
        NodeResult result = result(2026, List.of(), land);

        // Then
        CapitalGainsHead computed = head(result);
        assertThat(computed.part(LONG_TERM_OTHER)).isEqualTo(Money.of("7500000"));
        assertThat(computed.indexedGains(LONG_TERM_OTHER))
                .containsExactly(new IndexedGain(Money.of("7500000"), Money.of("5200000")));
    }

    @Test
    void evaluate_whenSoldPropertyIsAResidentialHouse_doesNotExemptUnderSection86() {
        // Given — W-088i4: 2025 s.86(1) / 1961 s.54F(1) exclude a residential house as the original asset
        CapitalGainsInput.Bucket residentialHouse =
                landBucket("10000000", "4000000", LocalDate.of(2012, 6, 1), SOLD, true);
        HouseReinvestment house = house(SOLD, LocalDate.of(2027, 1, 15), "5000000");

        // When
        NodeResult result = result(2026, List.of(house), residentialHouse);

        // Then — no exemption: full 60,00,000 unindexed and 23,20,000 indexed remain charged
        CapitalGainsHead computed = head(result);
        assertThat(exemptionFigures(result)).isEmpty();
        assertThat(computed.part(LONG_TERM_OTHER)).isEqualTo(Money.of("6000000"));
        assertThat(computed.indexedGains(LONG_TERM_OTHER))
                .containsExactly(new IndexedGain(Money.of("6000000"), Money.of("2320000")));
    }

    @Test
    void evaluate_whenTheHouseIsBuiltBeforeTheTransfer_exemptsNothingUnderShippedZeroMonthStart() {
        // Given — W-088i7: shipped CG-EXEMPT-RESIDENTIAL-HOUSE sets monthsBeforeConstruction = 0
        HouseReinvestment builtDayBefore = new HouseReinvestment(SOLD, Optional.of(LocalDate.of(2026, 8, 31)), true,
                Money.of("6000000"), 0, 0, List.of());
        HouseReinvestment builtOnTransfer = new HouseReinvestment(SOLD, Optional.of(SOLD), true, Money.of("6000000"), 0, 0, List.of());

        // When
        NodeResult rejected = result(2026, builtDayBefore, goldenBucket(SOLD));
        NodeResult accepted = result(2026, builtOnTransfer, goldenBucket(SOLD));

        // Then
        TraceLine line = exemptionLine(rejected, Money.of("8000000"), Money.of("8000000"));
        assertThat(line.reason()).contains(outsideWindow("2026-08-31", "2026-09-01", "2029-09-01"));
        exemptionLine(accepted, Money.of("8000000"), Money.of("4000000"));
    }

    @Test
    void evaluate_whenTheRowAllowsMonthsBeforeConstruction_honoursTheRowsStartBoundary() {
        // Given — W-088i7: pack rule sets monthsBeforeConstruction = 6 (window 2026-03-01 to 2029-09-01);
        // fails if ReinvestmentExemption ignores definition.monthsBeforeConstruction()
        RulePack widened = packWithMonthsBeforeConstruction(2026, 6);
        HouseReinvestment threeMonthsBefore = new HouseReinvestment(SOLD, Optional.of(LocalDate.of(2026, 6, 1)), true,
                Money.of("6000000"), 0, 0, List.of());
        HouseReinvestment sevenMonthsBefore = new HouseReinvestment(SOLD, Optional.of(LocalDate.of(2026, 2, 1)), true,
                Money.of("6000000"), 0, 0, List.of());

        // When
        NodeResult inside = resultWithPack(widened, List.of(threeMonthsBefore), List.of(goldenBucket(SOLD)));
        NodeResult outside = resultWithPack(widened, List.of(sevenMonthsBefore), List.of(goldenBucket(SOLD)));

        // Then
        exemptionLine(inside, Money.of("8000000"), Money.of("4000000"));
        TraceLine rejectedLine = exemptionLine(outside, Money.of("8000000"), Money.of("8000000"));
        assertThat(rejectedLine.reason()).contains(outsideWindow("2026-02-01", "2026-03-01", "2029-09-01"));
    }

    private static NodeResult resultWithPack(RulePack pack, List<HouseReinvestment> reinvestments,
            List<CapitalGainsInput.Bucket> buckets) {
        TaxYearId taxYear = pack.taxYear();
        EngineInputs plain = NodeHarness.plainTaxpayer();
        EnteredFacts entered = EnteredFacts.none().withHouseReinvestments(reinvestments);
        EngineInputs inputs = new EngineInputs(taxYear, plain.regime(),
                TemporalContext.forTaxYear(taxYear, taxYear.startsOn().plusMonths(5)), entered, plain.assessee(),
                plain.family(), plain.ledgers(), plain.elections(),
                new CapitalGainsInput(buckets, Instant.parse("2026-04-15T10:00:00Z"), "run-1"),
                plain.filing());
        return NodeHarness.with(pack).regime(plain.regime()).inputs(inputs).run(new CapitalGainsNode());
    }

    private static RulePack packWithMonthsBeforeConstruction(int year, int monthsBeforeConstruction) {
        RulePack base = pack(year);
        RuleRow original = base.rules().get(RuleIds.CG_EXEMPT_RESIDENTIAL_HOUSE);
        List<RuleVersion> rewritten = original.versions().stream().map(v -> {
            ExemptReinvestment def = (ExemptReinvestment) v.definition().orElseThrow();
            return new RuleVersion(v.validity(), v.regimes(), v.cap(), v.relief(), v.rounding(),
                    Optional.of(new ExemptReinvestment(def.monthsBeforePurchase(), def.monthsAfterPurchase(),
                            monthsBeforeConstruction, def.monthsAfterConstruction(), def.newAssetCostCap(), def.depositBy())),
                    v.conditions(), v.provision1961(), v.provision2025(), v.introducedBy(), v.legalStatus(),
                    v.publicationStatus(), v.provenance());
        }).toList();
        RuleRow updated = new RuleRow(original.id(), original.axis(), rewritten, original.midYearCombination(),
                original.midYearCombinationRule(), original.prorationBasis(), original.headProvenance());
        Map<RuleId, RuleRow> rules = new LinkedHashMap<>(base.rules());
        rules.put(RuleIds.CG_EXEMPT_RESIDENTIAL_HOUSE, updated);
        return new RulePack(base.taxYear(), base.layers(), base.instruments(), rules, base.ruleSets(),
                base.components(), base.regimes(), base.disallowanceSets(), base.conditionSets(), base.funds(),
                base.declarations(), base.itrForms(), base.explanations(), base.certificates(), base.claims());
    }

    private static CapitalGainsInput.Bucket landBucket(
            String consideration, String cost, LocalDate acquiredOn, LocalDate soldOn, boolean residential) {
        BucketFacts facts = new BucketFacts("LAND_OR_BUILDING", "NOT_APPLICABLE", "NOT_APPLICABLE", "PURCHASE",
                Optional.empty(), acquiredOn, soldOn, SideVenue.UNRECORDED, SideVenue.UNRECORDED,
                Map.of("capitalgains.property.residential", residential ? 1L : 0L), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        return new CapitalGainsInput.Bucket(Money.of(consideration), Money.of(cost), List.of(), facts, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty());
    }

    /** {@code spent} on a house not yet bought, and one deposit, for the golden's sale; the return is due 2027-07-31. */
    private static HouseReinvestment deposited(String spent, LocalDate depositedOn, String amount) {
        return new HouseReinvestment(SOLD, Optional.empty(), false, Money.of(spent), 0, 0,
                List.of(new HouseReinvestment.Deposit(depositedOn, Money.of(amount))));
    }

    @ParameterizedTest(name = "{0} spent and {1} deposited")
    @CsvSource({"0, 6000000", "2000000, 4000000"})
    void evaluate_whenADepositIsMadeInTime_countsItAsTheHousesCost(String spent, String amount) {
        // When — s.86(3): 80,00,000 × 60,00,000 / 1,20,00,000 = 40,00,000 exempt, on the due date itself (W-088i2)
        NodeResult result = result(2026, deposited(spent, LocalDate.of(2027, 7, 31), amount), goldenBucket(SOLD));

        // Then
        TraceLine line = exemptionLine(result, Money.of("8000000"), Money.of("4000000"));
        assertThat(line.reason()).contains(new Reason(ReasonCodes.CG_REINVESTMENT_DEPOSIT_SHARE, Map.of(
                "cost", new ReasonFact.MoneyFact(Money.of("6000000")), "deposited", new ReasonFact.MoneyFact(Money.of(amount)),
                "consideration", new ReasonFact.MoneyFact(Money.of("12000000")))));
    }

    @Test
    void evaluate_whenTheDepositReachesTheNetConsideration_exemptsTheWholeGain() {
        // When
        NodeResult result = result(2026, deposited("0", LocalDate.of(2027, 7, 1), "12000000"), goldenBucket(SOLD));

        // Then
        TraceLine line = exemptionLine(result, Money.of("8000000"), Money.ZERO);
        assertThat(line.reason()).hasValueSatisfying(reason ->
                assertThat(reason.code()).isEqualTo(ReasonCodes.CG_REINVESTMENT_DEPOSIT_WHOLE));
    }

    @Test
    void evaluate_whenADepositIsMadeAfterTheDueDate_doesNotCountIt() {
        // When — s.86(2)(b): not later than the due date, 2027-07-31
        NodeResult result = result(2026, deposited("0", LocalDate.of(2027, 8, 1), "6000000"), goldenBucket(SOLD));

        // Then
        TraceLine line = exemptionLine(result, Money.of("8000000"), Money.of("8000000"));
        assertThat(line.reason()).contains(new Reason(ReasonCodes.CG_REINVESTMENT_DEPOSIT_LATE, Map.of(
                "late", new ReasonFact.MoneyFact(Money.of("6000000")), "by", new ReasonFact.DateFact(LocalDate.of(2027, 7, 31)),
                "cost", new ReasonFact.MoneyFact(Money.ZERO), "consideration", new ReasonFact.MoneyFact(Money.of("12000000")))));
    }

    @Test
    void evaluate_whenADepositExceedsTheCap_countsTenCrore() {
        // Given — s.86(8): 6,00,00,000 gained on 12,00,00,000, all of it deposited
        // When
        NodeResult result = result(2026, deposited("0", LocalDate.of(2027, 7, 1), "120000000"),
                bucket("120000000", "60000000", LocalDate.of(2024, 5, 1), SOLD));

        // Then — 6,00,00,000 × 10,00,00,000 / 12,00,00,000 = 5,00,00,000 exempt
        exemptionLine(result, Money.of("60000000"), Money.of("10000000"));
    }

    @Test
    void evaluate_whenAHouseDatedAfterTheReturnIsEnteredWithADeposit_isRefused() {
        // Given — the house may have been paid for out of the deposit, which would count that money twice
        HouseReinvestment twice = new HouseReinvestment(SOLD, Optional.of(LocalDate.of(2027, 12, 1)), false,
                Money.of("6000000"), 0, 0,
                List.of(new HouseReinvestment.Deposit(LocalDate.of(2027, 7, 1), Money.of("6000000"))));

        // When / Then
        assertThatThrownBy(() -> result(2026, twice, goldenBucket(SOLD))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("counted twice");
    }

    @Test
    void evaluate_whenADepositIsMadeAfterAnEarlyReturn_doesNotCountIt() {
        // Given — s.86(2)(b): before the return is filed. Filed 2027-06-30, deposited 2027-07-10, due 2027-07-31
        EngineInputs plain = NodeHarness.plainTaxpayer();
        FilingFacts filing = new FilingFacts(plain.filing().dueDate(), Optional.of(LocalDate.of(2027, 6, 30)), List.of(),
                Money.ZERO, List.of(), Map.of(), Optional.empty(), Optional.empty());
        TaxYearId taxYear = TaxYearId.of(2026);
        EngineInputs inputs = new EngineInputs(taxYear, plain.regime(),
                TemporalContext.forTaxYear(taxYear, taxYear.startsOn().plusMonths(5)),
                EnteredFacts.none().withHouseReinvestments(
                        List.of(deposited("0", LocalDate.of(2027, 7, 10), "6000000"))),
                plain.assessee(), plain.family(), plain.ledgers(), plain.elections(),
                new CapitalGainsInput(List.of(goldenBucket(SOLD)), Instant.parse("2026-04-15T10:00:00Z"), "run-1"), filing);

        // When
        NodeResult result = NodeHarness.with(pack(2026)).regime(plain.regime()).inputs(inputs).run(new CapitalGainsNode());

        // Then
        TraceLine line = exemptionLine(result, Money.of("8000000"), Money.of("8000000"));
        assertThat(line.reason()).hasValueSatisfying(reason -> assertThat(reason.facts())
                .containsEntry("by", new ReasonFact.DateFact(LocalDate.of(2027, 6, 30))));
    }
}
