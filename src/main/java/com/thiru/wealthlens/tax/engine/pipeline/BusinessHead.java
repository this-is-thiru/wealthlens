package com.thiru.wealthlens.tax.engine.pipeline;

import com.thiru.wealthlens.tax.engine.rules.money.Money;

/**
 * The head "Profits and gains of business or profession", its speculation business apart from any other: the Acts deem it
 * distinct and separate, and set its loss off against speculation profit only (2025 s.26(3), s.113; 1961 s.28 Explanation 2,
 * s.73; W-622a).
 *
 * @param speculation the year's intraday share trades, negative for a loss
 * @param otherBusiness the year's futures and options, negative for a loss
 */
public record BusinessHead(Money speculation, Money otherBusiness) implements NodeValue {

    /** A year with no business. */
    public static final BusinessHead NONE = new BusinessHead(Money.ZERO, Money.ZERO);

    public BusinessHead {
        if (speculation == null || otherBusiness == null) {
            throw new IllegalArgumentException("The business head needs both its amounts; pass 0 where there is none");
        }
    }

    /** The head as one amount: a speculation loss lowers no other business's profit, while the other business's loss lowers any. */
    public Money total() {
        boolean lossKeptApart = speculation.isLessThan(Money.ZERO) && otherBusiness.isGreaterThan(Money.ZERO);
        return lossKeptApart ? otherBusiness : speculation.plus(otherBusiness);
    }

    @Override
    public Money asMoney() {
        return total();
    }
}
