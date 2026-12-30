package com.thiru.wealthlens.portfolio.event.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.event.dto.CorporateActionDto;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionRefusal;
import com.thiru.wealthlens.portfolio.event.dto.ExchangeFileRefusal;
import com.thiru.wealthlens.portfolio.event.dto.StagedCorporateActionFilter;
import com.thiru.wealthlens.portfolio.event.dto.StagedCorporateActionImportResult;
import com.thiru.wealthlens.portfolio.event.dto.StagedCorporateActionResponse;
import com.thiru.wealthlens.portfolio.event.dto.StagedSourceKey;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionRefusalReason;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.dto.enums.StagedCorporateActionStatus;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.StagedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.repository.StagedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.service.HeldInstrumentsLookup.HeldInstruments;
import com.thiru.wealthlens.portfolio.event.service.parser.BseCorporateActionCsvParser;
import com.thiru.wealthlens.portfolio.event.service.parser.ExchangeCorporateActionParser;
import com.thiru.wealthlens.portfolio.event.service.parser.NseCorporateActionCsvParser;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.instrument.service.RegisteredAliases;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
import org.springframework.data.jpa.domain.Specification;
import org.springframework.mock.web.MockMultipartFile;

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

    @Mock
    private HeldInstrumentsLookup heldInstrumentsLookup;

    @Mock
    private InstrumentAliasService instrumentAliasService;

    private final List<ExchangeCorporateActionParser> parsers =
            List.of(new NseCorporateActionCsvParser(), new BseCorporateActionCsvParser());

    private StagedCorporateActionService service;

    @BeforeEach
    void setUp() {
        service = new StagedCorporateActionService(stagedCorporateActionRepository, corporateActionService,
                corporateActionRepository, parsers, heldInstrumentsLookup, instrumentAliasService);
    }

    private static MockMultipartFile file(String csv) {
        return new MockMultipartFile("file", "corporate-actions.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
    }

    private void registered(InstrumentAliasEntity... aliases) {
        when(instrumentAliasService.registeredAliases()).thenReturn(RegisteredAliases.of(List.of(aliases)));
    }

    private static InstrumentAliasEntity bseNumber(String value, String stockCode) {
        return new InstrumentAliasEntity(null, InstrumentAliasKind.BSE_NUMBER, null, value, stockCode, null, null, null);
    }

    private static InstrumentAliasEntity nseSymbol(String value, String stockCode) {
        return new InstrumentAliasEntity(null, InstrumentAliasKind.NSE_SYMBOL, null, value, stockCode, null, null, null);
    }

    private static InstrumentAliasEntity isin(String value, String stockCode) {
        return new InstrumentAliasEntity(null, InstrumentAliasKind.ISIN, null, value, stockCode, null, null, null);
    }

    private StagedCorporateActionEntity onlySavedRow() {
        ArgumentCaptor<List<StagedCorporateActionEntity>> saved = ArgumentCaptor.captor();
        verify(stagedCorporateActionRepository).saveAll(saved.capture());
        assertThat(saved.getValue()).hasSize(1);
        return saved.getValue().getFirst();
    }

    private static StagedCorporateActionEntity pendingRow() {
        StagedCorporateActionEntity row = new StagedCorporateActionEntity();
        row.setId(STAGED_ID);
        row.setSourceExchange("NSE");
        row.setExchangeCode("ACME");
        row.setCompanyName("Acme Ltd");
        row.setRawPurpose("Bonus 1:1");
        row.setExDate(EX_DATE);
        row.setRecordDate(EX_DATE);
        row.setProposedType(CorporateActionType.BONUS);
        row.setStatus(StagedCorporateActionStatus.PENDING_REVIEW);
        return row;
    }

    private static CorporateActionRefusal refusal(CorporateActionRefusalReason reason) {
        return new CorporateActionRefusal(reason, List.of(), List.of(), List.of());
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
        registered(nseSymbol("ACME", "ACME"));
        when(stagedCorporateActionRepository.findForDecision(STAGED_ID)).thenReturn(Optional.of(staged));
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
        registered(nseSymbol("ACME", "ACME"));
        when(stagedCorporateActionRepository.findForDecision(STAGED_ID)).thenReturn(Optional.of(staged));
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
        when(stagedCorporateActionRepository.findForDecision(STAGED_ID)).thenReturn(Optional.of(staged));

        // When / Then
        assertThatThrownBy(() -> service.promote(STAGED_ID, bonus()))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Staged corporate action staged-1 is PROMOTED, not PENDING_REVIEW");
        assertThat(RefusalFacts.of(() -> service.promote(STAGED_ID, bonus()))).isEqualTo(refusal(CorporateActionRefusalReason.ALREADY_DECIDED));
        verifyNoInteractions(corporateActionService, corporateActionRepository);
        verify(stagedCorporateActionRepository, never()).save(any());
    }

    @Test
    void promote_whenRowIsMissing_refusesNamingTheId() {
        // Given
        when(stagedCorporateActionRepository.findForDecision(STAGED_ID)).thenReturn(Optional.empty());

        // When / Then
        assertThatThrownBy(() -> service.promote(STAGED_ID, bonus()))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("No staged corporate action found with id: staged-1");
        assertThat(RefusalFacts.of(() -> service.promote(STAGED_ID, bonus()))).isEqualTo(refusal(CorporateActionRefusalReason.NOT_ON_FILE));
        verifyNoInteractions(corporateActionService, corporateActionRepository);
    }

    @Test
    void reject_whenRowIsPending_marksItRejectedWithTheReviewNote() {
        // Given
        registered();
        StagedCorporateActionEntity staged = pendingRow();
        when(stagedCorporateActionRepository.findForDecision(STAGED_ID)).thenReturn(Optional.of(staged));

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
        when(stagedCorporateActionRepository.findForDecision(STAGED_ID)).thenReturn(Optional.of(staged));

        // When / Then
        assertThatThrownBy(() -> service.reject(STAGED_ID, "Second review"))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Staged corporate action staged-1 is REJECTED, not PENDING_REVIEW");
        assertThat(RefusalFacts.of(() -> service.reject(STAGED_ID, "Second review"))).isEqualTo(refusal(CorporateActionRefusalReason.ALREADY_DECIDED));
        assertThat(staged.getStatus()).isEqualTo(StagedCorporateActionStatus.REJECTED);
        assertThat(staged.getReviewNote()).isEqualTo("First review");
        verify(stagedCorporateActionRepository, never()).save(any());
    }

    private static StagedCorporateActionFilter filterOf(StagedCorporateActionStatus status) {
        return new StagedCorporateActionFilter(status, null, null, null, null, null);
    }

    @Test
    void staged_whenRowsAreKept_answersThemNewestExDateFirst() {
        // Given
        registered(nseSymbol("ACME", "ACMENEW"));
        StagedCorporateActionEntity staged = pendingRow();
        when(stagedCorporateActionRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(staged)));

        // When
        var answer = service.staged(filterOf(StagedCorporateActionStatus.PENDING_REVIEW), PageRequest.of(0, 20, Sort.by("id")));

        // Then
        assertThat(answer.getContent()).singleElement().satisfies(row -> {
            assertThat(row.id()).isEqualTo(STAGED_ID);
            assertThat(row.status()).isEqualTo(StagedCorporateActionStatus.PENDING_REVIEW);
            assertThat(row.exchangeCode()).isEqualTo("ACME");
            assertThat(row.stockCode()).isEqualTo("ACMENEW");
        });
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(stagedCorporateActionRepository).findAll(any(Specification.class), pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isZero();
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
        assertThat(pageable.getValue().getSort().getOrderFor("exDate").getDirection()).isEqualTo(Sort.Direction.DESC);
        assertThat(pageable.getValue().getSort().getOrderFor("id").getDirection()).isEqualTo(Sort.Direction.ASC);
    }

    @Test
    void staged_whenTheStockIsNotOnFile_answersNoStockCode() {
        // Given
        registered();
        StagedCorporateActionEntity staged = pendingRow();
        when(stagedCorporateActionRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(staged)));

        // When
        var answer = service.staged(filterOf(null), PageRequest.of(0, 50));

        // Then
        assertThat(answer.getContent()).singleElement().satisfies(row -> assertThat(row.stockCode()).isNull());
    }

    @Test
    void importCsv_whenNseFileHasHeldDuplicateNotHeldAndNoiseRows_returnsCountsAndStagesTheHeldRow() {
        // Given — ACME held; its bonus is new, its split already staged; BETA not held; ZETA is a dividend
        String csv = """
                SYMBOL,COMPANY NAME,PURPOSE,EX-DATE,RECORD-DATE
                ACME,Acme Ltd,Bonus 1:1,10-May-2025,11-May-2025
                ACME,Acme Ltd,Stock Split 2:1,01-Jun-2025,02-Jun-2025
                BETA,Beta Ltd,Scheme of Arrangement,05-Jul-2025,06-Jul-2025
                ZETA,Zeta Ltd,Dividend Rs 5 per share,07-Jul-2025,08-Jul-2025
                """;
        when(heldInstrumentsLookup.held()).thenReturn(new HeldInstruments(Set.of("ACME"), Set.of()));
        registered();
        when(stagedCorporateActionRepository.findSourceKeys("NSE"))
                .thenReturn(List.of(new StagedSourceKey("ACME", LocalDate.of(2025, 6, 1), "Stock Split 2:1")));

        // When
        StagedCorporateActionImportResult result = service.importCsv("NSE", file(csv), true);

        // Then
        assertThat(result).isEqualTo(new StagedCorporateActionImportResult(1, 1, 1, 1, List.of("BETA")));
        StagedCorporateActionEntity saved = onlySavedRow();
        assertThat(saved.getSourceExchange()).isEqualTo("NSE");
        assertThat(saved.getExchangeCode()).isEqualTo("ACME");
        assertThat(saved.getCompanyName()).isEqualTo("Acme Ltd");
        assertThat(saved.getRawPurpose()).isEqualTo("Bonus 1:1");
        assertThat(saved.getExDate()).isEqualTo(LocalDate.of(2025, 5, 10));
        assertThat(saved.getRecordDate()).isEqualTo(LocalDate.of(2025, 5, 11));
        assertThat(saved.getProposedType()).isEqualTo(CorporateActionType.BONUS);
        assertThat(saved.getProposedPayloadJson()).contains("\"type\":\"BONUS\"").contains("\"ratio\":\"1:1\"");
        assertThat(saved.getStatus()).isEqualTo(StagedCorporateActionStatus.PENDING_REVIEW);
    }

    @Test
    void importCsv_whenBseNumberIsAHeldStocks_stagesTheRowUnderBsesNumber() {
        // Given — 500209 is BSE's number of held stock INFY
        String csv = """
                Security Code,Security Name,Purpose,Ex Date,Record Date
                500209,Infosys Ltd,Bonus 1:1,10-May-2025,11-May-2025
                """;
        when(heldInstrumentsLookup.held()).thenReturn(new HeldInstruments(Set.of("INFY"), Set.of()));
        registered(bseNumber("500209", "INFY"), isin("INE009A01021", "INFY"));

        // When
        StagedCorporateActionImportResult result = service.importCsv("BSE", file(csv), true);

        // Then
        assertThat(result).isEqualTo(new StagedCorporateActionImportResult(1, 0, 0, 0, List.of()));
        StagedCorporateActionEntity saved = onlySavedRow();
        assertThat(saved.getSourceExchange()).isEqualTo("BSE");
        assertThat(saved.getExchangeCode()).isEqualTo("500209");
        assertThat(saved.getIsin()).isNull();
    }

    @Test
    void importCsv_whenRowIsinMatchesAHeldIsin_stagesTheRow() {
        // Given — an unheld symbol whose row names a held ISIN
        String csv = """
                SYMBOL,COMPANY NAME,PURPOSE,EX-DATE,RECORD-DATE,ISIN
                XNSE,Xnse Ltd,Bonus 1:1,10-May-2025,11-May-2025,INE000A01011
                """;
        when(heldInstrumentsLookup.held()).thenReturn(new HeldInstruments(Set.of(), Set.of("INE000A01011")));
        registered();

        // When
        StagedCorporateActionImportResult result = service.importCsv("NSE", file(csv), true);

        // Then
        assertThat(result).isEqualTo(new StagedCorporateActionImportResult(1, 0, 0, 0, List.of()));
        StagedCorporateActionEntity saved = onlySavedRow();
        assertThat(saved.getExchangeCode()).isEqualTo("XNSE");
        assertThat(saved.getIsin()).isEqualTo("INE000A01011");
    }

    @Test
    void importCsv_whenHeldOnlyIsFalse_stagesStructuralRowsOutsideHoldingsAndSkipsNoise() {
        // Given
        String csv = """
                SYMBOL,PURPOSE,EX-DATE
                ZZZ,Bonus 1:1,10-May-2025
                ZZZ,Dividend,11-May-2025
                """;
        when(heldInstrumentsLookup.held()).thenReturn(new HeldInstruments(Set.of(), Set.of()));
        registered();

        // When
        StagedCorporateActionImportResult result = service.importCsv("NSE", file(csv), false);

        // Then
        assertThat(result).isEqualTo(new StagedCorporateActionImportResult(1, 0, 0, 1, List.of()));
        StagedCorporateActionEntity saved = onlySavedRow();
        assertThat(saved.getExchangeCode()).isEqualTo("ZZZ");
        assertThat(saved.getIsin()).isNull();
        assertThat(saved.getProposedType()).isEqualTo(CorporateActionType.BONUS);
    }

    @Test
    void importCsv_whenBseNumberIsNotOnFileButItsNameIsAHeldCode_stagesItAsUnknown() {
        // Given — 500100 is not on file; BSE's name for it, ACME, may be the held stock's
        String csv = """
                Security Code,Security Name,Company Name,Purpose,Ex Date,Record Date
                500100,ACME,Acme Ltd,Bonus 1:1,18 Dec 2026,19 Dec 2026
                """;
        when(heldInstrumentsLookup.held()).thenReturn(new HeldInstruments(Set.of("ACME"), Set.of()));
        registered(isin("INE000A01011", "ACME"));

        // When
        StagedCorporateActionImportResult result = service.importCsv("BSE", file(csv), true);

        // Then
        assertThat(result).isEqualTo(new StagedCorporateActionImportResult(1, 0, 0, 0, List.of()));
        StagedCorporateActionEntity saved = onlySavedRow();
        assertThat(saved.getExchangeCode()).isEqualTo("500100");
        assertThat(saved.getCompanyName()).isEqualTo("Acme Ltd");
        assertThat(saved.getIsin()).isNull();
    }

    @Test
    void importCsv_whenBseCodeHasNoAliasAndNoHoldingMatchesItsSymbol_countsAndNamesItNotHeld() {
        // Given — BSE code 500100 has no alias and its symbol NOTHELD names no held stock
        String csv = """
                Security Code,Security Name,Company Name,Purpose,Ex Date,Record Date
                500100,NOTHELD,Not Held Ltd,Bonus 1:1,18 Dec 2026,19 Dec 2026
                """;
        when(heldInstrumentsLookup.held()).thenReturn(new HeldInstruments(Set.of("ACME"), Set.of()));
        registered();

        // When
        StagedCorporateActionImportResult result = service.importCsv("BSE", file(csv), true);

        // Then
        assertThat(result).isEqualTo(new StagedCorporateActionImportResult(0, 0, 1, 0, List.of("500100")));
        verify(stagedCorporateActionRepository).saveAll(List.of());
    }

    @Test
    void promote_whenTheStockIsUnknownOrAnother_refusesAndRecordsNothing() {
        // Given — BSE's 500100; not on file, then registered as BETA while the reviewer names ACME
        StagedCorporateActionEntity staged = pendingRow();
        staged.setSourceExchange("BSE");
        staged.setExchangeCode("500100");
        when(stagedCorporateActionRepository.findForDecision(STAGED_ID)).thenReturn(Optional.of(staged));

        // When / Then
        registered();
        assertThatThrownBy(() -> service.promote(STAGED_ID, bonus())).isInstanceOf(BadRequestException.class)
                .hasMessage("BSE's 500100 (Acme Ltd) is not on file; confirm the instrument with the exchange's list first");
        assertThat(RefusalFacts.of(() -> service.promote(STAGED_ID, bonus()))).isEqualTo(refusal(CorporateActionRefusalReason.STOCK_NOT_ON_FILE));
        registered(bseNumber("500100", "BETA"), nseSymbol("500100", "ACME"));
        assertThatThrownBy(() -> service.promote(STAGED_ID, bonus())).isInstanceOf(BadRequestException.class)
                .hasMessage("BSE's 500100 (Acme Ltd) is BETA, not ACME");
        assertThat(RefusalFacts.of(() -> service.promote(STAGED_ID, bonus()))).isEqualTo(refusal(CorporateActionRefusalReason.ANOTHER_STOCK));
        verifyNoInteractions(corporateActionService, corporateActionRepository);
    }

    @Test
    void staged_whenTheRowStatesNoIsin_showsTheStocksOnlyWhenOneWasInForce() {
        // Given
        when(stagedCorporateActionRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(pendingRow())));

        // When / Then — one, then two whose days are not set
        registered(nseSymbol("ACME", "ACME"), isin("INE009A01021", "ACME"));
        assertThat(service.staged(filterOf(null), PageRequest.of(0, 50)).getContent().getFirst().isin()).isEqualTo("INE009A01021");
        registered(nseSymbol("ACME", "ACME"), isin("INE009A01021", "ACME"), isin("INE009A01013", "ACME"));
        assertThat(service.staged(filterOf(null), PageRequest.of(0, 50)).getContent().getFirst().isin()).isNull();
    }

    @Test
    void importCsv_whenExchangeIsNotKnown_refusesNamingTheSupportedExchanges() {
        // When / Then
        assertThatThrownBy(() -> service.importCsv("LSE", file("SYMBOL,PURPOSE,EX-DATE\nACME,Bonus 1:1,10-May-2025\n"), true))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("not one of").hasMessageContaining("BSE")
                .hasMessageContaining("NSE");
        assertThat(RefusalFacts.of(() -> service.importCsv("LSE", file(""), true)))
                .isEqualTo(new ExchangeFileRefusal(ExchangeFileRefusal.Reason.EXCHANGE_NOT_KNOWN, Optional.empty(), Optional.empty()));
        assertThat(RefusalFacts.of(() -> service.importCsv(" ", file(""), true)))
                .isEqualTo(new ExchangeFileRefusal(ExchangeFileRefusal.Reason.EXCHANGE_NEEDED, Optional.empty(), Optional.empty()));
        verifyNoInteractions(stagedCorporateActionRepository, heldInstrumentsLookup);
    }
}
