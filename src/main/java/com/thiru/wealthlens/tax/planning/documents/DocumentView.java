package com.thiru.wealthlens.tax.planning.documents;

import com.thiru.wealthlens.tax.planning.documents.ingest.DocumentType;
import com.thiru.wealthlens.tax.planning.documents.ingest.IngestedDocument;
import java.time.LocalDateTime;

/**
 * An uploaded document as its owner sees it (W-131d1).
 *
 * @param taxYear as {@code 2026-27}
 * @param newlyStored false where the same bytes were already stored under the profile, which is then returned ({@code DR 05} M7)
 */
public record DocumentView(String documentId, String profileId, String taxYear, DocumentType documentType, int pages,
        LocalDateTime uploadedAt,
        boolean newlyStored) {

    static DocumentView of(IngestedDocument document, boolean newlyStored) {
        return new DocumentView(document.documentId(), document.profileId(), document.taxYear().label(), document.documentType(),
                document.pageCount(), document.uploadedAt(), newlyStored);
    }
}
