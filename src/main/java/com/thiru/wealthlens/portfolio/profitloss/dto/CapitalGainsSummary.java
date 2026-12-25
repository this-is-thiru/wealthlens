package com.thiru.wealthlens.portfolio.profitloss.dto;

import com.thiru.wealthlens.portfolio.trade.dto.SaleValuations;
import com.thiru.wealthlens.portfolio.trade.dto.SaleWithoutFacts;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.modulith.NamedInterface;

/**
 * A user's realised capital gains for one financial year, the read-model {@code portfolio} publishes for the tax side
 * ({@code 07-architecture.md} X1.3; {@code 15-review-findings.md} F5; D-237).
 *
 * <p>A published read-model rather than the entities, because {@code RealisedProfits} is mid-cutover and sums every
 * asset per classification, which hides the rate basis. It carries no brought-forward loss: what an earlier year's
 * loss left after that return's own set-off is a tax figure, kept on the tax side with S2 s.111.
 *
 * @param email whose gains these are
 * @param financialYear the year as {@code portfolio} keys it, such as {@code 2025-2026} ({@code FinancialYear.label()})
 * @param buckets one per asset type, sub-class, STT on each side, acquisition and its date; may be
 *     empty
 * @param asOf when {@code portfolio} computed this, so a computation can pin what it ran against
 * @param portfolioComputationRef {@code portfolio}'s reference for the run that produced it
 * @param valuationsByBucket instrument valuation facts by zero-based bucket index
 * @param salesWithoutFacts the year's sales in no bucket, since a registered fact their tax turns on is missing (W-650a)
 */
@NamedInterface(name = "gains", propagate = false)
public record CapitalGainsSummary(
        String email, String financialYear, List<CapitalGainsBucket> buckets, Instant asOf,
        String portfolioComputationRef, Map<Integer, SaleValuations> valuationsByBucket,
        List<CapitalGainsGift> giftsMade, List<SaleWithoutFacts> salesWithoutFacts) {

    public CapitalGainsSummary {
        if (email == null || email.isBlank() || financialYear == null || buckets == null || asOf == null
                || portfolioComputationRef == null || portfolioComputationRef.isBlank()) {
            throw new IllegalArgumentException("A capital-gains summary needs the user, the financial year, the"
                    + " buckets, when it was computed and the run that computed it");
        }
        buckets = List.copyOf(buckets);
        valuationsByBucket = Map.copyOf(valuationsByBucket);
        giftsMade = giftsMade == null ? List.of() : List.copyOf(giftsMade);
        salesWithoutFacts = List.copyOf(salesWithoutFacts);
        requireOneBucketPerKey(buckets);
    }

    public CapitalGainsSummary(String email, String financialYear, List<CapitalGainsBucket> buckets, Instant asOf,
                               String portfolioComputationRef) {
        this(email, financialYear, buckets, asOf, portfolioComputationRef, Map.of(), List.of(), List.of());
    }

    public CapitalGainsSummary(String email, String financialYear, List<CapitalGainsBucket> buckets, Instant asOf,
                               String portfolioComputationRef, Map<Integer, SaleValuations> valuationsByBucket) {
        this(email, financialYear, buckets, asOf, portfolioComputationRef, valuationsByBucket, List.of(), List.of());
    }

    /** Two buckets of one key would be one amount split, which a reader summing by key would get right only by luck. */
    private static void requireOneBucketPerKey(List<CapitalGainsBucket> buckets) {
        Set<List<Object>> keys = new HashSet<>();
        for (CapitalGainsBucket bucket : buckets) {
            if (!keys.add(List.of(bucket.assetType(), bucket.fundShares(), bucket.bondFacts(), bucket.instrumentKind(),
                    bucket.sttOnAcquisition(), bucket.sttOnTransfer(), bucket.acquisitionVenue(),
                    bucket.transferVenue(), bucket.acquisition(),
                    bucket.acquiredOn(), bucket.acquiredOnBound(), bucket.transferredOn(), bucket.maturesOn(),
                    bucket.saleId(), bucket.disposalCorporateAction()))) {
                throw new IllegalArgumentException("Two capital-gains buckets are "
                        + bucket.assetType() + " " + bucket.fundShares().map(String::valueOf).orElse("without fund shares")
                        + " with the same STT, venues, acquisition, dates, maturity and disposal action; publish one per asset type,"
                        + " fund shares, bond facts, instrument kind, STT, venues, acquisition, dates, maturity and disposal action");
            }
        }
    }
}
