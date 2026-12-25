package com.thiru.wealthlens.tax.engine.rules.definition;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;

/**
 * The tax a fund deducts from a taxable payout: a share of it, once the year's payouts together reach an amount (2025
 * s.392(7); 1961 s.192A; W-460). A definition because it is no part of the person's own tax: it says what the payer should
 * have deducted.
 *
 * @param percent the share deducted
 * @param fromAggregate the year's aggregate at which a deduction starts; exactly this is deducted from
 */
public record PayoutDeduction(Rate percent, Money fromAggregate) implements RuleDefinition {

    public PayoutDeduction {
        if (percent == null || fromAggregate == null || fromAggregate.isLessThan(Money.ZERO)) {
            throw new IllegalArgumentException("A payout deduction needs its share and the aggregate it starts at, not negative");
        }
    }

    /** What is deducted from a year's payouts of {@code aggregate}. */
    public Money on(Money aggregate) {
        return aggregate.isLessThan(fromAggregate) ? Money.ZERO : percent.of(aggregate);
    }
}
