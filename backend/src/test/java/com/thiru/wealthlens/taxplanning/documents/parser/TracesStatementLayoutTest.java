package com.thiru.wealthlens.taxplanning.documents.parser;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.taxengine.api.CertificateLayout;
import com.thiru.wealthlens.taxengine.api.TaxLaw;
import com.thiru.wealthlens.taxengine.rules.id.CertificateCode;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.timeline.ShippedRulePacks;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@code TRACES_STATEMENT.json} against the TY 2026-27 TRACES Text structure recorded in
 * {@code sources/2026-12-04-ais-import.md} rows 24 – 28, 39 – 44 (W-455b2).
 */
class TracesStatementLayoutTest {

    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks",
            Set.of(TaxYearId.of(2025), TaxYearId.of(2026))));
    private static final CertificateCode CODE = new CertificateCode("TRACES_STATEMENT");

    @Test
    void layout_inTaxYear2026_27_declaresPanPartIAndPartVI() {
        // When
        CertificateLayout layout = LAW.certificate(TaxYearId.of(2026), CODE).orElseThrow();

        // Then
        assertThat(layout.title()).isEqualTo("Annual Tax Statement");
        assertThat(layout.parts()).extracting(CertificateLayout.PartHeading::path)
                .containsExactly("partA", "partI", "partVI");
        assertThat(layout.lines()).extracting(CertificateLayout.PrintedLine::path,
                line -> line.fact().orElse(""))
                .containsExactly(org.assertj.core.groups.Tuple.tuple("partA.pan", "ASSESSEE_PAN"));
        assertThat(layout.tables()).extracting(CertificateLayout.PrintedTable::path)
                .containsExactly("partI.deductor", "partI.row", "partVI.collector");
        assertThat(layout.codes()).hasSize(92);
        assertThat(layout.codes()).filteredOn(c -> "392".equals(c.section()))
                .extracting(CertificateLayout.SectionCode::code)
                .containsExactly("1001", "1002", "1003");
        assertThat(layout.finalBookingStatuses()).containsExactly("F", "M");
    }

    @Test
    void layout_inTaxYear2025_26_isAbsent() {
        // Then — D-748: TY 2025-26 documents out of scope
        assertThat(LAW.certificate(TaxYearId.of(2025), CODE)).isEmpty();
    }
}
