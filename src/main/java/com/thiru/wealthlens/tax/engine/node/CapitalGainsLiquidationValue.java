package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import java.util.Map;
import java.util.Optional;

/**
 * Whether the fair market value on the date of a liquidation's distribution is a capital-gains bucket's cost of
 * acquisition (2025 s.90(9)(c) with s.68(2); 1961 s.55(2)(b)(iii) with s.46(2); W-453c): where
 * {@code RS-CG-LIQUIDATION-VALUE}'s row reaches the bucket's acquisition mode and the bucket carries a valuation dated
 * the day it was received — the date of distribution — that value is its cost (D-1220 C3a). It is the whole cost of
 * acquisition, so the acquisition charges are not added (C6a), and it governs the company entered as previous owner:
 * their cost and date do not stand, and the holding is counted from the distribution (C5a).
 *
 * <p>Whether the seller was assessed on the distribution was settled in the year it was made; a valuation entered for that
 * day is the taxpayer's statement that they were, so none of that is decided here. Which mode is reached is the row's.
 */
final class CapitalGainsLiquidationValue {

    static final RuleSetId DISTRIBUTION = RuleSetIds.RS_CG_LIQUIDATION_VALUE;

    private static final ItemFactId ACQUISITION = new ItemFactId("capitalgains.acquisition");

    private CapitalGainsLiquidationValue() {
    }

    /** The row that takes the value on the date of distribution as the cost; empty where none was entered or no row reaches. */
    static Optional<RuleRow> rowOf(NodeContext ctx, CapitalGainsInput.Bucket bucket) {
        return bucket.valuation().filter(valuation -> valuation.valuedOn().equals(bucket.facts().acquiredOn()))
                .flatMap(valuation -> ctx.optionalRuleOf(DISTRIBUTION, new ItemFacts(Map.of(ACQUISITION,
                        bucket.facts().acquisitionMode()), Map.of(), Map.of())));
    }

    /** The cost of acquisition the row takes: the fair market value on the date of distribution. */
    static Money costOf(CapitalGainsInput.Bucket bucket) {
        return bucket.valuation().orElseThrow().fairMarketValue();
    }
}
