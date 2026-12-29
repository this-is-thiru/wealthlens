package com.thiru.wealthlens.portfolio.charges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.engine.ChargeInstrumentResolver;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeInstrumentEntity;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeInstrumentRepository;
import com.thiru.wealthlens.portfolio.charges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.StockMoveRefusal;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** The charge side of a rename (W-356a, D-1174): a profile both codes hold from one day is refused; a move clears the cache. */
@ExtendWith(MockitoExtension.class)
class ChargeStockRenameServiceTest {

    @Mock
    private ChargeInstrumentRepository chargeInstrumentRepository;

    @Mock
    private UserChargeRepository userChargeRepository;

    @Mock
    private ChargeInstrumentResolver chargeInstrumentResolver;

    @InjectMocks
    private ChargeStockRenameService chargeStockRenameService;

    private static ChargeInstrumentEntity profileFrom(String stockCode, LocalDate startDate) {
        ChargeInstrumentEntity profile = new ChargeInstrumentEntity();
        profile.setStockCode(stockCode);
        profile.setStartDate(startDate);
        return profile;
    }

    @Test
    void refuseClash_whenBothCodesHaveAProfileFromOneDay_isRefused() {
        // Given
        when(chargeInstrumentRepository.findByStockCode("BARBEQUE")).thenReturn(List.of(profileFrom("BARBEQUE", LocalDate.of(2025, 4, 1))));
        when(chargeInstrumentRepository.findByStockCode("UFBL")).thenReturn(List.of(profileFrom("UFBL", LocalDate.of(2025, 4, 1))));

        // When / Then
        assertThatThrownBy(() -> chargeStockRenameService.refuseClash("BARBEQUE", "UFBL"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("BARBEQUE cannot become UFBL: both have a charge profile starting [2025-04-01], and one would be lost;"
                        + " remove one before renaming");
        assertThat(RefusalFacts.of(() -> chargeStockRenameService.refuseClash("BARBEQUE", "UFBL"))).isEqualTo(new StockMoveRefusal(
                StockMoveRefusal.Reason.BOTH_HAVE_CHARGE_PROFILE, "BARBEQUE", "UFBL", List.of(), List.of(LocalDate.of(2025, 4, 1))));
    }

    @Test
    void refuseClash_whenTheProfilesStartOnDifferentDays_passes() {
        // Given
        when(chargeInstrumentRepository.findByStockCode("BARBEQUE")).thenReturn(List.of(profileFrom("BARBEQUE", LocalDate.of(2025, 4, 1))));
        when(chargeInstrumentRepository.findByStockCode("UFBL")).thenReturn(List.of(profileFrom("UFBL", LocalDate.of(2026, 4, 1))));

        // When / Then
        assertThatCode(() -> chargeStockRenameService.refuseClash("BARBEQUE", "UFBL")).doesNotThrowAnyException();
    }

    @Test
    void rename_whenCalled_movesProfilesAndChargesAndClearsTheResolverCache() {
        // When
        chargeStockRenameService.rename("BARBEQUE", "UFBL");

        // Then
        verify(chargeInstrumentRepository).renameStock("BARBEQUE", "UFBL");
        verify(userChargeRepository).renameStock("BARBEQUE", "UFBL");
        verify(chargeInstrumentResolver).evictAll();
    }
}
