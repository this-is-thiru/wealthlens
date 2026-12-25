package com.thiru.wealthlens.portfolio.charges.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.repository.ChargeScheduleRepository;
import com.thiru.wealthlens.testsupport.LogCapture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Says so at startup when the engine has nothing to price with.
 *
 * <p>This is the one deployment mistake that is silent by construction. {@code POST /api/v1/admin/charges/seed}
 * is a deliberate act since ADR-27, so a fresh database holds no rate cards until somebody asks, and every trade
 * before then resolves {@code NO_SCHEDULE}: nothing errors, nothing fails, the charge is simply zero.
 */
@ExtendWith(MockitoExtension.class)
class ChargeReadinessAuditorTest {

    @Mock
    private ChargeScheduleRepository chargeScheduleRepository;

    @Test
    void audit_whenNoRateCardExists_warnsNamingTheSeedAndWhatItWillCost() {
        // Given
        when(chargeScheduleRepository.count()).thenReturn(0L);

        try (LogCapture logs = LogCapture.on(ChargeReadinessAuditor.class)) {
            // When
            new ChargeReadinessAuditor(chargeScheduleRepository).audit();

            // Then
            assertThat(logs.warnings()).anyMatch(m -> m.contains("POST /api/v1/admin/charges/seed") && m.contains("NO_SCHEDULE"));
        }
    }

    @Test
    void audit_whenRateCardsArePresent_confirmsReadinessWithoutWarning() {
        // Given
        when(chargeScheduleRepository.count()).thenReturn(11L);

        try (LogCapture logs = LogCapture.on(ChargeReadinessAuditor.class)) {
            // When
            new ChargeReadinessAuditor(chargeScheduleRepository).audit();

            // Then
            assertThat(logs.warnings()).isEmpty();
            assertThat(logs.messages()).anyMatch(m -> m.contains("Charges engine ready: 11 rate card(s)"));
        }
    }
}
