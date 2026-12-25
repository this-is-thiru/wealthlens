package com.thiru.wealthlens.tax.engine.node;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.DateBound;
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
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * S.O. 5054(E) clause (b)(ix) for TY 2026-27 (W-582, D-1491): a gifted, inherited, partitioned or merged equity share
 * sold long-term on a recognised exchange with STT keeps {@code LONG_TERM_LISTED_EQUITY} when the previous owner's
 * route is {@code ON_EXCHANGE} or {@code ALLOTMENT}, and is refused otherwise (with a notice when {@code UNSTATED}).
 */
class PreviousOwnerNotifiedTransferTest {

    private static final CapitalGainsPart LONG_TERM_LISTED_EQUITY = new CapitalGainsPart("LONG_TERM_LISTED_EQUITY");
    private static final SideVenue NSE_DELIVERY = new SideVenue(Optional.of("NSE"), Optional.of("DELIVERY"));

    private static RulePack pack(int year) {
        TaxYearId taxYear = TaxYearId.of(year);
        return new ClasspathRulePackProvider("rulepacks", Set.of(taxYear),
                new JsonPackAssembler(LockedInstruments.of(taxYear))).load(taxYear);
    }

    private static NodeResult evaluate(int year, CapitalGainsInput.Bucket bucket) {
        RulePack pack = pack(year);
        TaxYearId taxYear = pack.taxYear();
        EngineInputs plain = NodeHarness.plainTaxpayer();
        EngineInputs inputs = new EngineInputs(taxYear, plain.regime(),
                TemporalContext.forTaxYear(taxYear, taxYear.startsOn().plusMonths(5)), plain.entered(),
                plain.assessee(), plain.family(), plain.ledgers(), plain.elections(),
                new CapitalGainsInput(List.of(bucket), Instant.parse(year + "-08-11T00:00:00Z"), "w582-test"),
                plain.filing());
        return NodeHarness.with(pack).regime(plain.regime()).inputs(inputs).run(new CapitalGainsNode());
    }

    private static CapitalGainsInput.Bucket equityBucket(String sttOnAcquisition, String acquisitionMode,
                                                         Optional<String> corporateAction, LocalDate acquiredOn,
                                                         LocalDate transferredOn, String previousOwnerAcquisition) {
        BucketFacts facts = new BucketFacts("EQUITY", sttOnAcquisition, "PAID", acquisitionMode, corporateAction,
                acquiredOn, transferredOn, SideVenue.UNRECORDED, NSE_DELIVERY, Map.of(), Optional.empty(),
                Optional.empty(), DateBound.EXACT, previousOwnerAcquisition);
        return new CapitalGainsInput.Bucket(Money.of("200000"), Money.of("100000"), List.of(), facts,
                Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty());
    }

    @Test
    void evaluate_whenGiftedShareHasOnExchangePreviousOwner_placesInLongTermListedEquity() {
        // Given — test 1: INFY GIFT, previous owner ON_EXCHANGE, acquired 2019-06-03, sold 2026-08-10 on NSE with STT
        CapitalGainsInput.Bucket bucket = equityBucket("UNKNOWN", "GIFT", Optional.empty(),
                LocalDate.of(2019, 6, 3), LocalDate.of(2026, 8, 10), "ON_EXCHANGE");

        // When
        NodeResult result = evaluate(2026, bucket);

        // Then
        CapitalGainsHead head = (CapitalGainsHead) result.value();
        assertThat(head.part(LONG_TERM_LISTED_EQUITY)).isEqualTo(Money.of("100000"));
    }

    @Test
    void evaluate_whenGiftedShareHasUnstatedPreviousOwner_refusesNamingPreviousOwnerAcquisition() {
        // Given — test 2: same gift with UNSTATED previous owner
        CapitalGainsInput.Bucket bucket = equityBucket("UNKNOWN", "GIFT", Optional.empty(),
                LocalDate.of(2019, 6, 3), LocalDate.of(2026, 8, 10), "UNSTATED");

        // When / Then
        assertThatThrownBy(() -> evaluate(2026, bucket))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("previousOwnerAcquisition");
    }

    @Test
    void evaluate_whenGiftedShareHasOffMarketPreviousOwner_refusesIt() {
        // Given — test 3: same gift with OFF_MARKET previous owner
        CapitalGainsInput.Bucket bucket = equityBucket("UNKNOWN", "GIFT", Optional.empty(),
                LocalDate.of(2019, 6, 3), LocalDate.of(2026, 8, 10), "OFF_MARKET");

        // When / Then
        assertThatThrownBy(() -> evaluate(2026, bucket))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("RS-CG-PART");
    }

    @Test
    void evaluate_whenMergerLotHasOnExchangePreviousOwner_placesInLongTermListedEquity() {
        // Given — test 4: merger lot whose source was an NSE purchase with STT paid
        CapitalGainsInput.Bucket bucket = equityBucket("UNKNOWN", "CORPORATE_ACTION", Optional.of("MERGER"),
                LocalDate.of(2019, 6, 3), LocalDate.of(2026, 8, 10), "ON_EXCHANGE");

        // When
        NodeResult result = evaluate(2026, bucket);

        // Then
        CapitalGainsHead head = (CapitalGainsHead) result.value();
        assertThat(head.part(LONG_TERM_LISTED_EQUITY)).isEqualTo(Money.of("100000"));
    }

    @Test
    void evaluate_whenGiftedShareWithOnExchangePreviousOwnerIsSoldInTy2025_refusesAsBefore() {
        // Given — test 5: TY 2025-26 stays refused
        CapitalGainsInput.Bucket bucket = equityBucket("UNKNOWN", "GIFT", Optional.empty(),
                LocalDate.of(2019, 6, 3), LocalDate.of(2025, 8, 10), "ON_EXCHANGE");

        // When / Then
        assertThatThrownBy(() -> evaluate(2025, bucket))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("RS-CG-PART");
    }

    @Test
    void evaluate_whenPurchaseHasSttPaidOnBothSides_placesInLongTermListedEquityUnchanged() {
        // Given — test 6: STT paid both sides → CG-PART-LONG-LISTED, unchanged
        CapitalGainsInput.Bucket bucket = equityBucket("PAID", "PURCHASE", Optional.empty(),
                LocalDate.of(2019, 6, 3), LocalDate.of(2026, 8, 10), "UNSTATED");

        // When
        NodeResult result = evaluate(2026, bucket);

        // Then
        CapitalGainsHead head = (CapitalGainsHead) result.value();
        assertThat(head.part(LONG_TERM_LISTED_EQUITY)).isEqualTo(Money.of("100000"));
    }

    @Test
    void evaluate_whenWillShareHasAllotmentPreviousOwner_placesInLongTermListedEquity() {
        // Given — test 9: WILL with ALLOTMENT
        CapitalGainsInput.Bucket bucket = equityBucket("UNKNOWN", "WILL", Optional.empty(),
                LocalDate.of(2019, 6, 3), LocalDate.of(2026, 8, 10), "ALLOTMENT");

        // When
        NodeResult result = evaluate(2026, bucket);

        // Then
        CapitalGainsHead head = (CapitalGainsHead) result.value();
        assertThat(head.part(LONG_TERM_LISTED_EQUITY)).isEqualTo(Money.of("100000"));
    }

    @Test
    void evaluate_whenMergerLotHasAllotmentOrUnstatedPreviousOwner_placesOrRefuses() {
        // Given — test 10: merger from BONUS (ALLOTMENT) qualifies; merger from buy with no breakup (UNSTATED) refuses
        CapitalGainsInput.Bucket fromBonus = equityBucket("UNKNOWN", "CORPORATE_ACTION", Optional.of("MERGER"),
                LocalDate.of(2019, 6, 3), LocalDate.of(2026, 8, 10), "ALLOTMENT");
        CapitalGainsInput.Bucket fromUnstated = equityBucket("UNKNOWN", "CORPORATE_ACTION", Optional.of("MERGER"),
                LocalDate.of(2019, 6, 3), LocalDate.of(2026, 8, 10), "UNSTATED");

        // When
        NodeResult bonusResult = evaluate(2026, fromBonus);

        // Then
        CapitalGainsHead head = (CapitalGainsHead) bonusResult.value();
        assertThat(head.part(LONG_TERM_LISTED_EQUITY)).isEqualTo(Money.of("100000"));
        assertThatThrownBy(() -> evaluate(2026, fromUnstated))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("previousOwnerAcquisition");
    }
}
