package com.thiru.wealthlens.tax.engine.node;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.SideVenue;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.HouseReinvestmentChargeBack;
import com.thiru.wealthlens.tax.engine.input.HouseReinvestmentChargeBack.DepositUse;
import com.thiru.wealthlens.tax.engine.input.HouseReinvestmentChargeBack.Event;
import com.thiru.wealthlens.tax.engine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleIds;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.test.LockedInstruments;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import com.thiru.wealthlens.tax.engine.trace.StepKind;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * An earlier year's house-reinvestment exemption charged back (2025 s.86(6), (7); 1961 s.54F(2), (3); W-088i3). Every
 * window is worked by hand from the Acts' periods — two years after the transfer for another house bought, three for one
 * built, three after the new house for its transfer — counted in calendar months, ends included, never from a run.
 */
class ReinvestmentChargeBackTest {

    private static final CapitalGainsPart LONG_TERM_LISTED_EQUITY = new CapitalGainsPart("LONG_TERM_LISTED_EQUITY");

    private static final Money NOT_CHARGED = Money.of("1000000");

    private static final LocalDate TRANSFER = LocalDate.of(2024, 9, 1);

    private static final LocalDate NEW_HOUSE = LocalDate.of(2024, 10, 1);

    private static RulePack pack(int year) {
        TaxYearId taxYear = TaxYearId.of(year);
        return new ClasspathRulePackProvider("rulepacks", Set.of(taxYear),
                new JsonPackAssembler(LockedInstruments.of(taxYear))).load(taxYear);
    }

    /** An equity gain of 10,00,000 exempted for the transfer of {@code transfer}, STT paid on both sides. */
    private static HouseReinvestmentChargeBack chargeBack(LocalDate transfer, LocalDate newHouse, Event event,
            LocalDate eventOn) {
        return new HouseReinvestmentChargeBack(transfer, Optional.of(newHouse), event, eventOn, NOT_CHARGED, "EQUITY", "PAID", "PAID",
                "PURCHASE", Optional.empty());
    }

    private static HouseReinvestmentChargeBack chargeBack(Event event, LocalDate eventOn) {
        return chargeBack(TRANSFER, NEW_HOUSE, event, eventOn);
    }

    /** The head in {@code year}, with this year's {@code buckets} and the entered {@code chargeBacks}. */
    private static NodeResult result(int year, List<HouseReinvestmentChargeBack> chargeBacks,
            List<CapitalGainsInput.Bucket> buckets) {
        TaxYearId taxYear = TaxYearId.of(year);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        EnteredFacts entered = EnteredFacts.none().withHouseReinvestmentChargeBacks(chargeBacks);
        EngineInputs inputs = new EngineInputs(taxYear, plain.regime(),
                TemporalContext.forTaxYear(taxYear, taxYear.startsOn().plusMonths(5)), entered, plain.assessee(),
                plain.family(), plain.ledgers(), plain.elections(),
                new CapitalGainsInput(buckets, Instant.parse("2026-04-15T10:00:00Z"), "run-1"), plain.filing());
        return NodeHarness.with(pack(year)).regime(plain.regime()).inputs(inputs).run(new CapitalGainsNode());
    }

    private static NodeResult result(HouseReinvestmentChargeBack chargeBack) {
        return result(2026, List.of(chargeBack), List.of());
    }

    private static Money listedPart(NodeResult result) {
        return ((CapitalGainsHead) result.value()).part(LONG_TERM_LISTED_EQUITY);
    }

    private static TraceLine chargeBackLine(NodeResult result) {
        List<TraceLine> lines = result.trace().stream()
                .filter(line -> line.rule().equals(RuleIds.CG_CHARGEBACK_RESIDENTIAL_HOUSE))
                .toList();
        assertThat(lines).hasSize(1);
        return lines.get(0);
    }

    private static Reason window(boolean charged, LocalDate on, LocalDate from, LocalDate to) {
        return new Reason(charged ? ReasonCodes.CG_REINVESTMENT_CHARGED_BACK : ReasonCodes.CG_REINVESTMENT_NOT_CHARGED_BACK,
                Map.of("on", new ReasonFact.DateFact(on), "from", new ReasonFact.DateFact(from),
                        "to", new ReasonFact.DateFact(to)));
    }

    @Test
    void evaluate_whenAnotherHouseIsBoughtWithinTwoYears_chargesTheExemptGainAsListedLongTerm() {
        // Given — transfer 2024-09-01, another house bought 2026-08-01: the window runs to 2026-09-01
        LocalDate bought = LocalDate.of(2026, 8, 1);

        // When
        NodeResult result = result(chargeBack(Event.OTHER_HOUSE_PURCHASED, bought));

        // Then — s.86(6): the 10,00,000 an earlier year left uncharged is this year's long-term gain, in the part
        // the original equity's facts choose
        TraceLine line = chargeBackLine(result);
        assertThat(line.kind()).isEqualTo(StepKind.INCOME);
        assertThat(line.in()).isEqualTo(new MoneyValue(NOT_CHARGED));
        assertThat(line.out()).isEqualTo(new MoneyValue(NOT_CHARGED));
        assertThat(line.reason()).contains(window(true, bought, TRANSFER, LocalDate.of(2026, 9, 1)));
        assertThat(listedPart(result)).isEqualTo(NOT_CHARGED);
    }

    @ParameterizedTest(name = "{0} on {1}: charged {2}")
    @CsvSource({
        "OTHER_HOUSE_PURCHASED, 2026-09-01, true",
        "OTHER_HOUSE_PURCHASED, 2026-09-02, false",
        "OTHER_HOUSE_CONSTRUCTED, 2027-01-15, true",
        "OTHER_HOUSE_PURCHASED, 2027-01-15, false",
        "NEW_HOUSE_TRANSFERRED, 2027-03-31, true"
    })
    void evaluate_whenTheEventFallsAgainstItsOwnPeriod_chargesOnlyWithinIt(Event event, LocalDate on, boolean charged) {
        // Given — transfer 2024-09-01, new house 2024-10-01: a purchase is charged to 2026-09-01, a construction to
        // 2027-09-01, the new house's transfer to 2027-10-01, each end included
        // When
        NodeResult result = result(chargeBack(event, on));

        // Then
        assertThat(chargeBackLine(result).out()).isEqualTo(new MoneyValue(charged ? NOT_CHARGED : Money.ZERO));
        assertThat(listedPart(result)).isEqualTo(charged ? NOT_CHARGED : Money.ZERO);
    }

    @Test
    void evaluate_whenTheNewHouseIsTransferredAfterItsOwnPeriod_countsFromTheNewHouseNotTheTransfer() {
        // Given — the new house bought 2024-03-15, six months before the transfer of 2024-09-01, and sold 2027-03-20:
        // three years from the new house end on 2027-03-15, though three from the transfer would run to 2027-09-01
        LocalDate bought = LocalDate.of(2024, 3, 15);
        LocalDate sold = LocalDate.of(2027, 3, 20);

        // When
        NodeResult result = result(chargeBack(TRANSFER, bought, Event.NEW_HOUSE_TRANSFERRED, sold));

        // Then — s.86(7): outside its period, so the exemption stands
        TraceLine line = chargeBackLine(result);
        assertThat(line.out()).isEqualTo(new MoneyValue(Money.ZERO));
        assertThat(line.reason()).contains(window(false, sold, bought, LocalDate.of(2027, 3, 15)));
        assertThat(line.limitedBy()).hasValueSatisfying(reason -> assertThat(reason).contains("stands"));
        assertThat(listedPart(result)).isEqualTo(Money.ZERO);
    }

    @Test
    void evaluate_whenThisYearAlsoHasAListedGain_addsTheChargeBackToThatPart() {
        // Given — a listed equity gain of 2,00,000 this year (12,00,000 for 10,00,000, sold on NSE) and a charge-back
        BucketFacts facts = new BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(),
                LocalDate.of(2024, 5, 1), LocalDate.of(2026, 9, 1), SideVenue.UNRECORDED,
                new SideVenue(Optional.of("NSE"), Optional.empty()), Map.of(), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        CapitalGainsInput.Bucket bucket = new CapitalGainsInput.Bucket(Money.of("1200000"), Money.of("1000000"),
                List.of(), facts, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());

        // When
        NodeResult result = result(2026, List.of(chargeBack(Event.OTHER_HOUSE_PURCHASED, LocalDate.of(2026, 8, 1))),
                List.of(bucket));

        // Then — 2,00,000 + 10,00,000
        assertThat(listedPart(result)).isEqualTo(Money.of("1200000"));
    }

    @Test
    void evaluate_whenTaxYear2025_chargesUnderTheNineteenSixtyOneAct() {
        // Given — transfer 2023-06-01, another house bought 2025-05-01: within two years (to 2025-06-01)
        HouseReinvestmentChargeBack entry = chargeBack(LocalDate.of(2023, 6, 1), LocalDate.of(2023, 7, 1),
                Event.OTHER_HOUSE_PURCHASED, LocalDate.of(2025, 5, 1));

        // When
        NodeResult result = result(2025, List.of(entry), List.of());

        // Then — 1961 s.54F(2)
        assertThat(listedPart(result)).isEqualTo(NOT_CHARGED);
    }

    @Test
    void evaluate_whenTheEventIsOutsideThisTaxYear_isRefused() {
        // Given — 2026-02-01 is in TY 2025-26, not 2026-27
        HouseReinvestmentChargeBack entry = chargeBack(Event.OTHER_HOUSE_PURCHASED, LocalDate.of(2026, 2, 1));

        // When / Then
        assertThatThrownBy(() -> result(entry))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is outside 2026-27");
    }

    @Test
    void evaluate_whenTheTransferIsInThisTaxYear_isRefused() {
        // Given — a transfer of 2026-05-01 and its new house sold 2026-12-01, both in TY 2026-27
        HouseReinvestmentChargeBack entry = chargeBack(LocalDate.of(2026, 5, 1), LocalDate.of(2026, 4, 10),
                Event.NEW_HOUSE_TRANSFERRED, LocalDate.of(2026, 12, 1));

        // When / Then
        assertThatThrownBy(() -> result(entry))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("the exemption's bar");
    }

    @Test
    void evaluate_whenLandOrBuilding_chargesUnderLongTermOther() {
        // Given — W-088i4: a land sale exempted in an earlier year is charged back under LONG_TERM_OTHER
        HouseReinvestmentChargeBack entry = new HouseReinvestmentChargeBack(TRANSFER, Optional.of(NEW_HOUSE),
                Event.OTHER_HOUSE_PURCHASED, LocalDate.of(2026, 8, 1), NOT_CHARGED, "LAND_OR_BUILDING", "NOT_APPLICABLE",
                "NOT_APPLICABLE", "PURCHASE", Optional.empty());

        // When
        NodeResult result = result(entry);

        // Then
        assertThat(((CapitalGainsHead) result.value()).part(new CapitalGainsPart("LONG_TERM_OTHER")))
                .isEqualTo(NOT_CHARGED);
    }

    @Test
    void evaluate_whenNoRowServesTheOriginalAsset_isRefused() {
        // Given — an asset kind no row of RS-CG-CHARGEBACK serves
        HouseReinvestmentChargeBack entry = new HouseReinvestmentChargeBack(TRANSFER, Optional.of(NEW_HOUSE),
                Event.OTHER_HOUSE_PURCHASED, LocalDate.of(2026, 8, 1), NOT_CHARGED, "GOLD_BOND", "NOT_APPLICABLE",
                "NOT_APPLICABLE", "PURCHASE", Optional.empty());

        // When / Then
        assertThatThrownBy(() -> result(entry))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("No row of RS-CG-CHARGEBACK");
    }

    /** 80,00,000 gained on 1,20,00,000 on 2023-09-01 and 60,00,000 deposited, so 40,00,000 not charged; {@code used} spent. */
    private static HouseReinvestmentChargeBack depositEnded(LocalDate eventOn, String used) {
        return new HouseReinvestmentChargeBack(LocalDate.of(2023, 9, 1), Optional.empty(), Event.DEPOSIT_PERIOD_ENDED,
                eventOn, Money.of("4000000"), "EQUITY", "PAID", "PAID", "PURCHASE",
                Optional.of(new DepositUse(Money.of("8000000"), Money.of("12000000"), Money.of(used))));
    }

    @ParameterizedTest(name = "{0} used of the 60,00,000 deposited: {1} charged")
    @CsvSource({"4500000, 1000000", "0, 4000000", "6000000, 0", "13000000, 0"})
    void evaluate_whenADepositsPeriodEnds_chargesTheUnusedShare(String used, String charged) {
        // When — s.86(4): 40,00,000 − 80,00,000 × used / 1,20,00,000: 45,00,000 leaves 30,00,000 uncharged (W-088i2)
        NodeResult result = result(depositEnded(LocalDate.of(2026, 9, 1), used));

        // Then
        assertThat(chargeBackLine(result).out()).isEqualTo(new MoneyValue(Money.of(charged)));
        assertThat(listedPart(result)).isEqualTo(Money.of(charged));
        assertThat(chargeBackLine(result).reason()).contains(new Reason(Money.of(charged).isGreaterThan(Money.ZERO)
                ? ReasonCodes.CG_REINVESTMENT_DEPOSIT_UNUSED : ReasonCodes.CG_REINVESTMENT_DEPOSIT_USED, Map.of(
                        "used", new ReasonFact.MoneyFact(Money.of(used)), "to", new ReasonFact.DateFact(LocalDate.of(2026, 9, 1)))));
    }

    @Test
    void evaluate_whenADepositsPeriodEndsInTaxYear2025_chargesUnderTheNineteenSixtyOneAct() {
        // Given — sold 2022-06-01, so three years expire 2025-06-01; 30,00,000 of the 60,00,000 deposited used
        HouseReinvestmentChargeBack entry = new HouseReinvestmentChargeBack(LocalDate.of(2022, 6, 1), Optional.empty(),
                Event.DEPOSIT_PERIOD_ENDED, LocalDate.of(2025, 6, 1), Money.of("4000000"), "EQUITY", "PAID", "PAID",
                "PURCHASE", Optional.of(new DepositUse(Money.of("8000000"), Money.of("12000000"), Money.of("3000000"))));

        // When
        NodeResult result = result(2025, List.of(entry), List.of());

        // Then — 1961 s.54F(4) proviso: 80,00,000 × 30,00,000 / 1,20,00,000 = 20,00,000 kept, 20,00,000 charged
        assertThat(listedPart(result)).isEqualTo(Money.of("2000000"));
    }

    @Test
    void evaluate_whenADepositIsEnteredOnAnotherDay_isRefusedNamingTheDayItsPeriodEnds() {
        // When / Then
        assertThatThrownBy(() -> result(depositEnded(LocalDate.of(2026, 8, 1), "4500000")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ends on 2026-09-01");
    }
}
