package com.thiru.wealthlens.tax.planning.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderMoved;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrected;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsSummary;
import com.thiru.wealthlens.portfolio.profitloss.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.trade.dto.IntradayTradeDay;
import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.trade.service.IntradayTradesService;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfile;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** W-751: a day trade reaches no sale row, yet a draft is taxed on it. */
@ExtendWith(MockitoExtension.class)
class DraftHoldingsChangedListenerTest {

    private static final String USER = "u@example.com";
    private static final Instant NOW = Instant.parse("2026-12-26T09:00:00Z");

    @Mock private TaxpayerProfileRepository taxpayerProfileRepository;
    @Mock private FilingDraftRepository filingDraftRepository;
    @Mock private CapitalGainsSummaryService capitalGainsSummaryService;
    @Mock private IntradayTradesService intradayTradesService;

    @Test
    void holdersMerged_whenTheMergedHolderOnlyTradedWithinADay_marksTheDraft() {
        // Given
        TaxpayerProfile profile = new TaxpayerProfile();
        profile.setId("profile-1");
        FilingDraft draft = new FilingDraft();
        draft.setTaxYearStart(2025);
        when(taxpayerProfileRepository.findByEmailAndAccountHolderId(USER, "merged")).thenReturn(List.of());
        when(taxpayerProfileRepository.findByEmailAndAccountHolderId(USER, "into")).thenReturn(List.of(profile));
        when(filingDraftRepository.findByProfileId("profile-1")).thenReturn(List.of(draft));
        when(capitalGainsSummaryService.summaryFor(anyString(), anyString(), any()))
                .thenReturn(new CapitalGainsSummary(USER, "2025-2026", List.of(), NOW, "run-1"));
        when(intradayTradesService.tradesFor(USER, "2025-2026", new TradeHolder("merged")))
                .thenReturn(List.of(mock(IntradayTradeDay.class)));

        // When
        new DraftHoldingsChangedListener(taxpayerProfileRepository, filingDraftRepository, capitalGainsSummaryService,
                intradayTradesService, Clock.fixed(NOW, ZoneOffset.UTC)).holdersMerged(new AccountHolderMoved(USER, "merged", "into"));

        // Then
        assertThat(draft.getHoldingsChanged()).isEqualTo(new DraftHoldingsChanged(LocalDateTime.of(2026, 12, 26, 9, 0), "into", List.of(),
                List.of(), List.of(new DraftHoldingsChanged.Merge("merged", LocalDateTime.of(2026, 12, 26, 9, 0)))));
    }

    @Test
    void holdingsCorrected_whenAGiftTiesTwoHolders_marksBothDrafts() {
        // Given
        FilingDraft receivers = draftOf("receiver");
        FilingDraft givers = draftOf("giver");
        when(capitalGainsSummaryService.holdersInGiftsWith(USER, new TradeHolder("receiver"))).thenReturn(Set.of("giver"));

        // When
        new DraftHoldingsChangedListener(taxpayerProfileRepository, filingDraftRepository, capitalGainsSummaryService,
                intradayTradesService, Clock.fixed(NOW, ZoneOffset.UTC))
                .holdingsCorrected(new HoldingCorrected(USER, "receiver", "correction-1", List.of("2025-2026")));

        // Then
        assertThat(receivers.getHoldingsChanged()).isNotNull();
        assertThat(givers.getHoldingsChanged()).isNotNull();
    }

    private FilingDraft draftOf(String holder) {
        TaxpayerProfile profile = new TaxpayerProfile();
        profile.setId("profile-" + holder);
        FilingDraft draft = new FilingDraft();
        draft.setTaxYearStart(2025);
        when(taxpayerProfileRepository.findByEmailAndAccountHolderId(USER, holder)).thenReturn(List.of(profile));
        when(filingDraftRepository.findByProfileId(profile.getId())).thenReturn(List.of(draft));
        return draft;
    }
}
