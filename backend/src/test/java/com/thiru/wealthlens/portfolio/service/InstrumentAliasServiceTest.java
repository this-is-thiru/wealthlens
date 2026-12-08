package com.thiru.wealthlens.portfolio.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.portfolio.repository.InstrumentAliasRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * The ISIN that was a code's on a day (W-521, D-1298): an ISIN's days are both inclusive, an absent end is open, and two in force on one
 * day are refused rather than one chosen. Days chosen by hand: a change of ISIN with the old one's last day 2024-05-31.
 */
@ExtendWith(MockitoExtension.class)
class InstrumentAliasServiceTest {

    private static final String CODE = "ACME";
    private static final String OLD = "INE000A01011";
    private static final String NEW = "INE000A01029";

    @Mock
    private InstrumentAliasRepository instrumentAliasRepository;

    @InjectMocks
    private InstrumentAliasService instrumentAliasService;

    @Test
    void isinOn_whenTheIsinChangedOnADay_answersEachOnItsOwnDays() {
        // Given
        givenIsins(isin(OLD, null, LocalDate.of(2024, 5, 31)), isin(NEW, LocalDate.of(2024, 6, 1), null));

        // When / Then — both ends inclusive (C1a)
        assertThat(instrumentAliasService.isinOn(CODE, LocalDate.of(2024, 5, 31))).contains(OLD);
        assertThat(instrumentAliasService.isinOn(CODE, LocalDate.of(2024, 6, 1))).contains(NEW);
        assertThat(instrumentAliasService.isinOn(CODE, LocalDate.of(1995, 1, 1))).contains(OLD);
        assertThat(instrumentAliasService.isinOn(CODE, LocalDate.of(2099, 1, 1))).contains(NEW);
    }

    @Test
    void isinOn_whenTheDayFallsBetweenTwoIsinsDays_isEmpty() {
        // Given
        givenIsins(isin(OLD, null, LocalDate.of(2024, 5, 31)), isin(NEW, LocalDate.of(2024, 6, 10), null));

        // When / Then
        assertThat(instrumentAliasService.isinOn(CODE, LocalDate.of(2024, 6, 5))).isEmpty();
    }

    @Test
    void isinOn_whenTheCodeHasNoIsin_isEmpty() {
        // Given
        givenIsins();

        // When / Then
        assertThat(instrumentAliasService.isinOn(CODE, LocalDate.of(2024, 6, 1))).isEmpty();
    }

    @Test
    void isinOn_whenTwoIsinsAreOpen_refusesNamingBoth() {
        // Given — registered before W-521, so open at both ends
        givenIsins(isin(NEW, null, null), isin(OLD, null, null));

        // When / Then
        assertThatThrownBy(() -> instrumentAliasService.isinOn(CODE, LocalDate.of(2024, 6, 1)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining(OLD + ", " + NEW).hasMessageContaining("/validity");
    }

    private void givenIsins(InstrumentAliasEntity... isins) {
        when(instrumentAliasRepository.findByKindAndStockCode(InstrumentAliasKind.ISIN, CODE)).thenReturn(List.of(isins));
    }

    private static InstrumentAliasEntity isin(String value, LocalDate validFrom, LocalDate validTo) {
        return new InstrumentAliasEntity("id-" + value, InstrumentAliasKind.ISIN, null, value, CODE, validFrom, validTo, null);
    }
}
