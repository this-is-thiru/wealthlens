package com.thiru.wealthlens.portfolio.holding.service;

import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrected;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrectionDraft;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrectionFilter;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrectionResponse;
import com.thiru.wealthlens.portfolio.holding.entity.HoldingCorrectionEntity;
import com.thiru.wealthlens.portfolio.holding.repository.HoldingCorrectionRepository;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What a rebuild changed, kept and read (W-540d2b). {@code record} is called by {@link HoldingRebuild}
 * inside its own transaction, one row per key the rebuild changed, so the record and the write commit together.
 */
@Service
@Log4j2
@Transactional
@RequiredArgsConstructor
public class HoldingCorrectionService {

    private final HoldingCorrectionRepository holdingCorrectionRepository;
    private final ApplicationEventPublisher applicationEventPublisher;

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
        // W-540d4: a tax draft computed from the old figures must say so until it is computed again; nothing is published for
        // a rebuild whose replay changed no year's sales. A sale's dates or charges can change its tax and leave the gain (W-619).
        List<String> changedYears = changedYears(draft);
        if (!changedYears.isEmpty()) {
            applicationEventPublisher.publishEvent(
                    new HoldingCorrected(email, draft.accountHolderId(), correction.getId(), changedYears));
        }
    }

    /** The financial years with a changed sale, or whose realised gain differs, compared as the amounts they are. */
    private static List<String> changedYears(HoldingCorrectionDraft draft) {
        Map<String, Double> before = draft.realisedGainBefore();
        Map<String, Double> after = draft.realisedGainAfter();
        Set<String> years = new TreeSet<>(before.keySet());
        years.addAll(after.keySet());
        years.addAll(draft.changedSaleYears());
        return years.stream()
                .filter(year -> draft.changedSaleYears().contains(year)
                        || TMoney.scale(before.getOrDefault(year, 0.0)) != TMoney.scale(after.getOrDefault(year, 0.0)))
                .toList();
    }

    /** The caller's corrections the filter keeps, newest first. */
    public Page<HoldingCorrectionResponse> page(UserMail userMail, HoldingCorrectionFilter filter, Pageable pageable) {
        return holdingCorrectionRepository.pageForEmail(userMail.getEmail(), filter.stockCode(), filter.brokerName(),
                filter.accountHolderId(), pageable).map(HoldingCorrectionResponse::from);
    }

    public void deleteByEmail(String email) {
        holdingCorrectionRepository.deleteByEmail(email);
        log.info("Deleted all holding corrections for email: {}", email);
    }
}
