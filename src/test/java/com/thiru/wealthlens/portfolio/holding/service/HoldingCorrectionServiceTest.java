package com.thiru.wealthlens.portfolio.holding.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrected;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrectionDraft;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrectionFilter;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrectionResponse;
import com.thiru.wealthlens.portfolio.holding.entity.HoldingCorrectionEntity;
import com.thiru.wealthlens.portfolio.holding.repository.HoldingCorrectionRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentLabel;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.DatePeriod;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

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

    @Mock
    private InstrumentService instrumentService;

    private HoldingCorrectionService service() {
        return new HoldingCorrectionService(holdingCorrectionRepository, applicationEventPublisher, instrumentService,
                Clock.fixed(Instant.parse("2026-12-30T06:30:00Z"), ZoneId.of("Asia/Kolkata")));
    }

    private static HoldingCorrectionDraft draft(Map<String, Double> before, Map<String, Double> after, String... changedSaleYears) {
        return new HoldingCorrectionDraft("holder-1", "INFY", BrokerName.ZERODHA, LocalDate.of(2025, 4, 1),
                10.0, 12.0, before, after, Set.of(changedSaleYears));
    }

    /** 30 December in India starts at 18:30 UTC on the 29th, five and a half hours before UTC's own 30th. */
    @Test
    void page_whenDaysAreGiven_asksForThoseDaysInTheBusinessZone() {
        // Given
        Pageable first = PageRequest.of(0, 50);
        LocalDate day = LocalDate.of(2026, 12, 30);
        when(holdingCorrectionRepository.pageForEmail(EMAIL, null, null, null, LocalDateTime.of(2026, 12, 29, 18, 30),
                LocalDateTime.of(2026, 12, 30, 18, 30), first)).thenReturn(new PageImpl<>(List.of(correctionOf("INFY"), correctionOf("GONE"))));
        when(instrumentService.labelsOf(Set.of("INFY", "GONE"))).thenReturn(Map.of("INFY", new InstrumentLabel("Infosys", InstrumentKind.COMPANY_SHARE)));

        // When
        List<HoldingCorrectionResponse> corrections = service().page(UserMail.from(EMAIL), new HoldingCorrectionFilter(null, null, null),
                DatePeriod.of(day, day), first).getContent();

        // Then
        assertThat(corrections).extracting(HoldingCorrectionResponse::getStockName, HoldingCorrectionResponse::getInstrumentKind)
                .containsExactly(Tuple.tuple("Infosys", InstrumentKind.COMPANY_SHARE), Tuple.tuple(null, null));
    }

    private static HoldingCorrectionEntity correctionOf(String stockCode) {
        HoldingCorrectionEntity correction = new HoldingCorrectionEntity();
        correction.setStockCode(stockCode);
        return correction;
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
