package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * One stored computation of a profile, enough to find it and take its report by receipt before the profile is erased
 * (W-123b C1a; D-477 C1a).
 *
 * @param receipt what its report is fetched by
 * @param taxYear the tax year computed
 * @param draftLabel the label of the draft it read
 * @param revision the draft revision it read
 * @param regime the regime computed
 * @param bill the tax, surcharge and cess before anything already paid (W-744)
 * @param finalAmount what is left to pay: above nil payable, below nil refundable (W-744)
 * @param computedAt when it was computed, in UTC; empty for one stored before W-123b, which recorded no time
 */
public record ComputationListing(String receipt, String taxYear, String draftLabel, int revision, String regime,
        Money bill, Money finalAmount, Optional<LocalDateTime> computedAt) {
}
