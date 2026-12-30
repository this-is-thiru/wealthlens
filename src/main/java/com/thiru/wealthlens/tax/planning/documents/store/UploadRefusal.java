package com.thiru.wealthlens.tax.planning.documents.store;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.documents.ingest.DocumentType;
import java.util.Optional;

/**
 * Why an uploaded document was not kept, as facts beside the sentence (W-892).
 *
 * @param mostBytes the largest file taken, where this one is larger
 * @param mostPages the most pages taken, where this document has more
 */
public record UploadRefusal(Reason reason, Optional<Long> mostBytes, Optional<Integer> mostPages) implements RefusalFacts {

    /** What is wrong with the file, or with what it was sent as. */
    public enum Reason {
        /** The app reads no document of this type. */
        TYPE_NOT_READ,
        /** The app does not read this type for the tax year. */
        YEAR_NOT_READ,
        EMPTY,
        TOO_LARGE,
        MALWARE_FOUND,
        NOT_A_PDF,
        /** The type is a text file's, and this is not UTF-8 text. */
        NOT_TEXT,
        PASSWORD_PROTECTED,
        NOT_READABLE,
        NO_PAGES,
        TOO_MANY_PAGES
    }

    public static ExplainedRefusalException typeNotRead(DocumentType type) {
        return of(Reason.TYPE_NOT_READ, "No parser reads " + type);
    }

    public static ExplainedRefusalException yearNotRead(DocumentType type, TaxYearId year) {
        return of(Reason.YEAR_NOT_READ, type + " has no layout for tax year " + year.label());
    }

    public static ExplainedRefusalException empty() {
        return of(Reason.EMPTY, "A document's content cannot be empty");
    }

    static ExplainedRefusalException tooLarge(long mostBytes) {
        return new ExplainedRefusalException("A document is at most " + mostBytes + " bytes",
                new UploadRefusal(Reason.TOO_LARGE, Optional.of(mostBytes), Optional.empty()));
    }

    static ExplainedRefusalException tooManyPages(int mostPages) {
        return new ExplainedRefusalException("A document has at most " + mostPages + " pages",
                new UploadRefusal(Reason.TOO_MANY_PAGES, Optional.empty(), Optional.of(mostPages)));
    }

    static ExplainedRefusalException of(Reason reason, String message) {
        return new ExplainedRefusalException(message, new UploadRefusal(reason, Optional.empty(), Optional.empty()));
    }
}
