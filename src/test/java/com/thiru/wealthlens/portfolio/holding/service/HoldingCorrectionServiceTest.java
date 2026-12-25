package com.thiru.wealthlens.portfolio.holding.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrected;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrectionDraft;
import com.thiru.wealthlens.portfolio.holding.repository.HoldingCorrectionRepository;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

/**
 * The event {@code record} publishes (W-540d4): the financial years whose gain or sales differ before and after, so a tax draft
 * computed from the old figures is marked, and nothing when the replay changed no year.
 */
@ExtendWith(MockitoExtension.class)
class HoldingCorrectionServiceTest {

    private static final String EMAIL = "owner@example.com";

    @Mock
    private HoldingCorrectionRepository holdingCorrectionRepository;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    private HoldingCorrectionService service() {
        return new HoldingCorrectionService(holdingCorrectionRepository, applicationEventPublisher);
    }

    private static HoldingCorrectionDraft draft(Map<String, Double> before, Map<String, Double> after, String... changedSaleYears) {
        return new HoldingCorrectionDraft("holder-1", "INFY", BrokerName.ZERODHA, LocalDate.of(2025, 4, 1),
                10.0, 12.0, before, after, Set.of(changedSaleYears));
    }

    @Test
    void record_whenOneYearsGainChanged_publishesTheEventNamingOnlyThatYear() {
        // Given -- 2024-2025 unchanged, 2025-2026 from −2,880 to +120
        // When
        service().record(EMAIL, draft(
                Map.of("2024-2025", 500.0, "2025-2026", -2880.0),
                Map.of("2024-2025", 500.0, "2025-2026", 120.0)));

        // Then
        ArgumentCaptor<HoldingCorrected> event = ArgumentCaptor.forClass(HoldingCorrected.class);
        verify(applicationEventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().email()).isEqualTo(EMAIL);
        assertThat(event.getValue().accountHolderId()).isEqualTo("holder-1");
        assertThat(event.getValue().financialYears()).containsExactly("2025-2026");
    }

    @Test
    void record_whenAYearIsEmptied_publishesIt() {
        // Given -- 2025-2026 held 120, now holds nothing: a year emptied counts
        service().record(EMAIL, draft(Map.of("2025-2026", 120.0), Map.of()));

        ArgumentCaptor<HoldingCorrected> event = ArgumentCaptor.forClass(HoldingCorrected.class);
        verify(applicationEventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().financialYears()).containsExactly("2025-2026");
    }

    @Test
    void record_whenASaleChangedAndItsYearsGainDidNot_publishesThatYear() {
        // Given -- only the days held changed
        service().record(EMAIL, draft(
                Map.of("2024-2025", 500.0, "2025-2026", 120.0),
                Map.of("2024-2025", 500.0, "2025-2026", 120.0), "2025-2026"));

        ArgumentCaptor<HoldingCorrected> event = ArgumentCaptor.forClass(HoldingCorrected.class);
        verify(applicationEventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().financialYears()).containsExactly("2025-2026");
    }

    @Test
    void record_whenNoSaleAndNoYearsGainChanged_publishesNothing() {
        // Given -- the maps are equal and no sale changed
        service().record(EMAIL, draft(
                Map.of("2024-2025", 500.0, "2025-2026", 120.0),
                Map.of("2024-2025", 500.0, "2025-2026", 120.0)));

        verify(applicationEventPublisher, never()).publishEvent(any());
    }
}
