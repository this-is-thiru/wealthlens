package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.rules.catalogue.CompiledClaim;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A claim's plain name and summary are the section's, filled with the year's figures — its own placeholders and the section's
 * (W-489c C1). Before the fix the section's text reached the answer with its {@code {{RULE-ID.field}}} unfilled.
 */
class ClaimPlaybookTest {

    private static final TaxYearId YEAR = TaxYearId.of(2026);

    @Test
    void of_whenTheSectionsSummaryNamesAPlaceholder_fillsItFromTheClaimsFigures() {
        // Given — a compiled claim whose section's summary names a placeholder the claim's own texts do not
        RulePack pack = new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(YEAR))).pack(YEAR);
        CompiledClaim shipped = pack.claims().getFirst();
        CompiledClaim rounding = new CompiledClaim(shipped.entry(), "Rounding off the amount payable",
                "The amount is rounded to the nearest multiple of {{RATE-ROUND-PAYABLE.toNearest}}.",
                Map.of("RATE-ROUND-PAYABLE.toNearest", Money.of("10")));

        // When
        ClaimPlaybook playbook = ClaimPlaybook.of(rounding, pack);

        // Then — the section's text, filled
        assertThat(playbook.plainName()).isEqualTo("Rounding off the amount payable");
        assertThat(playbook.summary()).isEqualTo("The amount is rounded to the nearest multiple of ₹10.");
    }

    /**
     * W-766. The default regime is worked out without house rent allowance, investments, health cover and donations, and with the
     * employer's pension contribution and the relief for arrears: 1961 s.115BAC(2)(i), 2025 s.202(2)(a). Interest on the loan
     * for one's own home is left out by both; only the 2025 Act leaves the share from before the house was finished (D-156).
     */
    @ParameterizedTest
    @CsvSource({
        "2026, SAL-HOUSE-RENT-ALLOWANCE, FIRST_SCHEDULE_RATES",
        "2026, DED-SCHEDULE-XV, FIRST_SCHEDULE_RATES",
        "2026, DED-HEALTH-FAMILY, FIRST_SCHEDULE_RATES",
        "2026, DED-DONATION-UNREPORTED, FIRST_SCHEDULE_RATES",
        "2026, DED-NPS-EMPLOYER-OTHER, FIRST_SCHEDULE_RATES|NEW_TAX_REGIME",
        "2026, REL-ARREARS-SALARY, FIRST_SCHEDULE_RATES|NEW_TAX_REGIME",
        "2026, HP-OWN-RESIDENCE-INTEREST-CAP, FIRST_SCHEDULE_RATES|NEW_TAX_REGIME in part",
        "2025, HP-OWN-RESIDENCE-INTEREST-CAP, FIRST_SCHEDULE_RATES"})
    void of_whenAClaimIsOfTheYear_namesTheRegimesItMayBeMadeIn(int year, String rule, String expected) {
        // Given
        TaxYearId taxYear = TaxYearId.of(year);
        TaxLaw law = new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(taxYear)));

        // When
        ClaimPlaybook claim = law.claimPlaybooks(taxYear).stream().filter(playbook -> playbook.rule().equals(rule)).findFirst().orElseThrow();

        // Then
        assertThat(claim.regimes()).extracting(regime -> regime.regime() + (regime.inPart() ? " in part" : ""))
                .containsExactly(expected.split("\\|"));
    }
}
