package com.thiru.wealthlens.portfolio.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.dto.InstrumentMaturityRequest;
import com.thiru.wealthlens.portfolio.dto.MaturityRegistration;
import com.thiru.wealthlens.portfolio.entity.InstrumentMaturityEntity;
import com.thiru.wealthlens.portfolio.repository.InstrumentMaturityRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class InstrumentMaturityServiceTest {

    private static final String BOND = "SGB-1";
    private static final LocalDate MATURES_ON = LocalDate.of(2032, 2, 28);
    private static final LocalDate ANOTHER_DAY = LocalDate.of(2032, 3, 1);

    @Mock
    private InstrumentMaturityRepository instrumentMaturityRepository;

    @InjectMocks
    private InstrumentMaturityService service;

    private void onFile(LocalDate maturesOn) {
        when(instrumentMaturityRepository.findByStockCode(BOND)).thenReturn(Optional.ofNullable(maturesOn)
                .map(day -> new InstrumentMaturityEntity("id-1", BOND, day, null)));
    }

    @Test
    void register_whenNotOnFile_writesIt() {
        // Given
        onFile(null);

        // When
        MaturityRegistration registration = service.register(List.of(new InstrumentMaturityRequest(BOND, MATURES_ON)));

        // Then
        assertThat(registration.created()).containsExactly(BOND);
        verify(instrumentMaturityRepository).saveAll(anyList());
    }

    @Test
    void register_whenTheSameDayIsOnFile_skipsIt() {
        // Given
        onFile(MATURES_ON);

        // When
        MaturityRegistration registration = service.register(List.of(new InstrumentMaturityRequest(BOND, MATURES_ON)));

        // Then
        assertThat(registration.created()).isEmpty();
        assertThat(registration.skipped()).containsExactly(BOND);
    }

    @Test
    void register_whenAnotherDayIsOnFile_refusesAndWritesNothing() {
        // Given
        onFile(MATURES_ON);

        // When / Then
        assertThatThrownBy(() -> service.register(List.of(new InstrumentMaturityRequest(BOND, ANOTHER_DAY))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining(BOND + " is already registered to mature on 2032-02-28");
        verify(instrumentMaturityRepository, never()).saveAll(anyList());
    }

    @Test
    void register_whenABondIsListedTwice_refusesTheList() {
        // Given
        InstrumentMaturityRequest maturity = new InstrumentMaturityRequest(BOND, MATURES_ON);

        // When / Then
        assertThatThrownBy(() -> service.register(List.of(maturity, maturity)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("is listed twice");
    }

    @Test
    void maturityOf_whenOnlyOneIsKnown_answersIt() {
        // Given / When / Then
        onFile(MATURES_ON);
        assertThat(service.maturityOf(BOND, Optional.empty())).contains(MATURES_ON);
        assertThat(service.maturityOf(BOND, Optional.of(MATURES_ON))).contains(MATURES_ON);
        onFile(null);
        assertThat(service.maturityOf(BOND, Optional.of(ANOTHER_DAY))).contains(ANOTHER_DAY);
        assertThat(service.maturityOf(BOND, Optional.empty())).isEmpty();
    }

    @Test
    void maturityOf_whenTheTradeSaysAnotherDay_refusesNamingBoth() {
        // Given
        onFile(MATURES_ON);

        // When / Then
        assertThatThrownBy(() -> service.maturityOf(BOND, Optional.of(ANOTHER_DAY)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("2032-02-28").hasMessageContaining("2032-03-01");
    }
}
