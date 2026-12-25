package com.thiru.wealthlens.tax.planning.assemble;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.IntradayTrade;
import com.thiru.wealthlens.tax.engine.input.LedgerSnapshot;
import com.thiru.wealthlens.tax.engine.rules.condition.ResidentialStatus;
import com.thiru.wealthlens.tax.engine.rules.definition.FurnishedParticular;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.portfolio.CapitalGainsAdapter;
import com.thiru.wealthlens.tax.planning.portfolio.IntradayTradesAdapter;
import com.thiru.wealthlens.tax.planning.profile.AssesseeKind;
import com.thiru.wealthlens.tax.planning.profile.FamilyMemberRepository;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileService;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfile;
import com.thiru.wealthlens.tax.planning.workspace.DraftInputs;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraft;
import com.thiru.wealthlens.tax.planning.workspace.RegimeElectionHistoryRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** The assembler builds from the draft its caller already read, rather than reading it again (W-396e). */
@ExtendWith(MockitoExtension.class)
class EngineInputsAssemblerTest {

    private static final String EMAIL = "owner@example.com";
    private static final LocalDate DUE = LocalDate.of(2027, 7, 31);
    private static final LocalDate AS_OF = LocalDate.of(2026, 12, 2);
    private static final RegimeCode REGIME = new RegimeCode("NEW_TAX_REGIME");

    private static final IntradayTrade INTRADAY =
            new IntradayTrade("INFY", LocalDate.of(2026, 6, 10), Money.of("108000"), Money.of("100000"), List.of());

    @Mock
    private DraftService draftService;
    @Mock
    private TaxProfileService taxProfileService;
    @Mock
    private FamilyMemberRepository familyMemberRepository;
    @Mock
    private RegimeElectionHistoryRepository electionHistoryRepository;
    @Mock
    private CapitalGainsAdapter capitalGainsAdapter;
    @Mock
    private IntradayTradesAdapter intradayTradesAdapter;
    @Mock
    private TaxLaw taxLaw;
    @InjectMocks
    private EngineInputsAssembler assembler;

    @Test
    void assemble_whenGivenTheOwnedDraft_doesNotReadTheDraftAgain() {
        // Given
        DraftService.OwnedDraft owned = ownedDraft();
        when(taxProfileService.owned(EMAIL, "profile-1")).thenReturn(profile());

        // When
        EngineInputs inputs = assembler.assemble(EMAIL, owned, REGIME, AS_OF).inputs();

        // Then — the year and due date are the given draft's: 2026 → TY 2026-27, due 2027-07-31
        verify(draftService, never()).ownedDraft(anyString(), anyString());
        assertThat(inputs.taxYear()).isEqualTo(TaxYearId.of(2026));
        assertThat(inputs.filing().dueDate()).isEqualTo(DUE);
    }

    @Test
    void assemble_whenGivenADraftId_readsTheDraftOnce() {
        // Given
        when(draftService.ownedDraft(EMAIL, "draft-1")).thenReturn(ownedDraft());
        when(taxProfileService.owned(EMAIL, "profile-1")).thenReturn(profile());

        // When
        EngineInputs inputs = assembler.assemble(EMAIL, "draft-1", REGIME, AS_OF).inputs();

        // Then
        verify(draftService, times(1)).ownedDraft(EMAIL, "draft-1");
        assertThat(inputs.taxYear()).isEqualTo(TaxYearId.of(2026));
    }

    @Test
    void assembleAsItStands_whenNothingWasElectedOnTheDraft_computesUnderTheRegimeThatStands() {
        // Given
        RegimeCode continuing = new RegimeCode("FIRST_SCHEDULE_RATES");
        when(taxProfileService.owned(EMAIL, "profile-1")).thenReturn(profile());
        when(taxLaw.defaultRegime(TaxYearId.of(2026))).thenReturn(new RegimeCode("NEW_TAX_REGIME"));
        when(taxLaw.standingRegime(any())).thenReturn(continuing);

        // When / Then
        assertThat(assembler.assembleAsItStands(EMAIL, ownedDraft(), AS_OF).inputs().regime()).isEqualTo(continuing);
    }

    @Test
    void assembleAsItStands_whenTheDraftElectedARegime_computesUnderIt() {
        // Given
        DraftService.OwnedDraft owned = ownedDraft();
        owned.draft().setRegimeElection("FIRST_SCHEDULE_RATES");
        when(taxProfileService.owned(EMAIL, "profile-1")).thenReturn(profile());

        // When / Then
        assertThat(assembler.assembleAsItStands(EMAIL, owned, AS_OF).inputs().regime())
                .isEqualTo(new RegimeCode("FIRST_SCHEDULE_RATES"));
        verify(taxLaw, never()).standingRegime(any());
    }

    private static DraftService.OwnedDraft ownedDraft() {
        FilingDraft draft = new FilingDraft();
        draft.setId("draft-1");
        draft.setProfileId("profile-1");
        draft.setTaxYearStart(2026);
        DraftInputs inputs = new DraftInputs(EnteredFacts.none(),
                new DraftInputs.Filing(DUE, null, List.of(), null, List.of(), Map.of(), null, null, null), LedgerSnapshot.empty(),
                null, null, null, null);
        return new DraftService.OwnedDraft(draft, inputs);
    }

    private static TaxpayerProfile profile() {
        TaxpayerProfile profile = new TaxpayerProfile();
        profile.setId("profile-1");
        profile.setEmail(EMAIL);
        profile.setKind(AssesseeKind.INDIVIDUAL);
        profile.setDateOfBirth(LocalDate.of(1990, 1, 1));
        profile.setResidentialStatus(ResidentialStatus.RESIDENT);
        return profile;
    }

    @Test
    void assemble_whenTheProfileTakesTrades_addsItsIntradayTradesToItsGains() {
        // Given
        TaxpayerProfile holder = holdingProfile();
        when(taxProfileService.owned(EMAIL, "profile-1")).thenReturn(holder);
        givenGainsAndOneIntradayTrade(holder);

        // When
        EngineInputs inputs = assembler.assemble(EMAIL, ownedDraft(), REGIME, AS_OF).inputs();

        // Then
        assertThat(inputs.capitalGains().intradayTrades()).containsExactly(INTRADAY);
        assertThat(inputs.capitalGains().portfolioComputationRef()).isEqualTo("run-1");
    }

    @Test
    void forEmployer_whenOtherIncomeWasTold_addsTheIntradayTrades() {
        // Given
        TaxpayerProfile holder = holdingProfile();
        when(taxProfileService.owned(EMAIL, "profile-1")).thenReturn(holder);
        givenGainsAndOneIntradayTrade(holder);

        // When
        EngineInputs inputs = assembler.forEmployer(EMAIL, ownedDraft(), REGIME, AS_OF, EnteredFacts.none(),
                Set.of(FurnishedParticular.OTHER_HEAD_INCOME));

        // Then
        assertThat(inputs.capitalGains().intradayTrades()).containsExactly(INTRADAY);
    }

    @Test
    void forEmployer_whenOtherIncomeWasNotTold_leavesTheIntradayTradesOut() {
        // Given
        when(taxProfileService.owned(EMAIL, "profile-1")).thenReturn(holdingProfile());

        // When
        EngineInputs inputs = assembler.forEmployer(EMAIL, ownedDraft(), REGIME, AS_OF, EnteredFacts.none(), Set.of());

        // Then
        assertThat(inputs.capitalGains().intradayTrades()).isEmpty();
        verifyNoInteractions(intradayTradesAdapter);
    }

    private void givenGainsAndOneIntradayTrade(TaxpayerProfile holder) {
        TradeHolder trades = holder.tradeHolder().orElseThrow();
        when(capitalGainsAdapter.inputFor(EMAIL, trades, TaxYearId.of(2026)))
                .thenReturn(CapitalGainsInput.none(Instant.parse("2026-12-02T10:00:00Z"), "run-1"));
        when(intradayTradesAdapter.tradesFor(EMAIL, trades, TaxYearId.of(2026))).thenReturn(List.of(INTRADAY));
    }

    private static TaxpayerProfile holdingProfile() {
        TaxpayerProfile profile = profile();
        profile.setAccountHolderId("holder-1");
        return profile;
    }
}
