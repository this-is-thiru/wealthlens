package com.thiru.wealthlens.tax.engine.rules.definition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The particulars that may lower a salary deduction, as the shipped packs state them (W-454b2, D-1225): TY 2025-26 under
 * 1961 s.192(2A) and the (2B) proviso, the relief among them; TY 2026-27 under 2025 s.392(4)(b), only the house-property
 * loss and the tax deducted and collected.
 */
class LoweringParticularsTest {

    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks",
            Set.of(TaxYearId.of(2025), TaxYearId.of(2026))));

    @Test
    void particularsLoweringSalaryDeduction_whenTy2025_26_includesTheArrearsRelief() {
        // When / Then
        assertThat(LAW.particularsLoweringSalaryDeduction(TaxYearId.of(2025))).containsExactlyInAnyOrder(
                FurnishedParticular.HOUSE_PROPERTY_LOSS, FurnishedParticular.TAX_DEDUCTED, FurnishedParticular.TAX_COLLECTED,
                FurnishedParticular.SALARY_ARREARS_RELIEF);
    }

    @Test
    void particularsLoweringSalaryDeduction_whenTy2026_27_namesOnlyTheLossAndTheCredits() {
        // When / Then
        assertThat(LAW.particularsLoweringSalaryDeduction(TaxYearId.of(2026))).containsExactlyInAnyOrder(
                FurnishedParticular.HOUSE_PROPERTY_LOSS, FurnishedParticular.TAX_DEDUCTED, FurnishedParticular.TAX_COLLECTED);
    }

    @Test
    void new_whenNothingIsListed_refuses() {
        // When / Then
        assertThatThrownBy(() -> new LoweringParticulars(Set.of()))
                .hasMessage("The particulars that may lower a salary deduction list at least one");
    }
}
