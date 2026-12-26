package com.thiru.wealthlens.tax.planning.jobs;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.documents.ingest.DocumentType;
import com.thiru.wealthlens.tax.planning.documents.ingest.IngestedDocument;
import com.thiru.wealthlens.tax.planning.documents.parser.DocumentContent;
import com.thiru.wealthlens.tax.planning.documents.parser.DocumentParser;
import com.thiru.wealthlens.tax.planning.documents.parser.DocumentParsers;
import com.thiru.wealthlens.tax.planning.documents.store.DocumentBytes;
import com.thiru.wealthlens.tax.planning.documents.store.DocumentSettings;
import com.thiru.wealthlens.tax.planning.documents.store.StoredDocument;
import com.thiru.wealthlens.tax.planning.documents.store.StoredDocumentRepository;
import com.thiru.wealthlens.tax.planning.documents.store.StoredParseAttemptRepository;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** A document its owner deletes while the job reads it leaves nothing behind (W-742). */
@ExtendWith(MockitoExtension.class)
class ParseDocumentsTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-06-01T10:00:00Z"), ZoneOffset.UTC);

    @Mock
    private StoredDocumentRepository documents;

    @Mock
    private StoredParseAttemptRepository attempts;

    @Mock
    private DocumentBytes bytes;

    @Mock
    private TaxpayerProfileRepository profiles;

    @Mock
    private JobFailureRepository failures;

    @Mock
    private DocumentParser parser;

    private ParseDocuments job;

    @BeforeEach
    void aDocumentDue() {
        when(parser.version()).thenReturn("4");
        when(documents.findByDocumentTypeIn(any())).thenReturn(List.of(StoredDocument.of(new IngestedDocument("d-1", "p-1",
                TaxYearId.of(2026), DocumentType.FORM_130, "a".repeat(64), LocalDateTime.of(2027, 6, 1, 9, 0), 1))));
        job = new ParseDocuments(documents, attempts, bytes, new DocumentParsers(Map.of(DocumentType.FORM_130, parser), CLOCK), profiles,
                mock(DocumentSettings.class));
    }

    /** Bytes that are not the document's end in a failed attempt, the shortest way to one. */
    private void theFileIsRead() {
        when(parser.id()).thenReturn("form-130");
        when(bytes.read("d-1")).thenReturn(new DocumentContent(new byte[] {1}));
    }

    private void run() {
        job.run(new JobContext("parse-documents", CLOCK, () -> true, failures));
    }

    @Test
    void run_whenTheDocumentIsStillHeld_keepsTheAttempt() {
        // Given
        theFileIsRead();
        when(documents.existsById("d-1")).thenReturn(true);

        // When
        run();

        // Then
        verify(attempts).save(any());
    }

    @Test
    void run_whenTheDocumentWasDeletedMeanwhile_keepsNoAttempt() {
        // Given
        theFileIsRead();
        when(documents.existsById("d-1")).thenReturn(false);

        // When
        run();

        // Then
        verify(attempts, never()).save(any());
    }

    @Test
    void run_whenItsFileWentWithTheDocument_recordsNoFailure() {
        // Given
        when(bytes.read("d-1")).thenThrow(new IllegalStateException("no bytes"));
        when(documents.existsById("d-1")).thenReturn(false);

        // When
        run();

        // Then
        verify(failures, never()).save(any());
    }
}
