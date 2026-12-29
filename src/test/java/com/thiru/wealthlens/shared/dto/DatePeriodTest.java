package com.thiru.wealthlens.shared.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DatePeriodTest {

    private static final LocalDate APRIL_1 = LocalDate.of(2025, 4, 1);
    private static final LocalDate JUNE_30 = LocalDate.of(2025, 6, 30);

    @Test
    void of_whenNeitherBoundIsGiven_isEmpty() {
        assertThat(DatePeriod.of(null, null)).isEmpty();
    }

    @Test
    void of_whenOneBoundIsMissing_isRefused() {
        assertThatThrownBy(() -> DatePeriod.of(APRIL_1, null)).isInstanceOf(BadRequestException.class).hasMessageContaining("both from and to");
        assertThatThrownBy(() -> DatePeriod.of(null, JUNE_30)).isInstanceOf(BadRequestException.class).hasMessageContaining("both from and to");
    }

    @Test
    void of_whenTheRangeRunsBackwards_isRefusedNamingBothDates() {
        assertThatThrownBy(() -> DatePeriod.of(JUNE_30, APRIL_1)).isInstanceOf(BadRequestException.class)
                .hasMessage("Date range starts after it ends: 2025-06-30 is after 2025-04-01");
    }

    @Test
    void of_whenTheDaysAreNoPeriod_givesTheReasonAndTheParameter() {
        // When / Then
        assertThat(RefusalFacts.of(() -> DatePeriod.of(APRIL_1, null))).isEqualTo(facts(FilterRefusal.Reason.DAY_MISSING, "to"));
        assertThat(RefusalFacts.of(() -> DatePeriod.of(null, JUNE_30))).isEqualTo(facts(FilterRefusal.Reason.DAY_MISSING, "from"));
        assertThat(RefusalFacts.of(() -> DatePeriod.of(JUNE_30, APRIL_1))).isEqualTo(facts(FilterRefusal.Reason.DAYS_REVERSED, "to"));
    }

    private static FilterRefusal facts(FilterRefusal.Reason reason, String field) {
        return new FilterRefusal(reason, Optional.of(field), List.of());
    }

    @Test
    void contains_whenADateIsOnEitherBound_isTrueAndADayOutsideOrNoDateIsNot() {
        // Given
        DatePeriod quarter = DatePeriod.of(APRIL_1, JUNE_30).orElseThrow();

        // Then
        assertThat(quarter.contains(APRIL_1)).isTrue();
        assertThat(quarter.contains(JUNE_30)).isTrue();
        assertThat(quarter.contains(APRIL_1.minusDays(1))).isFalse();
        assertThat(quarter.contains(JUNE_30.plusDays(1))).isFalse();
        assertThat(quarter.contains(null)).isFalse();
    }
}
