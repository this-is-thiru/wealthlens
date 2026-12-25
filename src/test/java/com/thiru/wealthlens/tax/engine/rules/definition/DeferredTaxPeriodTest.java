package com.thiru.wealthlens.tax.engine.rules.definition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * An eligible start-up's share-tax deferral as the shipped packs state it (W-462): TY 2025-26 by 1961 s.156(2)(i) — forty-eight
 * months from the end of the assessment year, which ends twelve months after the tax year, so sixty from the tax year's end —
 * and TY 2026-27 by 2025 s.289(3)(a), sixty months from the tax year's end; fourteen days to pay in both
 * (sources/2026-12-05-salary-tds-remainder.md rows 11, 15).
 */
class DeferredTaxPeriodTest {

    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks",
            Set.of(TaxYearId.of(2025), TaxYearId.of(2026))));

    @Test
    void startUpDeferralPeriod_whenTy2025_26_isFortyEightMonthsAfterTheAssessmentYearAndFourteenDays() {
        // When
        DeferredTaxPeriod period = LAW.startUpDeferralPeriod(TaxYearId.of(2025));

        // Then — 31-3-2026 + 60 months + 14 days = 14-4-2031 (AY 2026-27 ends 31-3-2027, + 48 months = 31-3-2031)
        assertThat(period).isEqualTo(new DeferredTaxPeriod(60, 14));
        assertThat(TaxYearId.of(2025).endsOn().plusMonths(period.monthsAfterTaxYearEnd()).plusDays(period.daysToPay()))
                .hasToString("2031-04-14");
    }

    @Test
    void startUpDeferralPeriod_whenTy2026_27_isSixtyMonthsAfterTheTaxYearAndFourteenDays() {
        // When / Then
        assertThat(LAW.startUpDeferralPeriod(TaxYearId.of(2026))).isEqualTo(new DeferredTaxPeriod(60, 14));
    }

    @Test
    void new_whenTheMonthsAreNil_refuses() {
        // When / Then
        assertThatThrownBy(() -> new DeferredTaxPeriod(0, 14))
                .hasMessage("A deferral names a positive number of months and days to pay of nil or more, not 0 and 14");
    }
}
