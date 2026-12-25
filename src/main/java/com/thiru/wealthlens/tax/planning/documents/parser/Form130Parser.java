package com.thiru.wealthlens.tax.planning.documents.parser;

import com.thiru.wealthlens.tax.engine.api.CertificateLayout;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.rules.id.CertificateCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.documents.ingest.DocumentType;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Reads a Form No. 130, the employer's certificate under the Income-tax Rules, 2026, against its year's layout
 * ({@link CertificateReading}; W-126a – W-127b).
 */
@Component
@RequiredArgsConstructor
public class Form130Parser implements DocumentParser {

    private final TaxLaw taxLaw;
    private final IsolatedPdfRead reader;

    @Override
    public DocumentType reads() {
        return DocumentType.FORM_130;
    }

    @Override
    public String id() {
        return "form-130";
    }

    @Override
    public String version() {
        return "4";
    }

    /** @throws IllegalArgumentException where no pack ships for {@code year} — the upload refuses such a year first */
    @Override
    public DocumentReading read(DocumentContent content, TaxYearId year) {
        Optional<CertificateLayout> layout = taxLaw.certificate(year, new CertificateCode(reads().name()));
        return CertificateReading.read(content, year, layout, layout.map(found -> taxLaw.salaryCertificateLaw(year)), "Form No. 130",
                reader);
    }
}
