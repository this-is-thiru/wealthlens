package com.thiru.wealthlens.portfolio.instrument.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentValuation;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentValuation.Basis;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentValuationRepository;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentValuationSeedService.SeedReport;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentValuationService.Registration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

/** The shipped files name 15,625 ISINs, so the seed reads the registry once, never once for each (D-1523). */
@ExtendWith(MockitoExtension.class)
class InstrumentValuationSeedServiceTest {

    private static final LocalDate VALUED = LocalDate.of(2018, 1, 31);

    @Mock
    private InstrumentAliasService instrumentAliasService;

    @Mock
    private InstrumentValuationRepository instrumentValuationRepository;

    @Mock
    private InstrumentValuationService instrumentValuationService;

    @Spy
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @InjectMocks
    private InstrumentValuationSeedService instrumentValuationSeedService;

    @Test
    void seed_whenTheFilesNameThousandsOfIsins_readsTheRegistryOnce() {
        // Given — one fund registered; 3,944 quoted and 11,681 unquoted ISINs shipped, none in both
        when(instrumentAliasService.stockCodesByIsinOn(VALUED)).thenReturn(Map.of("INF209K01XB7", "ABSLMIP"));
        when(instrumentValuationRepository.findByValuedOnAndExchangeIsNull(VALUED)).thenReturn(List.of());
        when(instrumentValuationService.register(anyList()))
                .thenAnswer(call -> new Registration(call.getArgument(0), List.of()));

        // When
        SeedReport report = instrumentValuationSeedService.seed();

        // Then
        assertThat(report).isEqualTo(new SeedReport(1, 0, List.of(), 15_624));
        verify(instrumentAliasService).stockCodesByIsinOn(any());
        verifyNoMoreInteractions(instrumentAliasService);
        verify(instrumentValuationService).register(argThat(values ->
                values.stream().map(InstrumentValuation::basis).toList().equals(List.of(Basis.NAV))));
    }
}
