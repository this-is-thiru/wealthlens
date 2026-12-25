package com.thiru.wealthlens.tax.planning.documents.parser;

import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.rules.id.CertificateCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.documents.ingest.DocumentType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Reads a Form No. 168, the annual information statement (Income-tax Rules, 2026 r.245), from the PDF the portal downloads,
 * against its year's layout ({@link StatementReading}; W-455b): the PAN of Part A and every item of Part B as printed, its
 * information code passed through as printed; no meaning is given to it here (W-455c).
 */
@Component
@RequiredArgsConstructor
public class Form168Parser implements DocumentParser {

    private final TaxLaw taxLaw;
    private final IsolatedPdfRead reader;

    @Override
    public DocumentType reads() {
        return DocumentType.FORM_168;
    }

    @Override
    public String id() {
        return "form-168";
    }

    @Override
    public String version() {
        return "1";
    }

    /** @throws IllegalArgumentException where no pack ships for {@code year} — the upload refuses such a year first */
    @Override
    public DocumentReading read(DocumentContent content, TaxYearId year) {
        return StatementReading.read(content, year, taxLaw.certificate(year, new CertificateCode(reads().name())), "Form No. 168",
                reader);
    }
}
