package com.thiru.wealthlens.tax.planning.compute;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Charge;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.ChargeSide;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.InstrumentValues;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class GainsInPartTest {

    private static final LocalDate VALUED = LocalDate.of(2018, 1, 31);

    private static CapitalGainsInput.Bucket bucket(String consideration) {
        CapitalGainsInput.BucketFacts facts = new CapitalGainsInput.BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(),
                LocalDate.of(2017, 6, 1), LocalDate.of(2026, 12, 31), new CapitalGainsInput.SideVenue(Optional.of("NSE"), Optional.empty()),
                new CapitalGainsInput.SideVenue(Optional.of("NSE"), Optional.empty()), Map.of(), Optional.empty(), Optional.empty(),
                CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        return new CapitalGainsInput.Bucket(Money.of(consideration), Money.of("400"),
                List.of(new Charge(ChargeSide.ACQUISITION, "STAMP_DUTY", Money.of("8")), new Charge(ChargeSide.TRANSFER, "DP", Money.of("13"))),
                facts, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static CapitalGainsInput year() {
        InstrumentValues valued = new InstrumentValues(List.of("SECOND"),
                List.of(new CapitalGainsInput.Valuation(VALUED, Money.of("600"), Optional.empty())), Map.of(), List.of(), List.of(),
                Optional.of(new CapitalGainsInput.OfferForSale(VALUED, VALUED, "NSE", Money.of("200"))),
                Optional.of(new CapitalGainsInput.ShareChoice(VALUED, Optional.empty(), Optional.empty(), Optional.of(Money.of("100")))));
        return new CapitalGainsInput(List.of(bucket("1000"), bucket("2000")), Instant.EPOCH, "ref", Map.of(1, valued), List.of());
    }

    @Test
    void without_whenAnEarlierBucketIsLeftOut_movesTheValuesWithTheirBucket() {
        // When
        CapitalGainsInput kept = GainsInPart.without(year(), Set.of(0));

        // Then
        assertThat(kept.buckets()).containsExactly(year().buckets().get(1));
        assertThat(kept.valuationsByBucket()).containsOnlyKeys(0);
        assertThat(kept.valuationsByBucket().get(0).stockCodes()).containsExactly("SECOND");
    }

    @Test
    void taking_whenAQuarterIsSold_quartersEveryAmountButTheSalesOwnCharges() {
        // When
        CapitalGainsInput part = GainsInPart.taking(year(), 1, new BigDecimal("0.25"),
                List.of(new Charge(ChargeSide.TRANSFER, "DP", Money.of("13"))));

        // Then — 2,000, 400 and 8 by four; the depository's 13 is as given; the values 600, 200 and 100 by four
        CapitalGainsInput.Bucket bucket = part.buckets().get(1);
        assertThat(bucket.consideration()).isEqualTo(Money.of("500"));
        assertThat(bucket.cost()).isEqualTo(Money.of("100"));
        assertThat(bucket.charges()).containsExactly(new Charge(ChargeSide.ACQUISITION, "STAMP_DUTY", Money.of("2")),
                new Charge(ChargeSide.TRANSFER, "DP", Money.of("13")));
        InstrumentValues values = part.valuationsByBucket().get(1);
        assertThat(values.values().getFirst().fairMarketValue()).isEqualTo(Money.of("150"));
        assertThat(values.offer().orElseThrow().transferValue()).isEqualTo(Money.of("50"));
        assertThat(values.choice().orElseThrow().electedValue()).contains(Money.of("25"));
        assertThat(part.buckets().getFirst()).isEqualTo(year().buckets().getFirst());
    }
}
