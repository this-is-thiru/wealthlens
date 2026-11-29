package com.thiru.wealthlens.portfolio.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.dto.BondFacts;
import com.thiru.wealthlens.portfolio.dto.BondFactsRegistration;
import com.thiru.wealthlens.portfolio.dto.InstrumentBondFactsRequest;
import com.thiru.wealthlens.portfolio.entity.InstrumentBondFactsEntity;
import com.thiru.wealthlens.portfolio.repository.InstrumentBondFactsRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class InstrumentBondFactsServiceTest {

    private static final String BOND = "NHAI-N2";

    @Mock
    private InstrumentBondFactsRepository instrumentBondFactsRepository;

    @InjectMocks
    private InstrumentBondFactsService service;

    private static InstrumentBondFactsRequest bond(boolean listed) {
        return new InstrumentBondFactsRequest(BOND, listed, false);
    }

    private static InstrumentBondFactsEntity onFile(boolean listed) {
        return new InstrumentBondFactsEntity("id-1", BOND, listed, false, null);
    }

    @Test
    void register_whenTheBondIsNotOnFile_writesItAndReportsItCreated() {
        // Given
        when(instrumentBondFactsRepository.findByStockCode(BOND)).thenReturn(Optional.empty());

        // When
        BondFactsRegistration registration = service.register(List.of(bond(true)));

        // Then
        assertThat(registration.created()).containsExactly(BOND);
        assertThat(registration.skipped()).isEmpty();
        verify(instrumentBondFactsRepository).saveAll(anyList());
    }

    @Test
    void register_whenTheSameFactsAreOnFile_skipsThem() {
        // Given
        when(instrumentBondFactsRepository.findByStockCode(BOND)).thenReturn(Optional.of(onFile(true)));

        // When
        BondFactsRegistration registration = service.register(List.of(bond(true)));

        // Then
        assertThat(registration.created()).isEmpty();
        assertThat(registration.skipped()).containsExactly(BOND);
    }

    @Test
    void register_whenOtherFactsAreOnFile_refusesNamingTheBondAndWritesNothing() {
        // Given -- D-1088 Q2: facts on file are never changed by a second post
        when(instrumentBondFactsRepository.findByStockCode(BOND)).thenReturn(Optional.of(onFile(true)));

        // When / Then
        assertThatThrownBy(() -> service.register(List.of(bond(false))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining(BOND + " already holds")
                .hasMessageContaining("nothing was registered");
        verify(instrumentBondFactsRepository, never()).saveAll(anyList());
    }

    @Test
    void register_whenABondIsListedTwice_refusesTheList() {
        // When / Then
        assertThatThrownBy(() -> service.register(List.of(bond(true), bond(true))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("is listed twice");
    }

    @Test
    void factsFor_whenRegistered_answersTheBondsFacts() {
        // Given
        when(instrumentBondFactsRepository.findByStockCode(BOND)).thenReturn(Optional.of(onFile(true)));

        // When
        Optional<BondFacts> facts = service.factsFor(BOND);

        // Then
        assertThat(facts).contains(new BondFacts(true, false));
    }
}
