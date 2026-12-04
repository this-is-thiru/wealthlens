package com.thiru.wealthlens.taxengine.rules.definition;

import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxengine.rules.money.Rate;

/**
 * When a land or building sale's stamp duty value is deemed its full value of consideration (2025 s.78(1); 1961
 * s.50C(1); W-088g6): where the consideration is less than that value and the value exceeds the tolerance's share of the
 * consideration (2025 s.78(1)(b); 1961 s.50C(1) third proviso). The share is the year's, so a tolerance the law moves is
 * a new version of the row, not code.
 *
 * @param tolerance the share of the consideration the stamp duty value may reach and the consideration still stand, as
 *     the Act states it
 */
public record DeemedConsideration(Rate tolerance) implements RuleDefinition {

    public DeemedConsideration {
        if (tolerance == null || tolerance.compareTo(Rate.percent("100")) < 0) {
            throw new IllegalArgumentException("A deemed consideration needs a tolerance of one hundred per cent or more,"
                    + " but was " + tolerance);
        }
    }

    /**
     * The full value of the consideration: the stamp duty value where it exceeds the tolerance's share of the
     * consideration — "does not exceed", so equal leaves the consideration — and the consideration otherwise.
     */
    public Money fullValue(Money consideration, Money stampDutyValue) {
        return stampDutyValue.isGreaterThan(tolerance.of(consideration)) ? stampDutyValue : consideration;
    }
}
