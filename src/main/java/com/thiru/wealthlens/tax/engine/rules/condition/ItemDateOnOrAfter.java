package com.thiru.wealthlens.tax.engine.rules.condition;

import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;

/**
 * One dated fact of the item falls on or after another of its dated facts — how a row says an asset was held until a date the
 * record carries, such as a sovereign gold bond redeemed at its maturity (FA 2026 s.43; 2025 s.70(1)(x); W-437b, D-1086).
 *
 * <p>Inclusive, as "till maturity" is: a redemption on the maturity date is at maturity. Both facts are the item's, so the
 * row names no date of its own; {@link ItemDateBefore} is the comparison with a date the law names.
 *
 * @param fact the item's dated fact that must not be earlier, such as when it was transferred
 * @param other the item's dated fact it is compared with, such as when it matures
 */
public record ItemDateOnOrAfter(ItemFactId fact, ItemFactId other) implements Condition {

    public ItemDateOnOrAfter {
        if (fact == null || other == null) {
            throw new IllegalArgumentException("ItemDateOnOrAfter needs two dated facts");
        }
    }

    @Override
    public boolean holds(ConditionContext ctx) {
        return !ctx.item().date(fact).isBefore(ctx.item().date(other));
    }

    @Override
    public String describe() {
        return fact + " is on or after " + other;
    }
}
