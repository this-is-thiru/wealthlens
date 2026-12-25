package com.thiru.wealthlens.tax.engine.rules.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.rules.filing.CertificateSpec;
import com.thiru.wealthlens.tax.engine.rules.filing.CertificateValueKind;
import com.thiru.wealthlens.tax.engine.rules.id.CertificateCode;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.validate.PackValidationException;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** A certificate's layout is read line by line, and a malformed one is refused where it lies (W-126a). */
class CertificateJsonTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String PATH = "forms/itr-forms.json";
    private static final String PROVENANCE = "{\"sourceUrl\": \"https://example.invalid/w-126a\","
            + " \"sourceDescription\": \"Synthetic\", \"accessedOn\": \"2026-11-16\","
            + " \"verificationLevel\": \"UNVERIFIED\", \"whatToCheck\": \"nothing\"}";
    private static final String NAME = "{\"path\": \"partA.name\", \"row\": \"1\", \"label\": \"Name\", \"kind\": \"TEXT\","
            + " \"page\": 1}";

    private static CertificateSpec read(String... fields) {
        return CertificateJson.certificate(MAPPER.readTree(certificate("SYN_1", fields)), PATH);
    }

    private static String certificate(String id, String... fields) {
        return "{\"id\": \"" + id + "\", \"title\": \"Synthetic\", \"parts\": [{\"path\": \"partA\", \"heading\": \"PART A\"}],"
                + " \"fields\": [" + String.join(",", fields) + "], \"provenance\": " + PROVENANCE + "}";
    }

    @Test
    void certificate_whenWellFormed_readsEachLine() {
        // When
        CertificateSpec spec = read(NAME, "{\"path\": \"partA.total\", \"label\": \"Total\", \"kind\": \"AMOUNT\","
                + " \"columns\": [\"Gross Amount\", \"Deductible Amount\"], \"repeating\": true, \"page\": 2}");

        // Then
        assertThat(spec.code()).isEqualTo(new CertificateCode("SYN_1"));
        assertThat(spec.fields().get(0).row()).contains("1");
        assertThat(spec.fields().get(1).row()).isEmpty();
        assertThat(spec.fields().get(1).kind()).isEqualTo(CertificateValueKind.AMOUNT);
        assertThat(spec.fields().get(1).columns()).containsExactly("Gross Amount", "Deductible Amount");
        assertThat(spec.fields().get(1).repeating()).isTrue();
    }

    @Test
    void certificates_whenTheYearHasNone_isEmpty() {
        // When / Then
        assertThat(CertificateJson.certificates(MAPPER.readTree("{\"forms\": []}"), PATH)).isEmpty();
    }

    @Test
    void certificates_whenOneCodeIsDefinedTwice_refuses() {
        // Given
        String twice = "{\"certificates\": [" + certificate("SYN_1", NAME) + "," + certificate("SYN_1", NAME) + "]}";

        // When / Then
        assertThatThrownBy(() -> CertificateJson.certificates(MAPPER.readTree(twice), PATH))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("defines certificate SYN_1 twice");
    }

    @Test
    void certificate_whenAPropertyIsMisspelt_refusesNamingIt() {
        // When / Then
        assertThatThrownBy(() -> read("{\"path\": \"partA.name\", \"lable\": \"Name\", \"label\": \"Name\","
                + " \"kind\": \"TEXT\", \"page\": 1}"))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("unknown property lable");
    }

    @Test
    void certificate_whenANoteIsPresent_readsPastIt() {
        // When / Then
        assertThat(read("{\"_note\": \"why\", \"path\": \"partA.name\", \"label\": \"Name\", \"kind\": \"TEXT\","
                + " \"page\": 1}").fields()).hasSize(1);
    }

    @Test
    void certificate_whenAPathIsNotDotSeparatedWords_refuses() {
        // When / Then
        assertThatThrownBy(() -> read("{\"path\": \"PartA.name\", \"label\": \"Name\", \"kind\": \"TEXT\", \"page\": 1}"))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("path is dot-separated words");
    }

    @Test
    void certificate_whenALineIsInNoDeclaredPart_refuses() {
        // When / Then
        assertThatThrownBy(() -> read("{\"path\": \"partB.name\", \"label\": \"Name\", \"kind\": \"TEXT\", \"page\": 1}"))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("partB.name is in no declared part");
    }

    @Test
    void certificate_whenALineIsDeclaredTwice_refuses() {
        // When / Then
        assertThatThrownBy(() -> read(NAME, NAME))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("declares field partA.name twice");
    }

    @Test
    void certificate_whenAPartIsDeclaredTwice_refuses() {
        // Given
        String twoParts = certificate("SYN_1", NAME).replace("\"parts\": [{\"path\": \"partA\", \"heading\": \"PART A\"}]",
                "\"parts\": [{\"path\": \"partA\", \"heading\": \"PART A\"}, {\"path\": \"partA\", \"heading\": \"PART A\"}]");

        // When / Then
        assertThatThrownBy(() -> CertificateJson.certificate(MAPPER.readTree(twoParts), PATH))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("declares part partA twice");
    }

    @Test
    void certificate_whenALabelIsBlank_refuses() {
        // When / Then
        assertThatThrownBy(() -> read("{\"path\": \"partA.name\", \"label\": \" \", \"kind\": \"TEXT\", \"page\": 1}"))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("label must be a non-empty string");
    }

    @Test
    void certificate_whenAHeadingLineHasColumns_refuses() {
        // When / Then
        assertThatThrownBy(() -> read("{\"path\": \"partA.group\", \"label\": \"Group\", \"kind\": \"NONE\","
                + " \"columns\": [\"Gross Amount\"], \"page\": 1}"))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("is a heading line");
    }

    @Test
    void certificate_whenTheHeadingIsBlank_refuses() {
        // Given
        String blank = certificate("SYN_1", NAME).replace("\"heading\": \"PART A\"", "\"heading\": \"\"");

        // When / Then
        assertThatThrownBy(() -> CertificateJson.certificate(MAPPER.readTree(blank), PATH))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("heading must be a non-empty string");
    }

    @Test
    void certificate_whenThePageIsZero_refuses() {
        // When / Then
        assertThatThrownBy(() -> read("{\"path\": \"partA.name\", \"label\": \"Name\", \"kind\": \"TEXT\", \"page\": 0}"))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("is printed on a page from 1");
    }

    private static final String TOTAL = "{\"path\": \"partA.total\", \"label\": \"Total\", \"kind\": \"AMOUNT\", \"page\": 1}";
    private static final String PART = "{\"path\": \"partA.part\", \"label\": \"Part\", \"kind\": \"AMOUNT\", \"page\": 1}";
    private static final String SPLIT = "{\"path\": \"partA.split\", \"label\": \"Split\", \"kind\": \"AMOUNT\","
            + " \"columns\": [\"Gross Amount\", \"Deductible Amount\"], \"page\": 1}";

    private static CertificateSpec withSum(String sum) {
        String json = certificate("SYN_1", NAME, TOTAL, PART, SPLIT).replace(", \"provenance\"", ", \"identities\": [" + sum + "], \"provenance\"");
        return CertificateJson.certificate(MAPPER.readTree(json), PATH);
    }

    @Test
    void certificate_whenASumIsPrinted_readsItsTargetAndSignedTerms() {
        // When
        CertificateSpec spec = withSum("{\"target\": {\"line\": \"partA.total\"}, \"terms\": [{\"line\": \"partA.part\", \"sign\": 1},"
                + " {\"line\": \"partA.split\", \"column\": \"Deductible Amount\", \"sign\": -1}], \"page\": 2}");

        // Then
        var sum = spec.checks().identities().get(0);
        assertThat(sum.target().line()).isEqualTo("partA.total");
        assertThat(sum.terms()).extracting(term -> term.sign()).containsExactly(1, -1);
        assertThat(sum.terms().get(1).cell().column()).contains("Deductible Amount");
        assertThat(sum.page()).isEqualTo(2);
    }

    @Test
    void certificate_whenASumNamesAnUndeclaredLine_refuses() {
        // When / Then
        assertThatThrownBy(() -> withSum("{\"target\": {\"line\": \"partA.total\"}, \"terms\": [{\"line\": \"partA.none\", \"sign\": 1}],"
                + " \"page\": 1}"))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("partA.none, which it does not declare");
    }

    @Test
    void certificate_whenASumNamesALineThatIsNotAnAmount_refuses() {
        // When / Then
        assertThatThrownBy(() -> withSum("{\"target\": {\"line\": \"partA.total\"}, \"terms\": [{\"line\": \"partA.name\", \"sign\": 1}],"
                + " \"page\": 1}"))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("partA.name, which is not an amount");
    }

    @Test
    void certificate_whenASumOmitsTheColumnOfASplitLine_refuses() {
        // When / Then
        assertThatThrownBy(() -> withSum("{\"target\": {\"line\": \"partA.total\"}, \"terms\": [{\"line\": \"partA.split\", \"sign\": 1}],"
                + " \"page\": 1}"))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("a cell the line does not print");
    }

    @Test
    void certificate_whenASumNamesAColumnTheLineDoesNotPrint_refuses() {
        // When / Then
        assertThatThrownBy(() -> withSum("{\"target\": {\"line\": \"partA.total\"}, \"terms\": [{\"line\": \"partA.split\","
                + " \"column\": \"Qualifying Amount\", \"sign\": 1}], \"page\": 1}"))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("a cell the line does not print");
    }

    @Test
    void certificate_whenATermsSignIsNotPlusOrMinusOne_refuses() {
        // When / Then
        assertThatThrownBy(() -> withSum("{\"target\": {\"line\": \"partA.total\"}, \"terms\": [{\"line\": \"partA.part\", \"sign\": 2}],"
                + " \"page\": 1}"))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("a sign of +1 or -1");
    }

    @Test
    void certificate_whenASumNamesItsTargetAmongItsTerms_refuses() {
        // When / Then
        assertThatThrownBy(() -> withSum("{\"target\": {\"line\": \"partA.total\"}, \"terms\": [{\"line\": \"partA.total\", \"sign\": 1}],"
                + " \"page\": 1}"))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("names partA.total twice");
    }

    @Test
    void certificate_whenATargetCarriesASign_refusesTheProperty() {
        // When / Then
        assertThatThrownBy(() -> withSum("{\"target\": {\"line\": \"partA.total\", \"sign\": 1}, \"terms\": [{\"line\": \"partA.part\","
                + " \"sign\": 1}], \"page\": 1}"))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("unknown property sign");
    }

    private static final String COLUMNS = "[{\"heading\": \"Sl. No.\", \"key\": \"serial\", \"kind\": \"TEXT\"},"
            + " {\"heading\": \"Amount paid\", \"key\": \"paid\", \"kind\": \"AMOUNT\"},"
            + " {\"heading\": \"Rate\", \"key\": \"rate\", \"kind\": \"TEXT\"},"
            + " {\"heading\": \"Code\", \"key\": \"code\", \"kind\": \"TEXT\", \"group\": \"Number (CIN)\"},"
            + " {\"heading\": \"Date\", \"key\": \"date\", \"kind\": \"TEXT\", \"group\": \"Number (CIN)\"}]";

    private static String table(String path, String columns, String cells) {
        return "{\"path\": \"" + path + "\", \"title\": [\"I. Details\", \"(The deductor)\"], \"columns\": " + columns
                + ", \"total\": {\"label\": \"Total\", \"cells\": " + cells + "}, \"page\": 3}";
    }

    private static CertificateSpec withTables(String... tables) {
        String json = certificate("SYN_1", NAME).replace(", \"provenance\"", ", \"tables\": [" + String.join(",", tables) + "], \"provenance\"");
        return CertificateJson.certificate(MAPPER.readTree(json), PATH);
    }

    private static final String CELLS = "[{\"columns\": [\"paid\", \"rate\"]}, {\"columns\": [\"code\"]}]";

    @Test
    void certificate_whenATableIsPrinted_readsItsTitleColumnsAndTotal() {
        // When
        var table = withTables(table("partA.summary", COLUMNS, CELLS)).tables().get(0);

        // Then
        assertThat(table.path()).isEqualTo("partA.summary");
        assertThat(table.title()).containsExactly("I. Details", "(The deductor)");
        assertThat(table.columns()).extracting(column -> column.key()).containsExactly("serial", "paid", "rate", "code", "date");
        assertThat(table.columns().get(1).kind()).isEqualTo(CertificateValueKind.AMOUNT);
        assertThat(table.columns().get(0).group()).isEmpty();
        assertThat(table.columns().get(3).group()).contains("Number (CIN)");
        assertThat(table.total().orElseThrow().label()).isEqualTo("Total");
        assertThat(table.total().orElseThrow().cells()).containsExactly(List.of("paid", "rate"), List.of("code"));
        assertThat(table.page()).isEqualTo(3);
    }

    @Test
    void certificate_whenATableNamesAColumnKeyTwice_refuses() {
        // When / Then
        assertThatThrownBy(() -> withTables(table("partA.summary", COLUMNS.replace("\"key\": \"rate\"", "\"key\": \"paid\""),
                "[{\"columns\": [\"code\"]}]")))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("names a column key twice");
    }

    @Test
    void certificate_whenATotalNamesAColumnTheTableLacks_refuses() {
        // When / Then
        assertThatThrownBy(() -> withTables(table("partA.summary", COLUMNS, "[{\"columns\": [\"tax\"]}]")))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("names column tax, which it lacks or names twice");
    }

    @Test
    void certificate_whenATotalNamesAColumnInTwoCells_refuses() {
        // When / Then
        assertThatThrownBy(() -> withTables(table("partA.summary", COLUMNS, "[{\"columns\": [\"paid\"]}, {\"columns\": [\"paid\"]}]")))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("names column paid, which it lacks or names twice");
    }

    @Test
    void certificate_whenATotalMergesColumnsThatAreNotSideBySide_refuses() {
        // When / Then
        assertThatThrownBy(() -> withTables(table("partA.summary", COLUMNS, "[{\"columns\": [\"paid\", \"code\"]}]")))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("columns that are not side by side");
    }

    @Test
    void certificate_whenAGroupIsPrintedOverOneColumn_refuses() {
        // When / Then
        assertThatThrownBy(() -> withTables(table("partA.summary", COLUMNS.replace(", \"group\": \"Number (CIN)\"}]", "}]"), CELLS)))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("is printed over one column");
    }

    @Test
    void certificate_whenAGroupsColumnsAreApart_refuses() {
        // Given — the group printed over "Sl. No." and "Amount paid", and again over "Code" and "Date", with "Rate" between
        String apart = COLUMNS.replace("\"key\": \"serial\", \"kind\": \"TEXT\"}",
                "\"key\": \"serial\", \"kind\": \"TEXT\", \"group\": \"Number (CIN)\"}").replace("\"key\": \"paid\", \"kind\": \"AMOUNT\"}",
                "\"key\": \"paid\", \"kind\": \"AMOUNT\", \"group\": \"Number (CIN)\"}");

        // When / Then
        assertThatThrownBy(() -> withTables(table("partA.summary", apart, CELLS)))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("is printed over columns apart");
    }

    @Test
    void certificate_whenAColumnHoldsNoValue_refuses() {
        // When / Then
        assertThatThrownBy(() -> withTables(table("partA.summary", COLUMNS.replace("\"kind\": \"AMOUNT\"", "\"kind\": \"NONE\""), CELLS)))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("NONE is a heading line's kind");
    }

    @Test
    void certificate_whenAColumnKeyIsNotOneCamelCaseWord_refuses() {
        // When / Then
        assertThatThrownBy(() -> withTables(table("partA.summary", COLUMNS.replace("\"key\": \"date\"", "\"key\": \"paid/credited\""),
                CELLS)))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("key is one word in camel case: paid/credited");
    }

    @Test
    void certificate_whenATableIsInNoDeclaredPart_refuses() {
        // When / Then
        assertThatThrownBy(() -> withTables(table("partB.summary", COLUMNS, CELLS)))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("table partB.summary is in no declared part");
    }

    @Test
    void certificate_whenATableSharesALinesPath_refuses() {
        // When / Then
        assertThatThrownBy(() -> withTables(table("partA.name", COLUMNS, CELLS)))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("declares table partA.name twice");
    }

    @Test
    void certificate_whenATableHasABlankTitleLine_refuses() {
        // When / Then
        assertThatThrownBy(() -> withTables(table("partA.summary", COLUMNS, CELLS).replace("\"(The deductor)\"", "\" \"")))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("needs its printed title or none");
    }

    @Test
    void certificate_whenATableHasNoTitleTotalOrCaptions_readsItAsAOneRowTableFoundByItsHeadings() {
        // Given — a row of Form 16's Part A boxes (W-126e3a, D-745 C1a)
        String boxes = "{\"path\": \"partA.certificate\", \"columns\": [{\"heading\": \"Certificate No.\", \"key\": \"certificateNo\","
                + " \"kind\": \"TEXT\"}], \"page\": 28}";

        // When
        var table = withTables(boxes).tables().get(0);

        // Then
        assertThat(table.title()).isEmpty();
        assertThat(table.total()).isEmpty();
        assertThat(table.columns().get(0).captions()).isEmpty();
    }

    @Test
    void certificate_whenAColumnPrintsCaptions_readsThemInOrder() {
        // Given
        String columns = "[{\"heading\": \"CIT (TDS)\", \"key\": \"citTds\", \"kind\": \"TEXT\","
                + " \"captions\": [\"Address\", \"City\", \"Pin Code\"]}]";

        // When
        var table = withTables("{\"path\": \"partA.period\", \"columns\": " + columns + ", \"page\": 28}").tables().get(0);

        // Then
        assertThat(table.columns().get(0).captions()).containsExactly("Address", "City", "Pin Code");
    }

    @Test
    void certificate_whenATotalCellIsMisspelt_refusesNamingIt() {
        // When / Then
        assertThatThrownBy(() -> withTables(table("partA.summary", COLUMNS, "[{\"colums\": [\"paid\"], \"columns\": [\"paid\"]}]")))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("unknown property colums");
    }

    @Test
    void certificate_whenTheCodeIsLowerCase_refuses() {
        // When / Then
        assertThatThrownBy(() -> CertificateJson.certificate(MAPPER.readTree(certificate("form_130", NAME)), PATH))
                .isInstanceOf(PackValidationException.class).hasMessageContaining("CertificateCode");
    }

    @Test
    void certificate_whenAgreementsArePrinted_readsThemAndRefusesAnUnknownKey() {
        // Given — a table whose Total is over the AMOUNT column "paid", agreeing with itself is refused, so two Totals
        String twoTables = table("partA.summary", COLUMNS, CELLS) + "," + table("partA.other", COLUMNS, CELLS);
        String agreement = "{\"printed\": \"partA.summary.total.paid\", \"near\": \"partA.other.total.paid\", \"tolerance\": \"10\","
                + " \"basis\": \"DR 06 G5.2\"}";
        String json = certificate("SYN_1", NAME).replace(", \"provenance\"", ", \"tables\": [" + twoTables + "], \"agreements\": ["
                + agreement + "], \"provenance\"");

        // When
        var spec = CertificateJson.certificate(MAPPER.readTree(json), PATH);

        // Then
        assertThat(spec.checks().agreements()).singleElement().satisfies(read -> {
            assertThat(read.printed()).isEqualTo("partA.summary.total.paid");
            assertThat(read.tolerance()).isEqualTo(Money.TEN);
            assertThat(read.basis()).isEqualTo("DR 06 G5.2");
        });
        assertThatThrownBy(() -> CertificateJson.certificate(MAPPER.readTree(json.replace("\"basis\"", "\"basys\"")), PATH))
                .isInstanceOf(PackValidationException.class);
    }
}
