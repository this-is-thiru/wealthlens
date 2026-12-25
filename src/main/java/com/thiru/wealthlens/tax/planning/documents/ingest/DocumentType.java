package com.thiru.wealthlens.tax.planning.documents.ingest;

/**
 * Which form a document is, as the paper says — not which year issues it. Each needs its own parser, so a new form is a new
 * parser and a new constant; which year a parser reads is the parser's to declare (W-125; D-727 C2a).
 */
public enum DocumentType {
    /**
     * Form No. 16 under the Income-tax Rules, 1962, the employer's certificate of tax deducted from salary (TY 2025-26 and
     * earlier). The Income-tax Rules, 2026 give the number to a donation certificate, so a form number is read with its year
     * (D-741).
     */
    FORM_16,
    /** Form No. 130, the employer's certificate under the Income-tax Rules, 2026. */
    FORM_130,
    /** Form No. 122, the particulars of salary from a previous employer. */
    FORM_122,
    /** Form No. 123, the particulars of perquisites. */
    FORM_123,
    /**
     * Form No. 168, the annual information statement the department uploads to the e-filing account (Income-tax Rules, 2026
     * r.245; 2025 Act s.510), read from the PDF the portal downloads, saved without its password (W-455b).
     */
    FORM_168,
    /**
     * TRACES' Annual Tax Statement (TDS/TCS credits), read from the plain UTF-8 {@code ^}-delimited Text download (no
     * password; W-455b2).
     */
    TRACES_STATEMENT;

    /** Whether this document type is uploaded as plain UTF-8 text rather than a PDF (W-455b2 C1a). */
    public boolean isPlainText() {
        return this == TRACES_STATEMENT;
    }
}
