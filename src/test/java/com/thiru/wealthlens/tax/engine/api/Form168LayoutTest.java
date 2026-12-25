package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.api.CertificateLayout.PartHeading;
import com.thiru.wealthlens.tax.engine.api.CertificateLayout.PrintedColumn;
import com.thiru.wealthlens.tax.engine.api.CertificateLayout.PrintedTable;
import com.thiru.wealthlens.tax.engine.rules.id.CertificateCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Form No. 168's layout as the shipped packs hold it (W-455b), against the headings copied from the portal's TY 2026-27 AIS PDF
 * in {@code docs/taxplanning-build/sources/2026-12-04-ais-import.md} rows 31 – 35 — the Gazette (p.2429) prints no columns.
 */
class Form168LayoutTest {

    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks",
            Set.of(TaxYearId.of(2025), TaxYearId.of(2026))));
    private static final CertificateCode FORM_168 = new CertificateCode("FORM_168");
    private static final CertificateLayout LAYOUT = LAW.certificate(TaxYearId.of(2026), FORM_168).orElseThrow();

    private static List<String> headings(String table) {
        return LAYOUT.tables().stream().filter(printed -> printed.path().equals(table)).findFirst().orElseThrow().columns().stream()
                .map(PrintedColumn::heading).toList();
    }

    @Test
    void certificate_whenTaxYear2025_26_holdsNoForm168() {
        // When / Then — r.245 is the Income-tax Rules, 2026's, in force from TY 2026-27
        assertThat(LAW.certificate(TaxYearId.of(2025), FORM_168)).isEmpty();
    }

    @Test
    void certificate_whenTaxYear2026_27_printsThePartHeadingsAsTheAisDoes() {
        // When / Then — row 31, in printed order (B7 before B3), the Part B banner declaring the tables every part shares
        assertThat(LAYOUT.parts()).extracting(PartHeading::heading).containsExactly(
                "Part A - General Information",
                "Annual Information Statement (Part B)",
                "Part B1-Information relating to tax deducted or collected at source",
                "Part B2-Information relating to specified financial transaction (SFT)",
                "Part B7-Any other information in relation to sub-rule (2) of rule 114-I",
                "Part B3-Information relating to payment of taxes",
                "Part B4-Information relating to demand and refund");
    }

    @Test
    void certificate_whenTaxYear2026_27_readsOnlyThePanOfPartAAsTheAssesseesPan() {
        // When / Then — row 32's label; W-455 C3a: nothing else of Part A
        assertThat(LAYOUT.lines()).singleElement().satisfies(line -> {
            assertThat(line.path()).isEqualTo("partA.pan");
            assertThat(line.label()).isEqualTo("Permanent Account Number (PAN)");
            assertThat(line.fact()).contains("ASSESSEE_PAN");
        });
    }

    @Test
    void certificate_whenTaxYear2026_27_printsTheItemDetailAndPartTablesAsTheAisDoes() {
        // When / Then — rows 33, 34 and 35, word for word
        assertThat(headings("partB.item")).containsExactly("SR. NO.", "INFORMATION CODE", "INFORMATION DESCRIPTION",
                "INFORMATION SOURCE", "COUNT", "AMOUNT");
        assertThat(headings("partB.detail.tds")).containsExactly("SR. NO.", "QUARTER", "DATE OF PAYMENT/CREDIT",
                "AMOUNT PAID/CREDITED", "TDS DEDUCTED", "TDS DEPOSITED", "STATUS");
        assertThat(headings("partB.detail.mutualFunds")).containsExactly("SR. NO.", "QUARTER", "CLIENT ID", "AMC NAME (CODE)",
                "HOLDER FLAG", "TOTAL PURCHASE AMOUNT", "TOTAL SALES VALUE", "STATUS");
        assertThat(headings("partB4.refunds")).containsExactly("SR. NO.", "FINANCIAL YEAR", "MODE", "NATURE OF REFUND",
                "REFUND AMOUNT", "DATE OF PAYMENT");
        assertThat(headings("partB3.payments")).containsExactly("SR. NO.", "FINANCIAL YEAR", "MAJOR HEAD", "MINOR HEAD", "TAX (A)",
                "SURCHARGE (B)", "EDUCATION CESS (C)", "OTHERS (D)", "TOTAL (A+B+C +D)", "BSR CODE", "DATE OF DEPOSIT",
                "CHALLAN SERIAL NUMBER", "CHALLAN IDENTIFICATION NUMBER");
        assertThat(LAYOUT.tables()).extracting(PrintedTable::totalLabel).allMatch(Optional::isEmpty);
    }
}
