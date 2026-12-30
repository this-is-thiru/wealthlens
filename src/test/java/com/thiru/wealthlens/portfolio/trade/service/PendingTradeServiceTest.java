package com.thiru.wealthlens.portfolio.trade.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.PendingAnswerRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.PendingAnswerRefusal.Reason;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeResolutionRequest;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeResponse;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeResolution;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import jakarta.persistence.EntityManager;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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

    @Mock
    private InstrumentService instrumentService;

    @Mock
    private EntityManager entityManager;

    private PendingTradeService service;

    @BeforeEach
    void setUp() {
        service = new PendingTradeService(pendingTradeRepository, accountHolders, instrumentService, entityManager);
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
    void validateRequest_whenTheAnswerDoesNotFit_givesTheReasonAsACode() {
        // Given
        PendingTradeResolution corrected = PendingTradeResolution.RECORD_CORRECTED;

        // When / Then
        assertThat(refusal(new PendingTradeResolutionRequest(corrected, null, null, null, null, null), false)).isEqualTo(reason(Reason.NOTHING_CORRECTED));
        assertThat(refusal(new PendingTradeResolutionRequest(corrected, 0.0, null, null, null, null), false)).isEqualTo(reason(Reason.QUANTITY_NOT_ABOVE_NIL));
        assertThat(refusal(new PendingTradeResolutionRequest(corrected, null, -1.0, null, null, null), false)).isEqualTo(reason(Reason.PRICE_BELOW_NIL));
        assertThat(refusal(new PendingTradeResolutionRequest(corrected, 2.0, null, null, null, null), true)).isEqualTo(reason(Reason.CORRECTED_ONE_BY_ONE));
        assertThat(refusal(new PendingTradeResolutionRequest(PendingTradeResolution.TENDER, null, null, null, null, null), false))
                .isEqualTo(reason(Reason.ACCEPTED_SHARES_MISSING));
        assertThat(refusal(new PendingTradeResolutionRequest(PendingTradeResolution.NOT_A_TRADE, 5.0, null, null, null, null), false))
                .isEqualTo(reason(Reason.CORRECTIONS_NOT_EXPECTED));
        assertThat(refusal(new PendingTradeResolutionRequest(PendingTradeResolution.TENDER, 5.0, null, null, null, 2.0), false))
                .isEqualTo(reason(Reason.CORRECTIONS_NOT_EXPECTED));
        assertThat(refusal(new PendingTradeResolutionRequest(PendingTradeResolution.RECORD, null, null, null, null, 2.0), false))
                .isEqualTo(reason(Reason.ACCEPTED_SHARES_NOT_EXPECTED));
    }

    @Test
    void requireNotBlockedBehindEarlier_whenAnEarlierTradeWaits_namesTheOneToAnswerFirst() {
        // Given — in trade order: two that wait behind, and one with a question of its own
        PendingTradeEntity first = waiting("p-1", PendingReasonCode.WAITING_BEHIND);
        PendingTradeEntity second = waiting("p-2", PendingReasonCode.WAITING_BEHIND);
        PendingTradeEntity asked = waiting("p-3", PendingReasonCode.EXCEEDS_HOLDING);
        when(pendingTradeRepository.findByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndStatusAndReasonCodeInOrderByExecutedAtAscFileRowAsc(
                any(), any(), any(), any(), any(), any())).thenReturn(List.of(first, second, asked), List.of(first, second), List.of(first, second));

        // When / Then
        assertThat(RefusalFacts.of(() -> service.requireNotBlockedBehindEarlier(first)))
                .isEqualTo(new PendingAnswerRefusal(Reason.WAITS_BEHIND_EARLIER, Optional.of("p-3"), Optional.empty()));
        assertThat(RefusalFacts.of(() -> service.requireNotBlockedBehindEarlier(second)))
                .isEqualTo(new PendingAnswerRefusal(Reason.WAITS_BEHIND_EARLIER, Optional.of("p-1"), Optional.empty()));
        assertThatCode(() -> service.requireNotBlockedBehindEarlier(first)).doesNotThrowAnyException();
    }

    @Test
    void asStored_whenTradesAreOfSeveralStocks_readsTheirKindsAtOnceAndLeavesAnUnknownOneOut() {
        // Given — INFY twice, and a stock that is not on file
        when(pendingTradeRepository.findByIdAndEmail(any(), any())).thenAnswer(asked -> {
            PendingTradeEntity row = waiting(asked.getArgument(0), PendingReasonCode.EXCEEDS_HOLDING);
            row.setStockCode("p-3".equals(row.getId()) ? "NOWHERE" : "INFY");
            return Optional.of(row);
        });
        when(instrumentService.kindsOf(Set.of("INFY", "NOWHERE"))).thenReturn(Map.of("INFY", InstrumentKind.EXCHANGE_TRADED_FUND));
        when(accountHolders.names(any())).thenReturn(new HashMap<>());

        // When
        List<PendingTradeResponse> answered = service.asStored(UserMail.from("u@example.com"), List.of("p-1", "p-2", "p-3"));

        // Then
        assertThat(answered).extracting(PendingTradeResponse::instrumentKind)
                .containsExactly(InstrumentKind.EXCHANGE_TRADED_FUND, InstrumentKind.EXCHANGE_TRADED_FUND, null);
        verify(instrumentService, times(1)).kindsOf(any());
    }

    private Object refusal(PendingTradeResolutionRequest request, boolean multiRowGroup) {
        return RefusalFacts.of(() -> service.validateRequest(request, multiRowGroup));
    }

    private static PendingAnswerRefusal reason(Reason reason) {
        return new PendingAnswerRefusal(reason, Optional.empty(), Optional.empty());
    }

    private static PendingTradeEntity waiting(String id, PendingReasonCode why) {
        PendingTradeEntity row = new PendingTradeEntity();
        row.setId(id);
        row.setStatus(PendingTradeStatus.PENDING);
        row.setReasonCode(why);
        return row;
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
        assertThat(RefusalFacts.of(() -> service.isAlreadyResolvedAs(row, PendingTradeResolution.SAME_TRADE))).isEqualTo(reason(Reason.ALREADY_ANSWERED));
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
