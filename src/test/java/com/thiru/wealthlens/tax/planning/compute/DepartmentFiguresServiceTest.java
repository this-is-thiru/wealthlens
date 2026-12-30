package com.thiru.wealthlens.tax.planning.compute;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.shared.exception.ServiceUnavailableException;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.planning.documents.ingest.DocumentConfirmation;
import com.thiru.wealthlens.tax.planning.documents.ingest.DocumentType;
import com.thiru.wealthlens.tax.planning.documents.ingest.ExtractedValue;
import com.thiru.wealthlens.tax.planning.documents.ingest.IngestedDocument;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParseAttempt;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParseOutcome;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParserRun;
import com.thiru.wealthlens.tax.planning.documents.store.DocumentSettings;
import com.thiru.wealthlens.tax.planning.documents.store.StoredConfirmation;
import com.thiru.wealthlens.tax.planning.documents.store.StoredConfirmationRepository;
import com.thiru.wealthlens.tax.planning.documents.store.StoredDocument;
import com.thiru.wealthlens.tax.planning.documents.store.StoredDocumentRepository;
import com.thiru.wealthlens.tax.planning.documents.store.StoredParseAttempt;
import com.thiru.wealthlens.tax.planning.documents.store.StoredParseAttemptRepository;
import com.thiru.wealthlens.tax.planning.protection.ReadSubject;
import com.thiru.wealthlens.tax.planning.protection.TaxAccessLog;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraft;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * W-455c1: confirmed AIS (Form No. 168) items read beside a draft at request time without copying into the draft. Expected
 * values are the plan's synthetic readings, worked by hand.
 */
class DepartmentFiguresServiceTest {

    private static final String OWNER = "owner@example.com";
    private static final String PROFILE_ID = "profile-1";
    private static final String DRAFT_ID = "draft-1";
    private static final TaxYearId YEAR = TaxYearId.of(2026);
    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(YEAR)));

    private DraftService draftService;
    private StoredDocumentRepository documents;
    private StoredParseAttemptRepository attempts;
    private StoredConfirmationRepository confirmations;
    private TaxAccessLog accessLog;
    private DepartmentFiguresService service;

    private static DocumentSettings settings(boolean enabled) {
        return new DocumentSettings(20_000_000, 50, Period.ofDays(1), Duration.ofSeconds(30), enabled, null, null);
    }

    @BeforeEach
    void setUp() {
        draftService = mock(DraftService.class);
        documents = mock(StoredDocumentRepository.class);
        attempts = mock(StoredParseAttemptRepository.class);
        confirmations = mock(StoredConfirmationRepository.class);
        accessLog = mock(TaxAccessLog.class);
        service = new DepartmentFiguresService(settings(true), draftService, documents, attempts, confirmations, LAW, accessLog);

        FilingDraft draft = new FilingDraft();
        draft.setId(DRAFT_ID);
        draft.setProfileId(PROFILE_ID);
        draft.setTaxYearStart(YEAR.startYear());
        draft.setCurrentRevision(2);
        when(draftService.ownedDraft(OWNER, DRAFT_ID)).thenReturn(new DraftService.OwnedDraft(draft, null));
    }

    private static StoredDocument ais(String id, String uploadedAt) {
        return StoredDocument.of(new IngestedDocument(id, PROFILE_ID, YEAR, DocumentType.FORM_168, "0".repeat(64),
                LocalDateTime.parse(uploadedAt), 2));
    }

    private static StoredParseAttempt attempt(String attemptId, String documentId, String startedAt) {
        LocalDateTime started = LocalDateTime.parse(startedAt);
        return StoredParseAttempt.of(new ParseAttempt(attemptId, documentId, new ParserRun("form-168", "1", started,
                started.plusMinutes(1)), ParseOutcome.SUCCESS, List.of(), List.of(), List.of()));
    }

    private static StoredConfirmation confirmation(String attemptId, Map<String, ExtractedValue> accepted) {
        return StoredConfirmation.of(new DocumentConfirmation(attemptId, OWNER, LocalDateTime.parse("2026-12-05T10:00:00"),
                accepted, Set.of()));
    }

    private static Map<String, ExtractedValue> twoItemsReading() {
        Map<String, ExtractedValue> fields = new LinkedHashMap<>();
        fields.put("partA.pan", new ExtractedValue.TextRead("ABCDE1234F"));
        fields.put("partB1.item1.category", new ExtractedValue.TextRead("Salary"));
        fields.put("partB1.item1.row1.informationCode", new ExtractedValue.TextRead("TDS-392"));
        fields.put("partB1.item1.row1.informationDescription", new ExtractedValue.TextRead("Salary received (Section 392)"));
        fields.put("partB1.item1.row1.informationSource", new ExtractedValue.TextRead("ACME LIMITED (MUMA12345B)"));
        fields.put("partB1.item1.row1.count", new ExtractedValue.TextRead("2"));
        fields.put("partB1.item1.row1.amount", new ExtractedValue.MoneyRead(Money.of("2400000")));
        fields.put("partB1.item1.detail.row1.status", new ExtractedValue.TextRead("Active"));
        fields.put("partB1.item1.detail.row2.status", new ExtractedValue.TextRead("Inactive"));
        fields.put("partB2.item1.category", new ExtractedValue.TextRead("Purchase of securities and units of mutual funds"));
        fields.put("partB2.item1.row1.informationCode", new ExtractedValue.TextRead("SFT-2518(Pur)"));
        fields.put("partB2.item1.row1.informationDescription", new ExtractedValue.TextRead("Purchase of mutual funds (SFT - 2518)"));
        fields.put("partB2.item1.row1.informationSource", new ExtractedValue.TextRead("FUND HOUSE (PNEA12345C)"));
        fields.put("partB2.item1.row1.count", new ExtractedValue.TextRead("1"));
        fields.put("partB2.item1.row1.amount", new ExtractedValue.MoneyRead(Money.of("50000")));
        fields.put("partB2.item1.detail.row1.status", new ExtractedValue.TextRead("Active"));
        return fields;
    }

    @Test
    void figures_whenAisConfirmedMidYear_returnsItemsInactiveCountAndMidYearFlag() {
        // Given — uploaded 2026-12-05 for TY 2026-27 (ends 2027-03-31)
        StoredDocument doc = ais("ais-1", "2026-12-05T09:00:00");
        StoredParseAttempt run = attempt("att-1", "ais-1", "2026-12-05T09:05:00");
        StoredConfirmation conf = confirmation("att-1", twoItemsReading());
        when(documents.findByProfileIdAndTaxYearStartAndDocumentTypeInOrderByUploadedAtAscIdAsc(eq(PROFILE_ID), anyInt(), anyCollection())).thenReturn(List.of(doc));
        when(attempts.findByDocumentIdIn(List.of("ais-1"))).thenReturn(List.of(run));
        when(confirmations.findAllById(List.of("att-1"))).thenReturn(List.of(conf));

        // When
        DepartmentFigures result = service.figures(OWNER, DRAFT_ID);

        // Then
        assertThat(result.draftId()).isEqualTo(DRAFT_ID);
        assertThat(result.revision()).isEqualTo(2);
        assertThat(result.taxYear()).isEqualTo("2026-27");
        assertThat(result.statement()).contains(new DepartmentFigures.Statement("ais-1", LocalDate.of(2026, 12, 5), true,
                Optional.of(DepartmentFiguresService.PARTIAL_NOTE)));
        assertThat(result.items()).containsExactly(
                new DepartmentFigures.Item("partB1", Optional.of("Salary"), Optional.of("TDS-392"),
                        Optional.of("Salary received (Section 392)"), Optional.of("ACME LIMITED (MUMA12345B)"), Optional.of("2"),
                        Optional.of(Money.of("2400000")), 1),
                new DepartmentFigures.Item("partB2", Optional.of("Purchase of securities and units of mutual funds"),
                        Optional.of("SFT-2518(Pur)"), Optional.of("Purchase of mutual funds (SFT - 2518)"),
                        Optional.of("FUND HOUSE (PNEA12345C)"), Optional.of("1"), Optional.of(Money.of("50000")), 0));
        verify(accessLog).record(OWNER, ReadSubject.DOCUMENT, "ais-1");
    }

    @Test
    void figures_whenUploadedOnLastDayOfYear_isStillBeforeYearEnded_andDayAfterIsNot() {
        // Given — uploaded on 2027-03-31 (last day of TY 2026-27)
        StoredDocument onLastDay = ais("ais-end", "2027-03-31T23:59:00");
        StoredParseAttempt runEnd = attempt("att-end", "ais-end", "2027-03-31T23:59:30");
        when(documents.findByProfileIdAndTaxYearStartAndDocumentTypeInOrderByUploadedAtAscIdAsc(eq(PROFILE_ID), anyInt(), anyCollection())).thenReturn(List.of(onLastDay));
        when(attempts.findByDocumentIdIn(List.of("ais-end"))).thenReturn(List.of(runEnd));
        when(confirmations.findAllById(List.of("att-end"))).thenReturn(List.of(confirmation("att-end", twoItemsReading())));

        // When / Then
        DepartmentFigures onEnd = service.figures(OWNER, DRAFT_ID);
        assertThat(onEnd.statement()).get().satisfies(statement -> {
            assertThat(statement.uploadedOn()).isEqualTo(LocalDate.of(2027, 3, 31));
            assertThat(statement.uploadedBeforeYearEnded()).isTrue();
            assertThat(statement.note()).isPresent();
        });

        // Given — uploaded on 2027-04-01 (day after TY 2026-27 ended)
        StoredDocument afterEnd = ais("ais-after", "2027-04-01T00:01:00");
        StoredParseAttempt runAfter = attempt("att-after", "ais-after", "2027-04-01T00:02:00");
        when(documents.findByProfileIdAndTaxYearStartAndDocumentTypeInOrderByUploadedAtAscIdAsc(eq(PROFILE_ID), anyInt(), anyCollection())).thenReturn(List.of(afterEnd));
        when(attempts.findByDocumentIdIn(List.of("ais-after"))).thenReturn(List.of(runAfter));
        when(confirmations.findAllById(List.of("att-after"))).thenReturn(List.of(confirmation("att-after", twoItemsReading())));

        // When / Then
        DepartmentFigures after = service.figures(OWNER, DRAFT_ID);
        assertThat(after.statement()).get().satisfies(statement -> {
            assertThat(statement.uploadedOn()).isEqualTo(LocalDate.of(2027, 4, 1));
            assertThat(statement.uploadedBeforeYearEnded()).isFalse();
            assertThat(statement.note()).isEmpty();
        });
    }

    @Test
    void figures_whenNoAisConfirmed_returnsEmptyItemsAndAbsentStatement() {
        // Given — an uploaded AIS with no confirmation
        StoredDocument doc = ais("ais-unconfirmed", "2026-12-05T09:00:00");
        StoredParseAttempt run = attempt("att-1", "ais-unconfirmed", "2026-12-05T09:05:00");
        when(documents.findByProfileIdAndTaxYearStartAndDocumentTypeInOrderByUploadedAtAscIdAsc(eq(PROFILE_ID), anyInt(), anyCollection())).thenReturn(List.of(doc));
        when(attempts.findByDocumentIdIn(List.of("ais-unconfirmed"))).thenReturn(List.of(run));
        when(confirmations.findAllById(List.of("att-1"))).thenReturn(List.of());

        // When
        DepartmentFigures result = service.figures(OWNER, DRAFT_ID);

        // Then
        assertThat(result.statement()).isEmpty();
        assertThat(result.items()).isEmpty();
        verify(accessLog, never()).record(OWNER, ReadSubject.DOCUMENT, "ais-unconfirmed");
    }

    @Test
    void figures_whenNewerAisIsUnconfirmed_readsEarlierConfirmedAis() {
        // Given — ais-1 confirmed, ais-2 uploaded later but not confirmed
        StoredDocument first = ais("ais-1", "2026-12-05T09:00:00");
        StoredDocument second = ais("ais-2", "2027-05-01T09:00:00");
        StoredParseAttempt run1 = attempt("att-1", "ais-1", "2026-12-05T09:05:00");
        StoredParseAttempt run2 = attempt("att-2", "ais-2", "2027-05-01T09:05:00");
        when(documents.findByProfileIdAndTaxYearStartAndDocumentTypeInOrderByUploadedAtAscIdAsc(eq(PROFILE_ID), anyInt(), anyCollection())).thenReturn(List.of(first, second));
        when(attempts.findByDocumentIdIn(List.of("ais-1", "ais-2"))).thenReturn(List.of(run1, run2));
        when(confirmations.findAllById(List.of("att-1", "att-2"))).thenReturn(List.of(confirmation("att-1", twoItemsReading())));

        // When
        DepartmentFigures result = service.figures(OWNER, DRAFT_ID);

        // Then
        assertThat(result.statement()).get().extracting(DepartmentFigures.Statement::documentId).isEqualTo("ais-1");
        assertThat(result.items()).hasSize(2);
    }

    @Test
    void figures_whenDocumentsSwitchIsOff_refuses() {
        // Given
        DepartmentFiguresService disabled = new DepartmentFiguresService(settings(false), draftService, documents, attempts,
                confirmations, LAW, accessLog);

        // When / Then
        assertThatThrownBy(() -> disabled.figures(OWNER, DRAFT_ID)).isInstanceOf(ServiceUnavailableException.class);
    }
}
