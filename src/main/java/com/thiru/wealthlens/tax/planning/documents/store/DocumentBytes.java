package com.thiru.wealthlens.tax.planning.documents.store;

import com.thiru.wealthlens.shared.exception.ServiceUnavailableException;
import com.thiru.wealthlens.tax.planning.documents.ingest.DocumentType;
import com.thiru.wealthlens.tax.planning.documents.parser.DocumentContent;
import com.thiru.wealthlens.tax.planning.documents.parser.IsolatedPdfRead;
import com.thiru.wealthlens.tax.planning.documents.parser.PdfText;
import com.thiru.wealthlens.tax.planning.documents.store.UploadRefusal.Reason;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.dao.DataAccessResourceFailureException;

/**
 * A document's bytes, kept in {@code tax_document_bytes} under the document's id ({@code DR 14} O6; W-131b, D-762; a table since
 * W-337f, D-951), as they were uploaded (W-428c, D-1039). What is refused is refused before anything is written: too large, failing
 * the malware scan, not a PDF, locked by a password, or too long. The scan comes before the PDF is opened, so the PDF library never reads an unscanned file (W-131e
 * C3a); it is opened in a child process, never here (W-131f C3a). A store that cannot be reached is a 503 (O9).
 *
 * @param repository the {@code tax_document_bytes} table
 */
public record DocumentBytes(TaxDocumentBytesRepository repository, DocumentSettings settings, MalwareScan scan,
        Clock clock, IsolatedPdfRead reader) {

    private static final byte[] PDF_START = "%PDF-".getBytes(StandardCharsets.US_ASCII);

    /** Checks a PDF's bytes against O6's limits and scans them, then stores them; returns the number of pages. */
    public int store(String documentId, DocumentContent content) {
        return store(documentId, content, DocumentType.FORM_130);
    }

    /**
     * Checks the bytes against O6's limits and scans them, then stores them; returns the page count (a PDF's pages; a plain
     * UTF-8 text file is one; W-455b2 C1a).
     */
    public int store(String documentId, DocumentContent content, DocumentType type) {
        byte[] plain = content.bytes();
        if (plain.length > settings.maxBytes()) {
            throw UploadRefusal.tooLarge(settings.maxBytes());
        }
        scan.requireClean(plain);
        int pages = type.isPlainText() ? checkPlainText(plain, type) : checkPdf(plain);
        TaxDocumentBytes row = new TaxDocumentBytes();
        row.setDocumentId(documentId);
        row.setBytes(plain);
        row.setUploadedAt(LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        reachable(() -> repository.save(row));
        return pages;
    }

    private int checkPdf(byte[] plain) {
        if (plain.length < PDF_START.length || !Arrays.equals(plain, 0, PDF_START.length, PDF_START, 0, PDF_START.length)) {
            throw UploadRefusal.of(Reason.NOT_A_PDF, "Only a PDF can be uploaded");
        }
        return pagesOf(plain);
    }

    private static int checkPlainText(byte[] plain, DocumentType type) {
        if (plain.length >= PDF_START.length && Arrays.equals(plain, 0, PDF_START.length, PDF_START, 0, PDF_START.length)) {
            throw UploadRefusal.of(Reason.NOT_TEXT, "Only a UTF-8 text file can be uploaded for " + type + ", not a PDF");
        }
        for (byte b : plain) {
            if (b == 0) {
                throw UploadRefusal.of(Reason.NOT_TEXT, "A text document cannot contain a NUL byte");
            }
        }
        try {
            StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(plain));
        } catch (CharacterCodingException e) {
            throw UploadRefusal.of(Reason.NOT_TEXT, "A text document must be valid UTF-8");
        }
        return 1;
    }

    /**
     * @throws IllegalStateException if the document has no stored bytes, or they cannot be read
     */
    public DocumentContent read(String documentId) {
        TaxDocumentBytes row = reachable(() -> repository.findById(documentId)).orElse(null);
        if (row == null) {
            throw new IllegalStateException("Document " + documentId + " has no stored bytes");
        }
        return new DocumentContent(row.getBytes());
    }

    public void remove(Collection<String> documentIds) {
        if (!documentIds.isEmpty()) {
            reachable(() -> {
                repository.deleteAllById(documentIds);
                return documentIds.size();
            });
        }
    }

    /** The document ids of bytes stored before {@code instant}, whether or not a document still names them. */
    public List<String> storedBefore(Instant instant) {
        return reachable(() -> repository.findByUploadedAtBefore(LocalDateTime.ofInstant(instant, ZoneOffset.UTC))).stream()
                .map(TaxDocumentBytes::getDocumentId).toList();
    }

    private int pagesOf(byte[] plain) {
        PdfText read = reader.pages(new DocumentContent(plain));
        if (read.outcome() == PdfText.Outcome.PASSWORD) {
            throw UploadRefusal.of(Reason.PASSWORD_PROTECTED,
                    "The PDF is protected by a password: upload it without one (a password is never kept)");
        }
        if (read.outcome() == PdfText.Outcome.UNREADABLE) {
            throw UploadRefusal.of(Reason.NOT_READABLE, "The PDF cannot be opened: " + read.reason());
        }
        if (read.pages() < 1) {
            throw UploadRefusal.of(Reason.NO_PAGES, "The PDF has no pages");
        }
        if (read.pages() > settings.maxPages()) {
            throw UploadRefusal.tooManyPages(settings.maxPages());
        }
        return read.pages();
    }

    /** Spring's own translation of a connection failure, now that this goes through a normal repository, not a raw driver call. */
    private static <T> T reachable(Supplier<T> call) {
        try {
            return call.get();
        } catch (DataAccessResourceFailureException e) {
            throw new ServiceUnavailableException("The document store cannot be reached; try again later");
        }
    }
}
