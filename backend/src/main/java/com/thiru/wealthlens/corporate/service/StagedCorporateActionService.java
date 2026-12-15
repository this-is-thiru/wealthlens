package com.thiru.wealthlens.corporate.service;

import com.thiru.wealthlens.corporate.dto.CorporateActionDto;
import com.thiru.wealthlens.corporate.dto.StagedCorporateActionResponse;
import com.thiru.wealthlens.corporate.dto.enums.StagedCorporateActionStatus;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.StagedCorporateActionEntity;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.corporate.repository.StagedCorporateActionRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reviewing staged exchange corporate actions (W-540q1): listing them, promoting one through
 * {@link CorporateActionService#addCorporateAction} without performing it, or rejecting it with a note. A staged row leaves
 * {@code PENDING_REVIEW} once; its unique source key keeps a rejected row from being staged again by a later upload.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class StagedCorporateActionService {

    private final StagedCorporateActionRepository stagedCorporateActionRepository;
    private final CorporateActionService corporateActionService;
    private final CorporateActionRepository corporateActionRepository;

    /** A page of staged rows, optionally by status; newest ex-date first, then id. */
    @Transactional(readOnly = true)
    public Page<StagedCorporateActionResponse> staged(StagedCorporateActionStatus status, Pageable pageable) {
        Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "exDate").and(Sort.by("id")));
        Page<StagedCorporateActionEntity> rows = status == null
                ? stagedCorporateActionRepository.findAll(ordered)
                : stagedCorporateActionRepository.findByStatus(status, ordered);
        return rows.map(StagedCorporateActionResponse::from);
    }

    /** Records the reviewer's confirmed action and marks the staged row {@code PROMOTED}; never performs it. */
    public StagedCorporateActionResponse promote(String id, CorporateActionDto reviewedAction) {
        StagedCorporateActionEntity staged = requirePending(id);
        corporateActionService.addCorporateAction(reviewedAction);
        CorporateActionEntity recorded = corporateActionRepository
                .findByStockCodeAndRecordDateAndOrderByPriorityAsc(reviewedAction.getStockCode(), reviewedAction.getRecordDate())
                .stream().filter(action -> action.getType() == reviewedAction.getType()).findFirst()
                .orElseThrow(() -> new IllegalStateException("Corporate action was recorded for " + reviewedAction.getStockCode()
                        + " but could not be read back"));
        staged.setStatus(StagedCorporateActionStatus.PROMOTED);
        staged.setPromotedActionId(recorded.getId());
        stagedCorporateActionRepository.save(staged);
        log.info("Staged corporate action {} promoted to recorded action {}", id, recorded.getId());
        return StagedCorporateActionResponse.from(staged);
    }

    /** Marks the staged row {@code REJECTED} with the reviewer's note; its source key prevents re-staging. */
    public StagedCorporateActionResponse reject(String id, String reviewNote) {
        StagedCorporateActionEntity staged = requirePending(id);
        staged.setStatus(StagedCorporateActionStatus.REJECTED);
        staged.setReviewNote(reviewNote);
        stagedCorporateActionRepository.save(staged);
        log.info("Staged corporate action {} rejected", id);
        return StagedCorporateActionResponse.from(staged);
    }

    private StagedCorporateActionEntity requirePending(String id) {
        StagedCorporateActionEntity staged = stagedCorporateActionRepository.findById(id)
                .orElseThrow(() -> new BadRequestException("No staged corporate action found with id: " + id));
        if (staged.getStatus() != StagedCorporateActionStatus.PENDING_REVIEW) {
            throw new BadRequestException("Staged corporate action " + id + " is " + staged.getStatus()
                    + ", not PENDING_REVIEW");
        }
        return staged;
    }
}
