package com.thiru.wealthlens.tax.engine.rules.relief;

import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import java.util.Set;

/**
 * The relief a rule version grants, whether the Act limits it to the tax at slab rates, and any
 * special-rate rules whose tax it excludes.
 *
 * <p>The limit is stated, never assumed: S2 s.156(3) caps the s.156(2) rebates at "income-tax payable
 * as per the rates provided in section 202(1)", while s.156(1) / 1961 s.87A has no such cap and
 * instead excludes only the tax on listed-equity long-term capital gains (2025 s.198(7) / 1961
 * s.112A(6); D-074, D-075, W-089e).
 *
 * @param shape how the relief is computed
 * @param limitedToSlabRateTax whether the relief may not exceed the tax at slab rates
 * @param excludedSpecialRates special-rate rules whose tax is excluded from the relief's base
 */
public record RuleRelief(ReliefShape shape, boolean limitedToSlabRateTax, Set<RuleId> excludedSpecialRates) {

    public RuleRelief {
        if (shape == null) {
            throw new IllegalArgumentException("A rule relief needs a shape");
        }
        if (excludedSpecialRates == null) {
            throw new IllegalArgumentException("Excluded special rates may not be null");
        }
        if (limitedToSlabRateTax && !excludedSpecialRates.isEmpty()) {
            throw new IllegalArgumentException(
                    "A relief limited to slab-rate tax already excludes every special rate");
        }
        excludedSpecialRates = Set.copyOf(excludedSpecialRates);
    }

    public RuleRelief(ReliefShape shape, boolean limitedToSlabRateTax) {
        this(shape, limitedToSlabRateTax, Set.of());
    }
}
