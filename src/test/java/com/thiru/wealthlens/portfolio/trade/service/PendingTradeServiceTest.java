package com.thiru.wealthlens.portfolio.trade.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeResolutionRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeResolution;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PendingTradeServiceTest {

    @Mock
    private PendingTradeRepository pendingTradeRepository;

    @Mock
    private AccountHolders accountHolders;

    private PendingTradeService service;

    @BeforeEach
    void setUp() {
        service = new PendingTradeService(pendingTradeRepository, accountHolders);
    }

    @Test
    void validateRequest_whenRecordCorrectedHasNoCorrections_refusesIt() {
        // Given
        var request = new PendingTradeResolutionRequest(PendingTradeResolution.RECORD_CORRECTED, null, null, null, "note", null);

        // When / Then
        assertThatThrownBy(() -> service.validateRequest(request, false))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("RECORD_CORRECTED requires at least one correction");
    }

    @Test
    void validateRequest_whenNotATradeCarriesCorrections_refusesIt() {
        // Given
        var request = new PendingTradeResolutionRequest(PendingTradeResolution.NOT_A_TRADE, 5.0, null, null, null, null);

        // When / Then
        assertThatThrownBy(() -> service.validateRequest(request, false))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Corrections are only accepted with RECORD_CORRECTED");
    }

    @Test
    void validateRequest_whenMultiRowGroupCarriesQuantityOverride_refusesIt() {
        // Given
        var request = new PendingTradeResolutionRequest(PendingTradeResolution.RECORD_CORRECTED, 2.0, null, null, null, null);

        // When / Then
        assertThatThrownBy(() -> service.validateRequest(request, true))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("multi-row group");
    }

    @Test
    void isAlreadyResolvedAs_whenSameResolution_returnsTrue() {
        // Given
        PendingTradeEntity row = new PendingTradeEntity();
        row.setId("p-1");
        row.setStatus(PendingTradeStatus.NOT_A_TRADE);
        row.setResolution(PendingTradeResolution.NOT_A_TRADE);

        // When / Then
        assertThat(service.isAlreadyResolvedAs(row, PendingTradeResolution.NOT_A_TRADE)).isTrue();
    }

    @Test
    void isAlreadyResolvedAs_whenDifferentResolution_refusesIt() {
        // Given
        PendingTradeEntity row = new PendingTradeEntity();
        row.setId("p-1");
        row.setStatus(PendingTradeStatus.NOT_A_TRADE);
        row.setResolution(PendingTradeResolution.NOT_A_TRADE);

        // When / Then
        assertThatThrownBy(() -> service.isAlreadyResolvedAs(row, PendingTradeResolution.SAME_TRADE))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("already resolved as NOT_A_TRADE");
    }

    @Test
    void resolveNonRecording_setsStatusAuditAndNote() {
        // Given
        PendingTradeEntity row = new PendingTradeEntity();
        row.setId("p-2");
        row.setStatus(PendingTradeStatus.PENDING);
        when(pendingTradeRepository.findById("p-2")).thenReturn(Optional.of(row));
        when(pendingTradeRepository.save(any(PendingTradeEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        // When
        PendingTradeEntity saved = service.resolveNonRecording("p-2", "u@example.com",
                PendingTradeResolution.NOT_A_TRADE, "Rejected buyback return row");

        // Then
        assertThat(saved.getStatus()).isEqualTo(PendingTradeStatus.NOT_A_TRADE);
        assertThat(saved.getResolution()).isEqualTo(PendingTradeResolution.NOT_A_TRADE);
        assertThat(saved.getResolvedBy()).isEqualTo("u@example.com");
        assertThat(saved.getResolvedAt()).isNotNull();
        assertThat(saved.getResolutionNote()).isEqualTo("Rejected buyback return row");
    }
}
