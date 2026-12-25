package com.thiru.wealthlens.tax.planning.workspace;

import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrected;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingsReset;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfile;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/**
 * Marks a draft stale when a holding it is taxed on is corrected (W-540d4): a rebuild (W-540d2a) rewrites the holder's sale
 * rows and profit-and-loss years, so a draft computed from the old figures must say so until it is computed again. The profiles
 * are found by the same (email, account holder) resolution {@code TaxProfileService.moveHolder} uses.
 */
@Service
@RequiredArgsConstructor
public class DraftHoldingsChangedListener {

    private final TaxpayerProfileRepository taxpayerProfileRepository;
    private final FilingDraftRepository filingDraftRepository;
    private final Clock clock;

    /** Marks every draft of the corrected holder whose year the correction touched. */
    @EventListener
    public void holdingsCorrected(HoldingCorrected corrected) {
        Set<Integer> years = corrected.financialYears().stream()
                .map(FinancialYear::parse)
                .map(FinancialYear::startYear)
                .collect(Collectors.toSet());
        if (years.isEmpty()) {
            return;
        }
        LocalDateTime nowUtc = LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
        for (TaxpayerProfile profile : taxpayerProfileRepository
                .findByEmailAndAccountHolderId(corrected.email(), corrected.accountHolderId())) {
            for (FilingDraft draft : filingDraftRepository.findByProfileId(profile.getId())) {
                if (years.contains(draft.getTaxYearStart())) {
                    draft.recordHoldingsChange(nowUtc, corrected.accountHolderId(), corrected.correctionId());
                    filingDraftRepository.save(draft);
                }
            }
        }
    }

    /** Marks every draft of the reset holder whose year the reset touched (W-586g g3, D-1474). */
    @EventListener
    public void holdingsReset(HoldingsReset reset) {
        Set<Integer> years = reset.financialYears().stream()
                .map(FinancialYear::parse)
                .map(FinancialYear::startYear)
                .collect(Collectors.toSet());
        if (years.isEmpty()) {
            return;
        }
        LocalDateTime nowUtc = LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
        for (TaxpayerProfile profile : taxpayerProfileRepository
                .findByEmailAndAccountHolderId(reset.email(), reset.accountHolderId())) {
            for (FilingDraft draft : filingDraftRepository.findByProfileId(profile.getId())) {
                if (years.contains(draft.getTaxYearStart())) {
                    draft.recordHoldingsReset(nowUtc, reset.accountHolderId(), reset.brokerName());
                    filingDraftRepository.save(draft);
                }
            }
        }
    }
}
