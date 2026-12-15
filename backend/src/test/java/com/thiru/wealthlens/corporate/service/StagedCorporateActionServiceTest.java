package com.thiru.wealthlens.corporate.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.corporate.dto.CorporateActionDto;
import com.thiru.wealthlens.corporate.dto.StagedCorporateActionResponse;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.dto.enums.StagedCorporateActionStatus;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.StagedCorporateActionEntity;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.corporate.repository.StagedCorporateActionRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** The review queue's transitions (W-540q1): promotion records an action but does not perform it; rejection keeps its note. */
@ExtendWith(MockitoExtension.class)
class StagedCorporateActionServiceTest {

    private static final String STAGED_ID = "staged-1";
    private static final LocalDate EX_DATE = LocalDate.of(2025, 5, 10);

    @Mock
    private StagedCorporateActionRepository stagedCorporateActionRepository;

    @Mock
    private CorporateActionService corporateActionService;

    @Mock
    private CorporateActionRepository corporateActionRepository;

    private StagedCorporateActionService service;

    @BeforeEach
    void setUp() {
        service = new StagedCorporateActionService(stagedCorporateActionRepository, corporateActionService,
                corporateActionRepository);
    }

    private static StagedCorporateActionEntity pendingRow() {
        StagedCorporateActionEntity row = new StagedCorporateActionEntity();
        row.setId(STAGED_ID);
        row.setSourceExchange("NSE");
        row.setStockCode("ACME");
        row.setCompanyName("Acme Ltd");
        row.setRawPurpose("Bonus 1:1");
        row.setExDate(EX_DATE);
        row.setRecordDate(EX_DATE);
        row.setProposedType(CorporateActionType.BONUS);
        row.setStatus(StagedCorporateActionStatus.PENDING_REVIEW);
        return row;
    }

    private static CorporateActionDto bonus() {
        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("ACME");
        dto.setStockName("Acme Ltd");
        dto.setType(CorporateActionType.BONUS);
        dto.setRatio("1:1");
        dto.setExDate(EX_DATE);
        dto.setRecordDate(EX_DATE);
        return dto;
    }

    @Test
    void promote_whenRowIsPending_recordsConfirmedActionAndMarksItPromoted() {
        // Given — an earlier action of another type shares the stock's date
        StagedCorporateActionEntity staged = pendingRow();
        CorporateActionDto reviewed = bonus();
        when(stagedCorporateActionRepository.findById(STAGED_ID)).thenReturn(Optional.of(staged));
        when(corporateActionService.addCorporateAction(reviewed)).thenReturn("Corporate action: BONUS added successfully");
        CorporateActionEntity other = new CorporateActionEntity();
        other.setId("action-other");
        other.setStockCode("ACME");
        other.setRecordDate(EX_DATE);
        other.setType(CorporateActionType.STOCK_SPLIT);
        CorporateActionEntity recorded = new CorporateActionEntity();
        recorded.setId("action-1");
        recorded.setStockCode("ACME");
        recorded.setRecordDate(EX_DATE);
        recorded.setType(CorporateActionType.BONUS);
        when(corporateActionRepository.findByStockCodeAndRecordDateAndOrderByPriorityAsc("ACME", EX_DATE))
                .thenReturn(List.of(other, recorded));

        // When
        StagedCorporateActionResponse answer = service.promote(STAGED_ID, reviewed);

        // Then
        assertThat(answer.status()).isEqualTo(StagedCorporateActionStatus.PROMOTED);
        assertThat(answer.promotedActionId()).isEqualTo("action-1");
        assertThat(staged.getStatus()).isEqualTo(StagedCorporateActionStatus.PROMOTED);
        assertThat(staged.getPromotedActionId()).isEqualTo("action-1");
        verify(corporateActionService).addCorporateAction(reviewed);
        verify(stagedCorporateActionRepository).save(staged);
    }

    @Test
    void promote_whenCorporateActionServiceRefuses_leavesRowPendingAndSavesNothing() {
        // Given
        StagedCorporateActionEntity staged = pendingRow();
        CorporateActionDto reviewed = bonus();
        when(stagedCorporateActionRepository.findById(STAGED_ID)).thenReturn(Optional.of(staged));
        when(corporateActionService.addCorporateAction(reviewed)).thenThrow(new IllegalArgumentException("Record date is invalid"));

        // When / Then
        assertThatThrownBy(() -> service.promote(STAGED_ID, reviewed))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Record date is invalid");
        assertThat(staged.getStatus()).isEqualTo(StagedCorporateActionStatus.PENDING_REVIEW);
        assertThat(staged.getPromotedActionId()).isNull();
        verify(stagedCorporateActionRepository, never()).save(any());
        verifyNoInteractions(corporateActionRepository);
    }

    @Test
    void promote_whenRowIsAlreadyPromoted_refusesAndRecordsNothing() {
        // Given
        StagedCorporateActionEntity staged = pendingRow();
        staged.setStatus(StagedCorporateActionStatus.PROMOTED);
        when(stagedCorporateActionRepository.findById(STAGED_ID)).thenReturn(Optional.of(staged));

        // When / Then
        assertThatThrownBy(() -> service.promote(STAGED_ID, bonus()))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Staged corporate action staged-1 is PROMOTED, not PENDING_REVIEW");
        verifyNoInteractions(corporateActionService, corporateActionRepository);
        verify(stagedCorporateActionRepository, never()).save(any());
    }

    @Test
    void promote_whenRowIsMissing_refusesNamingTheId() {
        // Given
        when(stagedCorporateActionRepository.findById(STAGED_ID)).thenReturn(Optional.empty());

        // When / Then
        assertThatThrownBy(() -> service.promote(STAGED_ID, bonus()))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("No staged corporate action found with id: staged-1");
        verifyNoInteractions(corporateActionService, corporateActionRepository);
    }

    @Test
    void reject_whenRowIsPending_marksItRejectedWithTheReviewNote() {
        // Given
        StagedCorporateActionEntity staged = pendingRow();
        when(stagedCorporateActionRepository.findById(STAGED_ID)).thenReturn(Optional.of(staged));

        // When
        StagedCorporateActionResponse answer = service.reject(STAGED_ID, "Not a structural action");

        // Then
        assertThat(answer.status()).isEqualTo(StagedCorporateActionStatus.REJECTED);
        assertThat(answer.reviewNote()).isEqualTo("Not a structural action");
        assertThat(staged.getStatus()).isEqualTo(StagedCorporateActionStatus.REJECTED);
        assertThat(staged.getReviewNote()).isEqualTo("Not a structural action");
        verify(stagedCorporateActionRepository).save(staged);
    }

    @Test
    void reject_whenRowIsAlreadyRejected_refusesAndKeepsItsNote() {
        // Given
        StagedCorporateActionEntity staged = pendingRow();
        staged.setStatus(StagedCorporateActionStatus.REJECTED);
        staged.setReviewNote("First review");
        when(stagedCorporateActionRepository.findById(STAGED_ID)).thenReturn(Optional.of(staged));

        // When / Then
        assertThatThrownBy(() -> service.reject(STAGED_ID, "Second review"))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Staged corporate action staged-1 is REJECTED, not PENDING_REVIEW");
        assertThat(staged.getStatus()).isEqualTo(StagedCorporateActionStatus.REJECTED);
        assertThat(staged.getReviewNote()).isEqualTo("First review");
        verify(stagedCorporateActionRepository, never()).save(any());
    }

    @Test
    void staged_whenStatusIsGiven_queriesThatStatusNewestExDateFirst() {
        // Given
        StagedCorporateActionEntity staged = pendingRow();
        when(stagedCorporateActionRepository.findByStatus(eq(StagedCorporateActionStatus.PENDING_REVIEW), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(staged)));

        // When
        var answer = service.staged(StagedCorporateActionStatus.PENDING_REVIEW, PageRequest.of(0, 20, Sort.by("id")));

        // Then
        assertThat(answer.getContent()).singleElement().satisfies(row -> {
            assertThat(row.id()).isEqualTo(STAGED_ID);
            assertThat(row.status()).isEqualTo(StagedCorporateActionStatus.PENDING_REVIEW);
        });
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(stagedCorporateActionRepository).findByStatus(eq(StagedCorporateActionStatus.PENDING_REVIEW), pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isZero();
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
        assertThat(pageable.getValue().getSort().getOrderFor("exDate").getDirection()).isEqualTo(Sort.Direction.DESC);
        assertThat(pageable.getValue().getSort().getOrderFor("id").getDirection()).isEqualTo(Sort.Direction.ASC);
    }

    @Test
    void staged_whenStatusIsAbsent_queriesEveryStatusNewestExDateFirst() {
        // Given
        StagedCorporateActionEntity staged = pendingRow();
        when(stagedCorporateActionRepository.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(staged)));

        // When
        var answer = service.staged(null, PageRequest.of(0, 50));

        // Then
        assertThat(answer.getContent()).hasSize(1);
        verify(stagedCorporateActionRepository).findAll(any(Pageable.class));
        verify(stagedCorporateActionRepository, never()).findByStatus(any(), any());
    }
}
