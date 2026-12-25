package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The regimes a year offers are its pack's (W-395a), so a draft's election can be checked against them. The shipped timeline holds two
 * regime files, {@code law/regimes/FIRST_SCHEDULE_RATES.json} and {@code NEW_TAX_REGIME.json}, both for TY 2026-27.
 */
class TaxLawRegimesTest {

    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(TaxYearId.of(2026))));

    @Test
    void regimes_whenTheYearShips_areThePacksCodesSorted() {
        assertThat(LAW.regimes(TaxYearId.of(2026)))
                .containsExactly(new RegimeCode("FIRST_SCHEDULE_RATES"), new RegimeCode("NEW_TAX_REGIME"));
    }
}
