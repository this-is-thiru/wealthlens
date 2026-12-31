package com.thiru.wealthlens.tax.planning.workspace;

import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderMoved;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrected;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingsReset;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsSummary;
import com.thiru.wealthlens.portfolio.profitloss.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.trade.service.IntradayTradesService;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfile;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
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
    private final CapitalGainsSummaryService capitalGainsSummaryService;
    private final IntradayTradesService intradayTradesService;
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
        for (TaxpayerProfile profile : profilesTaxedOn(corrected.email(), corrected.accountHolderId())) {
            for (FilingDraft draft : filingDraftRepository.findByProfileId(profile.getId())) {
                if (years.contains(draft.getTaxYearStart())) {
                    draft.recordHoldingsChange(nowUtc, corrected.accountHolderId(), corrected.correctionId());
                    filingDraftRepository.save(draft);
                }
            }
        }
    }

    /** The holder's own profiles, and those of whoever a gift ties to the holder, since one may be taxed on the other's sale (W-968). */
    private List<TaxpayerProfile> profilesTaxedOn(String email, String holderId) {
        return Stream.concat(Stream.of(holderId), capitalGainsSummaryService.holdersInGiftsWith(email, new TradeHolder(holderId)).stream())
                .flatMap(holder -> taxpayerProfileRepository.findByEmailAndAccountHolderId(email, holder).stream()).toList();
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
        for (TaxpayerProfile profile : profilesTaxedOn(reset.email(), reset.accountHolderId())) {
            for (FilingDraft draft : filingDraftRepository.findByProfileId(profile.getId())) {
                if (years.contains(draft.getTaxYearStart())) {
                    draft.recordHoldingsReset(nowUtc, reset.accountHolderId(), reset.brokerName());
                    filingDraftRepository.save(draft);
                }
            }
        }
    }

    /**
     * Marks every draft of either holder whose year gains what the other sold, gave away or traded within a day (W-751). It reads each
     * holder's rows before the portfolio moves them, so it runs first.
     */
    @EventListener
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public void holdersMerged(AccountHolderMoved moved) {
        markJoined(moved, moved.fromId(), moved.toId());
        markJoined(moved, moved.toId(), moved.fromId());
    }

    private void markJoined(AccountHolderMoved moved, String holderId, String otherId) {
        LocalDateTime nowUtc = LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
        for (TaxpayerProfile profile : taxpayerProfileRepository.findByEmailAndAccountHolderId(moved.email(), holderId)) {
            for (FilingDraft draft : filingDraftRepository.findByProfileId(profile.getId())) {
                if (isTaxedOnAny(moved.email(), otherId, new FinancialYear(draft.getTaxYearStart()).label())) {
                    draft.recordHoldersMerged(nowUtc, moved.toId(), moved.fromId());
                    filingDraftRepository.save(draft);
                }
            }
        }
    }

    private boolean isTaxedOnAny(String email, String holderId, String financialYear) {
        TradeHolder holder = new TradeHolder(holderId);
        CapitalGainsSummary year = capitalGainsSummaryService.summaryFor(email, financialYear, holder);
        return !year.buckets().isEmpty() || !year.salesWithoutFacts().isEmpty() || !year.giftsMade().isEmpty()
                || !intradayTradesService.tradesFor(email, financialYear, holder).isEmpty();
    }
}
