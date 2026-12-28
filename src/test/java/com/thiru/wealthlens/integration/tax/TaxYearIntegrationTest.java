package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.tax.engine.api.FilingDates;
import com.thiru.wealthlens.tax.engine.api.PayChoices;
import com.thiru.wealthlens.tax.engine.api.TaxYearChoices;
import java.time.LocalDate;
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
        // The Table to s.139(1) Explanation 2 (1961) and s.263(1)(c) (2025), as the Finance Act, 2026 left them; the last days are 31 December
        // and 31 March after the tax year (W-761)
        assertThat(years.getFirst().filing()).isEqualTo(new FilingDates(List.of(
                new FilingDates.DueDay(LocalDate.of(2026, 10, 31), List.of("BUSINESS_OR_PROFESSION", "ACCOUNTS_AUDIT_REQUIRED")),
                new FilingDates.DueDay(LocalDate.of(2026, 8, 31), List.of("BUSINESS_OR_PROFESSION")),
                new FilingDates.DueDay(LocalDate.of(2026, 7, 31), List.of())),
                List.of(new FilingDates.LastDay("S139_4", "AFTER_THE_DUE_DATE", LocalDate.of(2026, 12, 31)),
                        new FilingDates.LastDay("S139_5", "IN_PLACE_OF_ANOTHER", LocalDate.of(2027, 3, 31)))));
        assertThat(years.getLast().filing().dueDays()).extracting(FilingDates.DueDay::dueOn)
                .containsExactly(LocalDate.of(2027, 10, 31), LocalDate.of(2027, 8, 31), LocalDate.of(2027, 7, 31));
        assertThat(years.getLast().filing().lastDays()).containsExactly(
                new FilingDates.LastDay("S263_4", "AFTER_THE_DUE_DATE", LocalDate.of(2027, 12, 31)),
                new FilingDates.LastDay("S263_5", "IN_PLACE_OF_ANOTHER", LocalDate.of(2028, 3, 31)));
        assertThat(years.getFirst().returnKinds()).containsExactly("S139_1", "S139_4", "S139_5", "S142_1_I", "S148");
        assertThat(years.getLast().returnKinds()).containsExactly("S263_1", "S268_1_A", "S280");
    }

    @Test
    void payChoices_whenAsked_listsWhatMayMoveInThatYear() {
        // When
        PayChoices choices = client.get().uri("/api/v1/me/tax/tax-years/2026/pay-choices")
                .header("Authorization", "Bearer " + generateToken("tax-years@example.com")).exchange().expectStatus().isEqualTo(200)
                .expectBody(PayChoices.class).returnResult().getResponseBody();

        // Then
        assertThat(choices.pay()).contains(new PayChoices.Choice("BASIC", "Basic salary"));
        assertThat(choices.funds()).extracting(PayChoices.Choice::code).containsExactly("APPROVED_SUPERANNUATION_FUND", "NOTIFIED_PENSION_SCHEME");
        assertThat(choices.contributions()).extracting(PayChoices.Choice::code).contains("EMPLOYEE_NPS");
    }

    @Test
    void payChoices_whenTheYearIsHeldForGainsOnly_refuses() {
        client.get().uri("/api/v1/me/tax/tax-years/2024/pay-choices")
                .header("Authorization", "Bearer " + generateToken("tax-years@example.com")).exchange().expectStatus().isEqualTo(400);
    }
}
