package com.thiru.wealthlens.tax.engine.api;

import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;
import java.util.Map;

/**
 * What a salary certificate's figures are checked against in a year's law (W-128c, D-750; {@code DR 06} G5.2), read from the
 * year's pack, never written in code.
 *
 * @param defaultRegime the regime a "No" to "Whether opting out of taxation under section 202(1)?" keeps
 * @param standardDeductionCeilings each regime's standard deduction before the salary limb of its "whichever is less"
 * @param cessRate the health and education cess, as a share of tax and surcharge
 * @param roundingStep the multiple the amount payable is rounded to (S2 s.516; 1961 s.288B): a printed figure within it of its
 *     counterpart differs by rounding (D-755 C5a; W-486)
 */
public record SalaryCertificateLaw(RegimeCode defaultRegime, Map<RegimeCode, Money> standardDeductionCeilings, Rate cessRate,
        Money roundingStep) {

    public SalaryCertificateLaw {
        standardDeductionCeilings = Map.copyOf(standardDeductionCeilings);
    }
}
