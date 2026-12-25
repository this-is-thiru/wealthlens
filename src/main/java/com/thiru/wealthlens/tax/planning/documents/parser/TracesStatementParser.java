package com.thiru.wealthlens.tax.planning.documents.parser;

import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.rules.id.CertificateCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.documents.ingest.DocumentType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Reads TRACES' Annual Tax Statement ({@code ^}-delimited UTF-8 Text download, no password; W-455b2 C3a) against its year's
 * layout ({@link DelimitedReading}): Part A's PAN, Part I deductors and transactions, Part VI collectors, with data rows of
 * other parts kept as unmapped text. No PDF read and no child process.
 */
@Component
@RequiredArgsConstructor
public class TracesStatementParser implements DocumentParser {

    private final TaxLaw taxLaw;

    @Override
    public DocumentType reads() {
        return DocumentType.TRACES_STATEMENT;
    }

    @Override
    public String id() {
        return "traces-statement";
    }

    @Override
    public String version() {
        return "1";
    }

    @Override
    public DocumentReading read(DocumentContent content, TaxYearId year) {
        return DelimitedReading.read(content, year, taxLaw.certificate(year, new CertificateCode(reads().name())),
                "Annual Tax Statement");
    }
}
