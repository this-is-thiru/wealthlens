package com.thiru.wealthlens.tax.planning.documents.parser;

import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.documents.ingest.DocumentType;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParseOutcome;

/**
 * Reads one form ({@code DR 07} X2.5; W-125). One parser per form, with no tax year: which form a year prescribes is law, so it
 * is not written here (D-728 C1a). The bytes are untrusted input from an unknown generator ({@code DR 14} O6): a document
 * that cannot be read — a password, no text layer, a broken file — is a {@link ParseOutcome#FAILED}
 * reading with its reason, never an exception ({@code DR 13} rows 71 – 72). The run, its id and its times are
 * {@link DocumentParsers}', so a parser is a function of the bytes alone (D-728 C2a).
 */
public interface DocumentParser {

    /** The form this parser reads. */
    DocumentType reads();

    /** Names the parser on every attempt it makes. */
    String id();

    /** Changes when what the parser reads changes, so an attempt can be repeated by a later version. */
    String version();

    /** Reads {@code content} as {@code year}'s form: the layout a form is matched against is the year's law (D-731 C1a). */
    DocumentReading read(DocumentContent content, TaxYearId year);
}
