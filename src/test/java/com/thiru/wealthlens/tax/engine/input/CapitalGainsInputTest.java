package com.thiru.wealthlens.tax.engine.input;

import static com.thiru.wealthlens.tax.engine.input.InputRefusals.refusal;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** What {@link CapitalGainsInput} refuses, one bad field at a time; each message is the record's own (W-240b). */
class CapitalGainsInputTest {

    private static final LocalDate BOUGHT = LocalDate.of(2024, 4, 1);
    private static final LocalDate SOLD = LocalDate.of(2026, 6, 1);
    private static final CapitalGainsInput.SideVenue VENUE = CapitalGainsInput.SideVenue.UNRECORDED;
    private static final CapitalGainsInput.BucketFacts FACTS = new CapitalGainsInput.BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(), BOUGHT, SOLD, VENUE, VENUE, Map.of(), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED");
    private static final Money CONSIDERATION = Money.of("1000");
    private static final Instant AS_OF = Instant.parse("2026-11-08T00:00:00Z");

    @Test
    void construct_whenEveryFieldIsValid_isAccepted() {
        // When
        CapitalGainsInput valid = new CapitalGainsInput(List.of(new CapitalGainsInput.Bucket(CONSIDERATION, Money.ZERO, List.of(), FACTS, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty())), AS_OF, "portfolio-1");

        // Then
        assertThat(valid.buckets()).hasSize(1);
    }

    @Test
    void bucketFacts_whenDisposalActionChanges_changesCanonicalInput() {
        // Given
        var buyback = new CapitalGainsInput.BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(),
                BOUGHT, SOLD, VENUE, VENUE, Map.of(), Optional.empty(), Optional.of("BUYBACK"), CapitalGainsInput.DateBound.EXACT, "UNSTATED");

        // When / Then
        assertThat(InputsFingerprint.canonicalFormOf(buyback)).isNotEqualTo(InputsFingerprint.canonicalFormOf(FACTS));
        assertThatThrownBy(() -> new CapitalGainsInput.BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(),
                BOUGHT, SOLD, VENUE, VENUE, Map.of(), Optional.empty(), null, CapitalGainsInput.DateBound.EXACT, "UNSTATED")).isInstanceOf(IllegalArgumentException.class);
    }

    static Stream<Arguments> improvementRefusals() {
        return Stream.of(
                refusal("improvement date null", () -> new CapitalGainsInput.Improvement(null, Money.of("100")),
                        "An improvement needs the date it was made and its cost"),
                refusal("improvement cost null", () -> new CapitalGainsInput.Improvement(BOUGHT, null),
                        "An improvement needs the date it was made and its cost"),
                refusal("improvement cost nil", () -> new CapitalGainsInput.Improvement(BOUGHT, Money.ZERO),
                        "The improvement made on " + BOUGHT + " needs a cost above nil"));
    }

    static Stream<Arguments> valuationRefusals() {
        String needs = "A valuation needs the date it is for and a fair market value";
        String above = "needs a fair market value above nil and a stamp-duty value above nil where one is given";
        return Stream.of(
                refusal("valuation date null", () -> new CapitalGainsInput.Valuation(null, Money.of("100"),
                        Optional.empty()), needs),
                refusal("valuation value null", () -> new CapitalGainsInput.Valuation(BOUGHT, null, Optional.empty()),
                        needs),
                refusal("valuation stamp-duty value null", () -> new CapitalGainsInput.Valuation(BOUGHT, Money.of("100"),
                        null), needs),
                refusal("valuation value nil", () -> new CapitalGainsInput.Valuation(BOUGHT, Money.ZERO,
                        Optional.empty()), above),
                refusal("valuation stamp-duty value nil", () -> new CapitalGainsInput.Valuation(BOUGHT, Money.of("100"),
                        Optional.of(Money.ZERO)), above));
    }

    static Stream<Arguments> previousOwnerRefusals() {
        String needs = "A previous owner needs the date they acquired the asset, its cost or value, their charges and their"
                + " improvements";
        String oneOf = "A previous owner carries their cost or, where it cannot be ascertained, the fair market value";
        Optional<Money> hundred = Optional.of(Money.of("100"));
        CapitalGainsInput.Charge onSale = new CapitalGainsInput.Charge(CapitalGainsInput.ChargeSide.TRANSFER, "BROKERAGE",
                Money.of("100"));
        return Stream.of(
                refusal("previous owner date null", () -> new CapitalGainsInput.PreviousOwner(null, hundred,
                        Optional.empty(), List.of(), List.of()), needs),
                refusal("previous owner charges null", () -> new CapitalGainsInput.PreviousOwner(BOUGHT, hundred,
                        Optional.empty(), null, List.of()), needs),
                refusal("previous owner value null", () -> new CapitalGainsInput.PreviousOwner(BOUGHT, hundred, null,
                        List.of(), List.of()), needs),
                refusal("previous owner cost and value both", () -> new CapitalGainsInput.PreviousOwner(BOUGHT, hundred,
                        hundred, List.of(), List.of()), oneOf),
                refusal("previous owner neither cost nor value", () -> new CapitalGainsInput.PreviousOwner(BOUGHT,
                        Optional.empty(), Optional.empty(), List.of(), List.of()), oneOf),
                refusal("previous owner cost nil", () -> new CapitalGainsInput.PreviousOwner(BOUGHT,
                        Optional.of(Money.ZERO), Optional.empty(), List.of(), List.of()),
                        "The previous owner's cost or value needs to be above nil"),
                refusal("previous owner value nil", () -> new CapitalGainsInput.PreviousOwner(BOUGHT, Optional.empty(),
                        Optional.of(Money.ZERO), List.of(), List.of()), "The previous owner's cost or value needs to be above nil"),
                refusal("previous owner charge on the sale", () -> new CapitalGainsInput.PreviousOwner(BOUGHT, hundred,
                        Optional.empty(), List.of(onSale), List.of()), "on the acquisition side only"));
    }

    static Stream<Arguments> agreementRefusals() {
        String needs = "An agreement needs its date, its stamp duty value and its payments";
        String payment = "A payment needs its date, its amount and its mode";
        return Stream.of(
                refusal("agreement date null", () -> new CapitalGainsInput.Agreement(null, Money.of("100"), List.of()),
                        needs),
                refusal("agreement value null", () -> new CapitalGainsInput.Agreement(BOUGHT, null, List.of()), needs),
                refusal("agreement payments null", () -> new CapitalGainsInput.Agreement(BOUGHT, Money.of("100"), null),
                        needs),
                refusal("agreement value nil", () -> new CapitalGainsInput.Agreement(BOUGHT, Money.ZERO, List.of()),
                        "The agreement of " + BOUGHT + " needs a stamp duty value above nil"),
                refusal("payment date null", () -> new CapitalGainsInput.Payment(null, Money.of("100"), "UPI"), payment),
                refusal("payment mode blank", () -> new CapitalGainsInput.Payment(BOUGHT, Money.of("100"), " "), payment),
                refusal("payment amount nil", () -> new CapitalGainsInput.Payment(BOUGHT, Money.ZERO, "UPI"),
                        "The payment of " + BOUGHT + " needs an amount above nil"));
    }

    static Stream<Arguments> refusals() {
        String bucket = "A capital-gains bucket must carry its consideration, its cost and its charges";
        String charge = "A charge needs its side, code and amount";
        String bucketFacts = "A bucket's facts need its asset kind, STT evidence on both sides";
        CapitalGainsInput.ChargeSide side = CapitalGainsInput.ChargeSide.TRANSFER;
        return Stream.of(
                refusal("bucket consideration null", () -> new CapitalGainsInput.Bucket(null, Money.ZERO, List.of(), FACTS, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()),
                        bucket),
                refusal("bucket cost null", () -> new CapitalGainsInput.Bucket(CONSIDERATION, null, List.of(), FACTS, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()),
                        bucket),
                refusal("bucket charges null", () -> new CapitalGainsInput.Bucket(CONSIDERATION, Money.ZERO, null, FACTS, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()),
                        bucket),
                refusal("bucket improvements null", () -> new CapitalGainsInput.Bucket(CONSIDERATION, Money.ZERO, List.of(), FACTS, Optional.empty(), Optional.empty(), null, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()),
                        "Bucket.improvements may not be null; pass an empty list for none"),
                refusal("bucket portfolioRuleRef null", () -> new CapitalGainsInput.Bucket(CONSIDERATION, Money.ZERO, List.of(), FACTS, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), null, Optional.empty()),
                        "Bucket.portfolioRuleRef may not be null"),
                refusal("bucket taxedOnReceipt null", () -> new CapitalGainsInput.Bucket(CONSIDERATION, Money.ZERO, List.of(), FACTS, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), null), "Bucket.taxedOnReceipt and Bucket.portfolioRuleRef may not be null"),
                refusal("bucket taxedOnReceipt nil", () -> new CapitalGainsInput.Bucket(CONSIDERATION, Money.ZERO, List.of(), FACTS, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(Money.ZERO)), "The amount taxed on receipt must be above nil"),
                refusal("charge side null", () -> new CapitalGainsInput.Charge(null, "STT", Money.ZERO),
                        charge),
                refusal("charge code null", () -> new CapitalGainsInput.Charge(side, null, Money.ZERO),
                        charge),
                refusal("charge code blank", () -> new CapitalGainsInput.Charge(side, " ", Money.ZERO),
                        charge),
                refusal("charge amount null", () -> new CapitalGainsInput.Charge(side, "STT", null),
                        charge),
                refusal("charge amount negative", () -> new CapitalGainsInput.Charge(side, "STT", Money.of("-1")),
                        "The charge STT on the TRANSFER is negative"),
                refusal("facts assetKind null", () -> new CapitalGainsInput.BucketFacts(null, "PAID", "PAID", "PURCHASE", Optional.empty(), BOUGHT, SOLD, VENUE, VENUE, Map.of(), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED"),
                        bucketFacts),
                refusal("facts assetKind blank", () -> new CapitalGainsInput.BucketFacts(" ", "PAID", "PAID", "PURCHASE", Optional.empty(), BOUGHT, SOLD, VENUE, VENUE, Map.of(), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED"),
                        bucketFacts),
                refusal("facts sttOnAcquisition null", () -> new CapitalGainsInput.BucketFacts("EQUITY", null, "PAID", "PURCHASE", Optional.empty(), BOUGHT, SOLD, VENUE, VENUE, Map.of(), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED"),
                        bucketFacts),
                refusal("facts sttOnTransfer null", () -> new CapitalGainsInput.BucketFacts("EQUITY", "PAID", null, "PURCHASE", Optional.empty(), BOUGHT, SOLD, VENUE, VENUE, Map.of(), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED"),
                        bucketFacts),
                refusal("facts acquisitionMode null", () -> new CapitalGainsInput.BucketFacts("EQUITY", "PAID", "PAID", null, Optional.empty(), BOUGHT, SOLD, VENUE, VENUE, Map.of(), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED"),
                        bucketFacts),
                refusal("facts corporateAction null", () -> new CapitalGainsInput.BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", null, BOUGHT, SOLD, VENUE, VENUE, Map.of(), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED"),
                        bucketFacts),
                refusal("facts acquiredOn null", () -> new CapitalGainsInput.BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(), null, SOLD, VENUE, VENUE, Map.of(), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED"),
                        bucketFacts),
                refusal("facts transferredOn null", () -> new CapitalGainsInput.BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(), BOUGHT, null, VENUE, VENUE, Map.of(), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED"),
                        bucketFacts),
                refusal("facts acquisitionVenue null", () -> new CapitalGainsInput.BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(), BOUGHT, SOLD, null, VENUE, Map.of(), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED"),
                        bucketFacts),
                refusal("facts transferVenue null", () -> new CapitalGainsInput.BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(), BOUGHT, SOLD, VENUE, null, Map.of(), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED"),
                        bucketFacts),
                refusal("venue exchange null", () -> new CapitalGainsInput.SideVenue(null, Optional.empty()),
                        "A side venue needs its exchange and segment"),
                refusal("venue segment null", () -> new CapitalGainsInput.SideVenue(Optional.empty(), null),
                        "A side venue needs its exchange and segment"),
                refusal("buckets null", () -> new CapitalGainsInput(null, AS_OF, "portfolio-1"),
                        "CapitalGainsInput buckets may not be null"),
                refusal("computation reference null", () -> new CapitalGainsInput(List.of(), AS_OF, null),
                        "CapitalGainsInput must carry the portfolio's computation reference"),
                refusal("computation reference blank", () -> new CapitalGainsInput(List.of(), AS_OF, " "),
                        "CapitalGainsInput must carry the portfolio's computation reference"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource({"refusals", "improvementRefusals", "valuationRefusals", "agreementRefusals", "previousOwnerRefusals"})
    void construct_whenOneFieldIsBad_isRefusedNamingIt(String badField, ThrowingCallable construct, String message) {
        // When / Then
        assertThatThrownBy(construct).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(message);
    }
}
