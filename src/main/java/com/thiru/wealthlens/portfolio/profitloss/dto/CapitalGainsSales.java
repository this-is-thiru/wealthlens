package com.thiru.wealthlens.portfolio.profitloss.dto;

import java.util.List;
import org.springframework.modulith.NamedInterface;

/**
 * A year's disposals one by one, each a bucket of its own, for showing them; a tax is computed from the summary that groups them
 * (W-762).
 *
 * @param summary the year with one bucket per sale and purchase
 * @param sold what each of its buckets sold, in the same order
 */
@NamedInterface(name = "gains", propagate = false)
public record CapitalGainsSales(CapitalGainsSummary summary, List<SoldStock> sold) {

    public CapitalGainsSales {
        sold = List.copyOf(sold);
        if (sold.size() != summary.buckets().size()) {
            throw new IllegalArgumentException("Each bucket names what it sold, but " + summary.buckets().size() + " buckets came with "
                    + sold.size() + " names");
        }
    }
}
