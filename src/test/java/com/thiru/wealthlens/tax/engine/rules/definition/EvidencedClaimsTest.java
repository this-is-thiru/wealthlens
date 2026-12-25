package com.thiru.wealthlens.tax.engine.rules.definition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The claims an employer may require evidence for, as the shipped packs state them (W-454d): the four rows of 1962
 * r.26C(2)'s Table for TY 2025-26 and of 2026 r.205(2)'s for TY 2026-27 (sources/2026-11-15-evidence-of-claims.md E2, E5).
 */
class EvidencedClaimsTest {

    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks",
            Set.of(TaxYearId.of(2025), TaxYearId.of(2026))));

    @Test
    void claimsEvidencedForSalaryDeduction_whenTy2025_26_namesR26cTablesFourRows() {
        // When / Then
        assertThat(LAW.claimsEvidencedForSalaryDeduction(TaxYearId.of(2025))).containsExactlyInAnyOrder(
                EvidencedClaim.HOUSE_RENT_ALLOWANCE, EvidencedClaim.LEAVE_TRAVEL, EvidencedClaim.HOUSE_PROPERTY_INTEREST,
                EvidencedClaim.CHAPTER_VIII);
    }

    @Test
    void claimsEvidencedForSalaryDeduction_whenTy2026_27_namesR205TablesFourRows() {
        // When / Then
        assertThat(LAW.claimsEvidencedForSalaryDeduction(TaxYearId.of(2026))).containsExactlyInAnyOrder(
                EvidencedClaim.HOUSE_RENT_ALLOWANCE, EvidencedClaim.LEAVE_TRAVEL, EvidencedClaim.HOUSE_PROPERTY_INTEREST,
                EvidencedClaim.CHAPTER_VIII);
    }

    @Test
    void new_whenNothingIsListed_refuses() {
        // When / Then
        assertThatThrownBy(() -> new EvidencedClaims(Set.of()))
                .hasMessage("The claims an employer may require evidence for list at least one");
    }
}
