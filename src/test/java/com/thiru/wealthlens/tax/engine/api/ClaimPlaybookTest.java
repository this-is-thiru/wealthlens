package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.rules.catalogue.CompiledClaim;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * A claim's plain name and summary are the section's, filled with the year's figures — its own placeholders and the section's
 * (W-489c C1). Before the fix the section's text reached the answer with its {@code {{RULE-ID.field}}} unfilled.
 */
class ClaimPlaybookTest {

    private static final TaxYearId YEAR = TaxYearId.of(2026);

    @Test
    void of_whenTheSectionsSummaryNamesAPlaceholder_fillsItFromTheClaimsFigures() {
        // Given — a compiled claim whose section's summary names a placeholder the claim's own texts do not
        CompiledClaim shipped = new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(YEAR))).pack(YEAR).claims().getFirst();
        CompiledClaim rounding = new CompiledClaim(shipped.entry(), "Rounding off the amount payable",
                "The amount is rounded to the nearest multiple of {{RATE-ROUND-PAYABLE.toNearest}}.",
                Map.of("RATE-ROUND-PAYABLE.toNearest", Money.of("10")));

        // When
        ClaimPlaybook playbook = ClaimPlaybook.of(rounding);

        // Then — the section's text, filled
        assertThat(playbook.plainName()).isEqualTo("Rounding off the amount payable");
        assertThat(playbook.summary()).isEqualTo("The amount is rounded to the nearest multiple of ₹10.");
    }
}
