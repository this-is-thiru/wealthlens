package com.thiru.wealthlens.tax.planning.documents;

import com.thiru.wealthlens.tax.planning.documents.ingest.DocumentType;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParseOutcome;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * One of a profile's uploaded documents in its list (W-742): what it is and how far it has come, never what it says.
 *
 * @param taxYear as {@code 2026-27}
 * @param outcome how the latest reading ended; empty while the document waits to be read
 * @param confirmed whether that reading is confirmed
 */
public record UploadedDocumentResponse(String documentId, String profileId, String taxYear, DocumentType documentType, int pages,
        LocalDateTime uploadedAt, Optional<ParseOutcome> outcome, boolean confirmed) {
}
