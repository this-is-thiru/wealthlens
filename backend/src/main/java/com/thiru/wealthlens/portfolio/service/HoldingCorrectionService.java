package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.HoldingCorrectionDraft;
import com.thiru.wealthlens.portfolio.dto.HoldingCorrectionResponse;
import com.thiru.wealthlens.portfolio.entity.HoldingCorrectionEntity;
import com.thiru.wealthlens.portfolio.repository.HoldingCorrectionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.util.LinkedHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What a rebuild changed, kept and read (W-540d2b). {@code record} is called by {@link com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuild}
 * inside its own transaction, one row per key the rebuild changed, so the record and the write commit together.
 */
@Service
@Log4j2
@Transactional
@RequiredArgsConstructor
public class HoldingCorrectionService {

    private final HoldingCorrectionRepository holdingCorrectionRepository;

    /** One rebuild's change to one key, as the rebuild computed it. Called by the rebuild only, in its transaction. */
    public void record(String email, HoldingCorrectionDraft draft) {
        HoldingCorrectionEntity correction = new HoldingCorrectionEntity();
        correction.setEmail(email);
        correction.setAccountHolderId(draft.accountHolderId());
        correction.setStockCode(draft.stockCode());
        correction.setBrokerName(draft.brokerName());
        correction.setFromDate(draft.fromDate());
        correction.setQuantityBefore(draft.quantityBefore());
        correction.setQuantityAfter(draft.quantityAfter());
        correction.setRealisedGainBefore(new LinkedHashMap<>(draft.realisedGainBefore()));
        correction.setRealisedGainAfter(new LinkedHashMap<>(draft.realisedGainAfter()));
        holdingCorrectionRepository.save(correction);
        log.info("Holding correction recorded for {} at {}: quantity {} to {}", draft.stockCode(), draft.brokerName(),
                draft.quantityBefore(), draft.quantityAfter());
    }

    /** The caller's corrections, newest first. */
    public Page<HoldingCorrectionResponse> page(UserMail userMail, Pageable pageable) {
        return holdingCorrectionRepository.pageForEmail(userMail.getEmail(), pageable).map(HoldingCorrectionResponse::from);
    }

    public void deleteByEmail(String email) {
        holdingCorrectionRepository.deleteByEmail(email);
        log.info("Deleted all holding corrections for email: {}", email);
    }
}
