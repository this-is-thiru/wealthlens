package com.thiru.wealthlens.tax.planning.compute;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.holding.dto.OpenLot;
import com.thiru.wealthlens.portfolio.holding.service.OpenLotsService;
import com.thiru.wealthlens.portfolio.instrument.dto.BondFacts;
import com.thiru.wealthlens.portfolio.instrument.dto.FundShares;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentLabel;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentFundSharesService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import com.thiru.wealthlens.tax.engine.api.TaxCalculator;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileService;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfile;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * The held lots by term (W-262). The engine is a mock answering what TY 2026-27's twelve-month row would for each lot,
 * worked by hand: the service's own part is which lots it lists, what it totals, and when it gives a turning date.
 * Read on 6 November 2026, in TY 2026-27, which ends 31 March 2027.
 */
@ExtendWith(MockitoExtension.class)
class HeldAssetsViewServiceTest {

    private static final String EMAIL = "holder@example.com";
    private static final String ROW = "CG-TERM-LISTED-SECURITY";
    private static final LocalDate READ_ON = LocalDate.of(2026, 11, 6);
    private static final RegimeCode REGIME = new RegimeCode("NEW_TAX_REGIME");
    private static final TradeHolder ASHA = new TradeHolder("asha");

    @Mock
    private TaxProfileService taxProfileService;
    @Mock
    private EngineInputsAssembler assembler;
    @Mock
    private OpenLotsService openLotsService;
    @Mock
    private TaxCalculator taxCalculator;
    @Mock
    private TaxLaw taxLaw;
    @Mock
    private HeldTradeService heldTradeService;

    @Mock
    private InstrumentFundSharesService instrumentFundSharesService;

    @Mock
    private InstrumentService instrumentService;

    private HeldAssetsViewService service;
    private final TaxpayerProfile profile = new TaxpayerProfile();

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-06T06:30:00Z"), ZoneId.of("Asia/Kolkata"));
        service = new HeldAssetsViewService(taxProfileService, assembler, openLotsService, heldTradeService, taxCalculator, taxLaw,
                instrumentFundSharesService, instrumentService, clock);
        profile.setAccountHolderId("asha");
        when(taxProfileService.owned(EMAIL, "p1")).thenReturn(profile);
        lenient().when(taxLaw.defaultRegime(TaxYearId.of(2026))).thenReturn(REGIME);
    }

    private static OpenLot lot(String stock, String acquiredOn, double quantity) {
        return lot(stock, AssetType.EQUITY, acquiredOn, quantity);
    }

    private static OpenLot lot(String stock, AssetType assetType, String acquiredOn, double quantity) {
        return new OpenLot(stock, assetType, quantity, LocalDate.parse(acquiredOn), Optional.of("NSE"), Optional.of(BrokerName.ZERODHA),
                Optional.of("Asha"));
    }

    private void engineAnswers(String acquiredOn, LocalDate soldOn, String term, String longTermFrom) {
        when(taxCalculator.termIfSold(any(), argThat(facts -> facts != null && facts.acquiredOn().equals(LocalDate.parse(acquiredOn))
                && facts.transferredOn().equals(soldOn))))
                .thenReturn(new TaxCalculator.HeldTerm(term, ROW, Optional.of(12), Optional.of(LocalDate.parse(longTermFrom))));
    }

    /** Lots A – D of the plan's table, and a second stock. */
    private void theHoldings() {
        when(openLotsService.openLots(EMAIL, ASHA)).thenReturn(List.of(lot("HELD", "2025-06-01", 10), lot("HELD", "2026-03-01", 5),
                lot("HELD", "2026-05-01", 3), lot("HELD", "2025-01-01", 2), lot("OTHR", "2026-10-01", 7)));
        // OTHR is not on file, so its name and kind are not known (W-917)
        when(instrumentService.labelsOf(Set.of("HELD", "OTHR"))).thenReturn(Map.of("HELD", new InstrumentLabel("Held Limited", InstrumentKind.COMPANY_SHARE)));
        engineAnswers("2025-06-01", READ_ON, "LONG_TERM", "2026-06-02");
        engineAnswers("2026-03-01", READ_ON, "SHORT_TERM", "2027-03-02");
        engineAnswers("2026-05-01", READ_ON, "SHORT_TERM", "2027-05-02");
        engineAnswers("2026-10-01", READ_ON, "SHORT_TERM", "2027-10-02");
        when(taxCalculator.termIfSold(any(), argThat(facts -> facts != null && facts.acquiredOn().equals(LocalDate.of(2025, 1, 1)))))
                .thenThrow(new IllegalArgumentException("No row covers this lot"));
        when(taxLaw.packVersions(TaxYearId.of(2027))).thenReturn(Optional.empty());
    }

    @Test
    void view_whileATradeIsHeldForTheOwnersAnswer_refusesItWithoutReadingALot() {
        // Given — a held buy or sale would change the lots listed (W-440e3)
        doThrow(new BadRequestException("1 trades are held for your answer")).when(heldTradeService)
                .requireNoneOpen(any(), eq("reading the held lots' terms"));

        // When / Then
        assertThatThrownBy(() -> service.view(EMAIL, "p1", Optional.empty(), Optional.empty()))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("held for your answer");
        verifyNoInteractions(openLotsService);
    }

    @Test
    void view_whenNoTermIsAsked_listsEveryHeldLotWithItsTermAndTurningDate() {
        // Given
        theHoldings();

        // When — no date given, so today by the clock
        HeldAssetsView view = service.view(EMAIL, "p1", Optional.empty(), Optional.empty());

        // Then
        String laterYear = "TY 2027-28 decides when this lot turns long-term and no rule pack ships for it";
        assertThat(view.asOf()).isEqualTo(READ_ON);
        assertThat(view.lots()).containsExactly(
                new HeldAssetsView.Lot("HELD", "ZERODHA", "Asha", 10, LocalDate.of(2025, 6, 1), "LONG_TERM", ROW, 12,
                        LocalDate.of(2026, 6, 2), null, null, null, null, "Held Limited", InstrumentKind.COMPANY_SHARE),
                new HeldAssetsView.Lot("HELD", "ZERODHA", "Asha", 5, LocalDate.of(2026, 3, 1), "SHORT_TERM", ROW, 12,
                        LocalDate.of(2027, 3, 2), null, null, null, null, "Held Limited", InstrumentKind.COMPANY_SHARE),
                new HeldAssetsView.Lot("HELD", "ZERODHA", "Asha", 3, LocalDate.of(2026, 5, 1), "SHORT_TERM", ROW, 12, null, laterYear,
                        HeldLotNoteReason.LATER_YEAR_HAS_NO_RULES, null, null, "Held Limited", InstrumentKind.COMPANY_SHARE),
                new HeldAssetsView.Lot("HELD", "ZERODHA", "Asha", 2, LocalDate.of(2025, 1, 1), null, null, null, null,
                        "No row covers this lot", HeldLotNoteReason.OTHER, null, null, "Held Limited", InstrumentKind.COMPANY_SHARE),
                new HeldAssetsView.Lot("OTHR", "ZERODHA", "Asha", 7, LocalDate.of(2026, 10, 1), "SHORT_TERM", ROW, 12, null, laterYear,
                        HeldLotNoteReason.LATER_YEAR_HAS_NO_RULES, null, null, null, null));
        // HELD: long 10; short 5 + 3 = 8; no term 2
        assertThat(view.totals()).containsExactly(new HeldAssetsView.StockTotal("HELD", 10, 8, 2, "Held Limited", InstrumentKind.COMPANY_SHARE),
                new HeldAssetsView.StockTotal("OTHR", 0, 7, 0, null, null));
    }

    @Test
    void view_whenATermIsAsked_listsOnlyItsLotsAndTotalsTheirStocksWhole() {
        // Given
        theHoldings();

        // When
        HeldAssetsView view = service.view(EMAIL, "p1", Optional.of(READ_ON), Optional.of(CapitalGainsInput.Term.LONG_TERM));

        // Then — OTHR has no long-term lot, so it is not listed; HELD's totals still show all of it
        assertThat(view.lots()).extracting(HeldAssetsView.Lot::acquiredOn).containsExactly(LocalDate.of(2025, 6, 1));
        assertThat(view.totals()).containsExactly(new HeldAssetsView.StockTotal("HELD", 10, 8, 2, "Held Limited", InstrumentKind.COMPANY_SHARE));
    }

    @Test
    void view_whenTheTurningDateFallsInALaterYearThatShips_readsTheDateFromThatYearsRow() {
        // Given — read on 15 January 2026, in TY 2025-26 (ends 31 March 2026); its row says 2 June 2026, which is in
        // TY 2026-27, whose row here says otherwise: that year's answer is the one given
        LocalDate readOn = LocalDate.of(2026, 1, 15);
        when(taxLaw.defaultRegime(TaxYearId.of(2025))).thenReturn(REGIME);
        when(openLotsService.openLots(EMAIL, ASHA)).thenReturn(List.of(lot("HELD", "2025-06-01", 10)));
        engineAnswers("2025-06-01", readOn, "SHORT_TERM", "2026-06-02");
        when(taxLaw.packVersions(TaxYearId.of(2026))).thenReturn(Optional.of(List.of("law")));
        engineAnswers("2025-06-01", LocalDate.of(2026, 6, 2), "SHORT_TERM", "2027-06-02");

        // When
        HeldAssetsView view = service.view(EMAIL, "p1", Optional.of(readOn), Optional.empty());

        // Then
        assertThat(view.lots()).singleElement().satisfies(lot -> {
            assertThat(lot.term()).isEqualTo("SHORT_TERM");
            assertThat(lot.longTermFrom()).isEqualTo(LocalDate.of(2027, 6, 2));
            assertThat(lot.note()).isNull();
        });
    }

    @Test
    void view_whenTheProfileNamesNoHolder_refuses() {
        // Given
        profile.setAccountHolderId(null);

        // When / Then
        assertThatThrownBy(() -> service.view(EMAIL, "p1", Optional.empty(), Optional.empty()))
                .isInstanceOfSatisfying(ExplainedRefusalException.class, refused -> assertThat(refused.getFacts())
                        .isEqualTo(new TradesTakenRefusal(TradesTakenRefusal.Reason.TAKES_NO_TRADES)))
                .hasMessage("This profile names no account holder; name one of GET /api/v1/me/portfolio/account-holders");
    }

    /** W-650h: a lot stored as a share is read as what its instrument is, a fund's unit by the fund's shares. */
    @ParameterizedTest(name = "{0} is read as {1}")
    @CsvSource({"EXCHANGE_TRADED_FUND, MUTUAL_FUND, 9990", "REIT, BUSINESS_TRUST,", "COMPANY_SHARE, EQUITY,"})
    void view_whenALotStoredAsAShareIsAnotherKind_readsItAsThatKind(InstrumentKind kind, String asset, Long listedEquity) {
        // Given
        when(openLotsService.openLots(EMAIL, ASHA)).thenReturn(List.of(lot("UNIT", "2025-06-01", 4)));
        when(instrumentService.labelsOf(Set.of("UNIT"))).thenReturn(Map.of("UNIT", new InstrumentLabel(null, kind)));
        lenient().when(instrumentFundSharesService.sharesByYear(Set.of("UNIT")))
                .thenReturn(Map.of("UNIT", Map.of(new FinancialYear(2026), new FundShares(9_990, 10, 0, 0, 0))));
        when(taxCalculator.termIfSold(any(), argThat(facts -> facts != null && facts.assetKind().equals(asset)
                && Objects.equals(facts.counts().get("capitalgains.fund.equity.listed"), listedEquity))))
                .thenReturn(new TaxCalculator.HeldTerm("LONG_TERM", ROW, Optional.of(12), Optional.of(LocalDate.of(2026, 6, 2))));

        // When
        HeldAssetsView view = service.view(EMAIL, "p1", Optional.empty(), Optional.empty());

        // Then
        assertThat(view.lots()).singleElement().satisfies(held -> assertThat(held.term()).isEqualTo("LONG_TERM"));
    }

    @Test
    void view_whenAFundLotsSharesAreNotRegistered_namesThemAsTheLotsNote() {
        // Given — a fund unit's term turns on the fund's shares for the year read (W-437a2, D-1073)
        OpenLot fund = lot("FUND", AssetType.MUTUAL_FUND, "2025-06-01", 4);
        when(openLotsService.openLots(EMAIL, ASHA)).thenReturn(List.of(fund));
        when(instrumentFundSharesService.sharesByYear(Set.of("FUND"))).thenReturn(Map.of());

        // When
        HeldAssetsView.Lot lot = service.view(EMAIL, "p1", Optional.of(READ_ON), Optional.empty()).lots().getFirst();

        // Then
        assertThat(lot.term()).isNull();
        assertThat(lot.note()).contains("The fund FUND's holdings shares for 2026-2027 are not registered, nor are 2025-2026's");
        assertThat(lot.noteReason()).isEqualTo(HeldLotNoteReason.FUND_SHARES_NOT_REGISTERED);
        assertThat(lot.estimatedFromYear()).isNull();
    }

    /** W-650a: the year read has not ended, so its average is not known yet. */
    @Test
    void view_whenOnlyTheYearBeforesSharesAreRegistered_readsThemAndNamesThatYear() {
        // Given — read on 6 November 2026, in TY 2026-27
        OpenLot fund = lot("FUND", AssetType.MUTUAL_FUND, "2025-06-01", 4);
        when(openLotsService.openLots(EMAIL, ASHA)).thenReturn(List.of(fund));
        when(instrumentFundSharesService.sharesByYear(Set.of("FUND")))
                .thenReturn(Map.of("FUND", Map.of(new FinancialYear(2025), new FundShares(9_650, 350, 0, 0, 0))));
        when(taxCalculator.termIfSold(any(), argThat(facts -> facts != null
                && facts.counts().get("capitalgains.fund.equity.listed") == 9_650L)))
                .thenReturn(new TaxCalculator.HeldTerm("LONG_TERM", ROW, Optional.of(12), Optional.of(LocalDate.of(2026, 6, 2))));

        // When
        HeldAssetsView.Lot lot = service.view(EMAIL, "p1", Optional.of(READ_ON), Optional.empty()).lots().getFirst();

        // Then
        assertThat(lot.term()).isEqualTo("LONG_TERM");
        assertThat(lot.estimatedFromYear()).isEqualTo("2025-2026");
        assertThat(lot.saleRoutes()).isNull();
    }

    @Test
    void view_whenTheYearsOwnSharesAreRegistered_estimatesNothing() {
        // Given
        OpenLot fund = lot("FUND", AssetType.MUTUAL_FUND, "2025-06-01", 4);
        when(openLotsService.openLots(EMAIL, ASHA)).thenReturn(List.of(fund));
        when(instrumentFundSharesService.sharesByYear(Set.of("FUND")))
                .thenReturn(Map.of("FUND", Map.of(new FinancialYear(2026), new FundShares(9_650, 350, 0, 0, 0))));
        engineAnswers("2025-06-01", READ_ON, "LONG_TERM", "2026-06-02");

        // When
        HeldAssetsView.Lot lot = service.view(EMAIL, "p1", Optional.of(READ_ON), Optional.empty()).lots().getFirst();

        // Then
        assertThat(lot.estimatedFromYear()).isNull();
    }

    /** W-685: read for each lot, they took a holder of 344 lots a minute and a half. */
    @Test
    void view_whenManyLotsAreHeld_readsThePersonAndTheStocksFactsOnce() {
        // Given
        when(openLotsService.openLots(EMAIL, ASHA)).thenReturn(List.of(lot("FUND", AssetType.MUTUAL_FUND, "2025-06-01", 4),
                lot("FUND", AssetType.MUTUAL_FUND, "2025-07-01", 5), lot("DEBT", AssetType.MUTUAL_FUND, "2025-08-01", 6)));

        // When
        service.view(EMAIL, "p1", Optional.of(READ_ON), Optional.empty());

        // Then
        verify(assembler).onFile(profile);
        verify(instrumentService).labelsOf(Set.of("FUND", "DEBT"));
        verify(instrumentFundSharesService).sharesByYear(Set.of("FUND", "DEBT"));
        verifyNoMoreInteractions(instrumentService, instrumentFundSharesService);
    }

    @Test
    void view_whenABondLotsFactsAreNotRegistered_namesThemAsTheLotsNote() {
        // Given -- a bond's term turns on its registered facts (W-437c, D-1088)
        OpenLot bond = lot("NCD", AssetType.BOND, "2025-06-01", 4);
        when(openLotsService.openLots(EMAIL, ASHA)).thenReturn(List.of(bond));
        when(instrumentService.bondFactsOf("NCD")).thenReturn(Optional.empty());

        // When
        HeldAssetsView.Lot lot = service.view(EMAIL, "p1", Optional.of(READ_ON), Optional.empty()).lots().getFirst();

        // Then
        assertThat(lot.term()).isNull();
        assertThat(lot.note()).contains("The bond NCD's facts are not registered");
        assertThat(lot.noteReason()).isEqualTo(HeldLotNoteReason.BOND_FACTS_NOT_REGISTERED);
    }

    @Test
    void view_whenAnUnlistedBondIsHeld_passesItsFactsAndGivesNoTurningDate() {
        // Given -- an unlisted bond (s.76(2)(b)): the row deems it short-term
        OpenLot bond = lot("NCD", AssetType.BOND, "2023-06-01", 4);
        when(openLotsService.openLots(EMAIL, ASHA)).thenReturn(List.of(bond));
        when(instrumentService.bondFactsOf("NCD")).thenReturn(Optional.of(new BondFacts(false, false)));
        when(taxCalculator.termIfSold(any(), argThat(facts -> facts != null
                && facts.counts().get("capitalgains.bond.listed") == 0L)))
                .thenReturn(new TaxCalculator.HeldTerm("SHORT_TERM", "CG-TERM-BOND-UNLISTED", Optional.empty(), Optional.empty()));

        // When
        HeldAssetsView.Lot lot = service.view(EMAIL, "p1", Optional.of(READ_ON), Optional.empty()).lots().getFirst();

        // Then
        assertThat(lot.term()).isEqualTo("SHORT_TERM");
        assertThat(lot.longTermFrom()).isNull();
        assertThat(lot.note()).isEqualTo("Short-term however long it is held: CG-TERM-BOND-UNLISTED deems it so");
    }

    @Test
    void view_whenTheRowDeemsTheLotShortTerm_givesNoTurningDateAndSaysWhy() {
        // Given — a Specified Mutual Fund's unit bought on or after 1-4-2023 (s.76(2)(a)): the row names no period
        OpenLot fund = lot("DEBT", AssetType.MUTUAL_FUND, "2023-06-01", 4);
        when(openLotsService.openLots(EMAIL, ASHA)).thenReturn(List.of(fund));
        when(instrumentFundSharesService.sharesByYear(Set.of("DEBT")))
                .thenReturn(Map.of("DEBT", Map.of(new FinancialYear(2026), new FundShares(0, 9_000, 0, 0, 0))));
        when(taxCalculator.termIfSold(any(), argThat(facts -> facts != null
                && facts.counts().get("capitalgains.fund.debt") == 9_000L)))
                .thenReturn(new TaxCalculator.HeldTerm("SHORT_TERM", "CG-TERM-UNIT-SPECIFIED", Optional.empty(), Optional.empty()));

        // When
        HeldAssetsView.Lot lot = service.view(EMAIL, "p1", Optional.of(READ_ON), Optional.empty()).lots().getFirst();

        // Then
        assertThat(lot.term()).isEqualTo("SHORT_TERM");
        assertThat(lot.monthsRead()).isNull();
        assertThat(lot.longTermFrom()).isNull();
        assertThat(lot.note()).isEqualTo("Short-term however long it is held: CG-TERM-UNIT-SPECIFIED deems it so");
        assertThat(lot.noteReason()).isEqualTo(HeldLotNoteReason.ALWAYS_SHORT_TERM);
    }
}
