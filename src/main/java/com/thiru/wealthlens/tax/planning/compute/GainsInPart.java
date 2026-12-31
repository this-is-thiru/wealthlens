package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * A year's gains with some buckets left out, or taken in part: what the year would hold had less been sold, worked out from one tried sale
 * rather than by trying each (W-959, W-960).
 */
final class GainsInPart {

    private GainsInPart() {
    }

    /** The year without these buckets; the values each kept bucket has follow it to its new place. */
    static CapitalGainsInput without(CapitalGainsInput year, Set<Integer> leftOut) {
        List<CapitalGainsInput.Bucket> kept = new ArrayList<>();
        Map<Integer, CapitalGainsInput.InstrumentValues> values = new HashMap<>();
        IntStream.range(0, year.buckets().size()).filter(index -> !leftOut.contains(index)).forEach(index -> {
            Optional.ofNullable(year.valuationsByBucket().get(index)).ifPresent(held -> values.put(kept.size(), held));
            kept.add(year.buckets().get(index));
        });
        return new CapitalGainsInput(kept, year.asOf(), year.portfolioComputationRef(), values, year.giftsMade(), year.intradayTrades());
    }

    /** The year with a share of one bucket's units sold: its amounts fall with the units, and the sale's charges are the ones given. */
    static CapitalGainsInput taking(CapitalGainsInput year, int index, BigDecimal share, List<CapitalGainsInput.Charge> saleCharges) {
        List<CapitalGainsInput.Bucket> buckets = new ArrayList<>(year.buckets());
        CapitalGainsInput.Bucket whole = buckets.get(index);
        List<CapitalGainsInput.Charge> charges = Stream.concat(whole.charges().stream()
                .filter(charge -> charge.side() == CapitalGainsInput.ChargeSide.ACQUISITION)
                .map(charge -> new CapitalGainsInput.Charge(charge.side(), charge.code(), partOf(charge.amount(), share))),
                saleCharges.stream()).toList();
        buckets.set(index, new CapitalGainsInput.Bucket(partOf(whole.consideration(), share), partOf(whole.cost(), share), charges,
                whole.facts(), whole.stampDutyValue(), whole.agreement(), whole.improvements(), whole.valuation(), whole.previousOwner(),
                whole.portfolioRuleRef(), whole.taxedOnReceipt()));
        Map<Integer, CapitalGainsInput.InstrumentValues> values = new HashMap<>(year.valuationsByBucket());
        values.computeIfPresent(index, (_, held) -> partOf(held, share));
        return new CapitalGainsInput(buckets, year.asOf(), year.portfolioComputationRef(), values, year.giftsMade(), year.intradayTrades());
    }

    /** The values are the bucket's units', so they fall with them. */
    private static CapitalGainsInput.InstrumentValues partOf(CapitalGainsInput.InstrumentValues held, BigDecimal share) {
        return new CapitalGainsInput.InstrumentValues(held.stockCodes(),
                held.values().stream().map(value -> new CapitalGainsInput.Valuation(value.valuedOn(), partOf(value.fairMarketValue(), share),
                        value.stampDutyValue().map(amount -> partOf(amount, share)), value.exchange(), value.quotedOn())).toList(),
                held.unavailable(), held.nilValues(), held.notListedOn(),
                held.offer().map(offer -> new CapitalGainsInput.OfferForSale(offer.transferredOn(), offer.listedOn(), offer.exchange(),
                        partOf(offer.transferValue(), share))),
                held.choice().map(choice -> new CapitalGainsInput.ShareChoice(choice.acquiredOn(), choice.receivedOn(), choice.valuedOn(),
                        choice.electedValue().map(amount -> partOf(amount, share)))));
    }

    static Money partOf(Money amount, BigDecimal share) {
        return Money.ofExact(amount.amountInRupees().multiply(share));
    }
}
