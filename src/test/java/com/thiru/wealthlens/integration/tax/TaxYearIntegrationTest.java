package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.tax.engine.api.TaxYearChoices;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;

/**
 * What a front end is told of each tax year (W-706). The kinds of return are those the forms' rows list: the 1961 Act's for 2025-26
 * (s.139(1), (4), (5), s.142(1)(i), s.148) and the 2025 Act's for 2026-27 (s.263(1), s.268(1)(a), s.280).
 */
class TaxYearIntegrationTest extends AbstractIntegrationTest {

    @Test
    void taxYears_whenAsked_listsEachYearsRegimesAndKindsOfReturn() {
        // When
        List<TaxYearChoices> years = client.get().uri("/api/v1/me/tax/tax-years")
                .header("Authorization", "Bearer " + generateToken("tax-years@example.com")).exchange().expectStatus().isEqualTo(200)
                .expectBody(new ParameterizedTypeReference<List<TaxYearChoices>>() { }).returnResult().getResponseBody();

        // Then
        assertThat(years).extracting(TaxYearChoices::taxYearStart).containsExactly(2025, 2026);
        assertThat(years).extracting(TaxYearChoices::label).containsExactly("2025-26", "2026-27");
        assertThat(years).allSatisfy(year -> {
            assertThat(year.regimes()).extracting(TaxYearChoices.OfferedRegime::code).containsExactly("FIRST_SCHEDULE_RATES", "NEW_TAX_REGIME");
            assertThat(year.regimes()).filteredOn(TaxYearChoices.OfferedRegime::standard)
                    .extracting(TaxYearChoices.OfferedRegime::code).containsExactly("NEW_TAX_REGIME");
        });
        assertThat(years.getFirst().returnKinds()).containsExactly("S139_1", "S139_4", "S139_5", "S142_1_I", "S148");
        assertThat(years.getLast().returnKinds()).containsExactly("S263_1", "S268_1_A", "S280");
    }
}
