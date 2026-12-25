package com.thiru.wealthlens.tax.planning.documents.parser;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.api.CertificateLayout;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.rules.id.CertificateCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.assertj.core.groups.Tuple;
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
                .containsExactly(Tuple.tuple("partA.pan", "ASSESSEE_PAN"));
        assertThat(layout.tables()).extracting(CertificateLayout.PrintedTable::path)
                .containsExactly("partI.deductor", "partI.row", "partVI.collector");
        assertThat(layout.codes()).hasSize(92);
        assertThat(layout.codes()).filteredOn(c -> "392".equals(c.section()))
                .extracting(CertificateLayout.SectionCode::code)
                .containsExactly("1001", "1002", "1003");
        assertThat(layout.finalBookingStatuses()).containsExactly("F", "M");
    }

    @Test
    void codes_whenRule215IsRead_nameTheCertificateEachIsIssuedIn() {
        // When
        CertificateLayout layout = LAW.certificate(TaxYearId.of(2026), CODE).orElseThrow();

        // Then — r.215(1) Table (Income-tax Rules, 2026, pp.1691 – 1692): Sl. 1, Form No. 130, s.392 other than (7) and
        // s.393(1) [Table: Sl. No. 8(iii)]; Sl. 2, Form No. 131, s.392(7) (W-486, W-513)
        Map<String, String> certified = layout.codes().stream().filter(code -> code.certifiedBy().isPresent())
                .collect(Collectors.toMap(CertificateLayout.SectionCode::code, code -> code.certifiedBy().orElseThrow().value()));
        assertThat(certified).containsExactlyInAnyOrderEntriesOf(Map.of("1001", "FORM_130", "1002", "FORM_130", "1003", "FORM_130",
                "1004", "FORM_131", "1032", "FORM_130"));
    }

    @Test
    void layout_inTaxYear2025_26_isAbsent() {
        // Then — D-748: TY 2025-26 documents out of scope
        assertThat(LAW.certificate(TaxYearId.of(2025), CODE)).isEmpty();
    }
}
