package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.trace.Notice;
import com.thiru.wealthlens.tax.engine.trace.Severity;
import java.util.Map;
import java.util.Optional;

/**
 * Whether the value taxed as a capital-gains bucket's seller's income when they received the asset is its cost of
 * acquisition (2025 s.73(1) Table Sl. 17 with s.92(2)(m); 1961 s.49(4) with s.56(2)(vii), (viia), (x); W-453b): where
 * {@code RS-CG-TAXED-ON-RECEIPT}'s row reaches a bucket carrying the amount taxed, its cost is what was paid plus that
 * amount — the stamp-duty value taken into account, for a purchase below it and a gift alike (D-1219 C3a). It is the
 * whole cost of acquisition, so the acquisition charges are not added (C4a), and it governs a previous owner entered
 * with a gift: their cost and date do not stand, and the holding is counted from the day received (C5a).
 *
 * <p>Whether the receipt was taxable — the relation, the thresholds, the year — was settled in the year it was received;
 * the amount entered is the taxpayer's statement of what was taxed then, so none of that is decided here.
 */
final class CapitalGainsTaxedOnReceipt {

    static final RuleSetId RECEIPT = RuleSetIds.RS_CG_TAXED_ON_RECEIPT;

    private CapitalGainsTaxedOnReceipt() {
    }

    /** The row that takes the amount taxed on receipt into the cost; empty where none was entered or no row reaches. */
    static Optional<RuleRow> rowOf(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        return bucket.taxedOnReceipt().flatMap(taxed -> ctx.optionalRuleOf(RECEIPT, new ItemFacts(Map.of(), Map.of(),
                Map.of())));
    }

    /** The cost of acquisition the row takes: what was paid plus the amount taxed on receipt (D-1219 C3a). */
    static Money costOf(CapitalGainsInput.Bucket bucket) {
        return bucket.cost().plus(bucket.taxedOnReceipt().orElseThrow());
    }

    /**
     * The notice for an amount taxed on receipt that no row lets into the cost, so the sale is computed as if it were not
     * entered (D-1219 C6a); none otherwise.
     */
    static Optional<Notice> noticeOf(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        if (bucket.taxedOnReceipt().isEmpty() || rowOf(ctx, bucket).isPresent()) {
            return Optional.empty();
        }
        return Optional.of(Notice.of(Severity.ATTENTION, "The " + bucket.taxedOnReceipt().get() + " entered as taxed as"
                + " your income when you received this property is not taken: no provision lets it into the cost of"
                + " acquisition for this year, so the sale is computed without it."));
    }
}
