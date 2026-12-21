package com.thiru.wealthlens.portfolio.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.dto.BusinessTrustRegistration;
import com.thiru.wealthlens.portfolio.dto.InstrumentBusinessTrustRequest;
import com.thiru.wealthlens.portfolio.dto.enums.BusinessTrustKind;
import com.thiru.wealthlens.portfolio.entity.InstrumentBusinessTrustEntity;
import com.thiru.wealthlens.portfolio.repository.InstrumentBusinessTrustRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class InstrumentBusinessTrustServiceTest {

    private static final String STOCK = "EMBASSY";

    @Mock
    private InstrumentBusinessTrustRepository instrumentBusinessTrustRepository;

    @InjectMocks
    private InstrumentBusinessTrustService service;

    private static InstrumentBusinessTrustRequest request(BusinessTrustKind kind) {
        return new InstrumentBusinessTrustRequest(STOCK, kind);
    }

    private static InstrumentBusinessTrustEntity onFile(BusinessTrustKind kind) {
        return new InstrumentBusinessTrustEntity("id-1", STOCK, kind, null);
    }

    @Test
    void register_whenUnitIsNotOnFile_writesItAndReportsItCreated() {
        // Given
        when(instrumentBusinessTrustRepository.findByStockCode(STOCK)).thenReturn(Optional.empty());

        // When
        BusinessTrustRegistration registration = service.register(List.of(request(BusinessTrustKind.REIT)));

        // Then
        assertThat(registration.created()).containsExactly(STOCK);
        assertThat(registration.skipped()).isEmpty();
        verify(instrumentBusinessTrustRepository).saveAll(anyList());
    }

    @Test
    void register_whenSameKindIsOnFile_skipsIt() {
        // Given
        when(instrumentBusinessTrustRepository.findByStockCode(STOCK)).thenReturn(Optional.of(onFile(BusinessTrustKind.REIT)));

        // When
        BusinessTrustRegistration registration = service.register(List.of(request(BusinessTrustKind.REIT)));

        // Then
        assertThat(registration.created()).isEmpty();
        assertThat(registration.skipped()).containsExactly(STOCK);
    }

    @Test
    void register_whenAnotherKindIsOnFile_refusesNamingBothAndWritesNothing() {
        // Given
        when(instrumentBusinessTrustRepository.findByStockCode(STOCK)).thenReturn(Optional.of(onFile(BusinessTrustKind.REIT)));

        // When / Then
        assertThatThrownBy(() -> service.register(List.of(request(BusinessTrustKind.INVIT))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining(STOCK + " is already registered as REIT")
                .hasMessageContaining("nothing was registered");
        verify(instrumentBusinessTrustRepository, never()).saveAll(anyList());
    }

    @Test
    void register_whenStockCodeIsListedTwice_refusesTheList() {
        // When / Then
        assertThatThrownBy(() -> service.register(List.of(request(BusinessTrustKind.REIT), request(BusinessTrustKind.REIT))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("is listed twice");
    }

    @Test
    void kindFor_whenRegistered_answersTheKind() {
        // Given
        when(instrumentBusinessTrustRepository.findByStockCode(STOCK)).thenReturn(Optional.of(onFile(BusinessTrustKind.INVIT)));

        // When
        Optional<BusinessTrustKind> kind = service.kindFor(STOCK);

        // Then
        assertThat(kind).contains(BusinessTrustKind.INVIT);
    }

    @Test
    void remove_whenRegistered_deletesIt() {
        // Given
        InstrumentBusinessTrustEntity existing = onFile(BusinessTrustKind.REIT);
        when(instrumentBusinessTrustRepository.findByStockCode(STOCK)).thenReturn(Optional.of(existing));

        // When
        service.remove(STOCK);

        // Then
        verify(instrumentBusinessTrustRepository).delete(existing);
    }

    @Test
    void remove_whenNotRegistered_refusesIt() {
        // Given
        when(instrumentBusinessTrustRepository.findByStockCode(STOCK)).thenReturn(Optional.empty());

        // When / Then
        assertThatThrownBy(() -> service.remove(STOCK))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining(STOCK + " is not registered");
    }
}
