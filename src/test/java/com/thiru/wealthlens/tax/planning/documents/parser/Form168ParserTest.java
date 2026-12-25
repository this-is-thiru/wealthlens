package com.thiru.wealthlens.tax.planning.documents.parser;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.api.CertificateLayout;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.rules.id.CertificateCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.planning.documents.ingest.ExtractedField;
import com.thiru.wealthlens.tax.planning.documents.ingest.ExtractedValue;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParseOutcome;
import com.thiru.wealthlens.tax.planning.documents.store.DocumentSettings;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * The AIS, Form No. 168, read from a synthetic statement laid out as the portal's PDF is (W-455b): Part A's PAN, every item of
 * Part B with its detail, the part tables, and nothing of the name, address or furniture kept. Expected values are the
 * fixture's own, by hand.
 */
class Form168ParserTest {

    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks",
            Set.of(TaxYearId.of(2025), TaxYearId.of(2026))));
    private static final TaxYearId YEAR = TaxYearId.of(2026);
    private static final CertificateLayout LAYOUT = LAW.certificate(YEAR, new CertificateCode("FORM_168")).orElseThrow();
    private static final Form168Parser PARSER = new Form168Parser(LAW,
            IsolatedPdfRead.of(new DocumentSettings.Isolation(256, 30, Duration.ofSeconds(10), 16_777_216), Duration.ofSeconds(30)));
    private static final String NAME = "ASHA RAO";
    private static final String ADDRESS = "12, MG ROAD, PUNE 411001";

    private static StatementFixture partA() {
        return new StatementFixture(LAYOUT).line("Annual Information Statement (AIS - Form 168) Tax Year (T.Y.) 2026-27")
                .line("Part A - General Information")
                .labels(List.of("Permanent Account Number (PAN)", "Aadhaar Number", "Name of Assessee"),
                        List.of("ABCDE1234F", "XXXX XXXX 1234", NAME))
                .labels(List.of("Date of Birth", "Mobile Number", "E-mail Address"), List.of("01/01/1980", "98XXXXXX10", "a@example.in"))
                .labels(List.of("Address"), List.of(ADDRESS))
                .line("Annual Information Statement (Part B)").line("(All amount values are in INR)");
    }

    private static StatementFixture partB1(StatementFixture statement) {
        return statement.line("Part B1-Information relating to tax deducted or collected at source").line("Salary")
                .table("partB.item", List.of(List.of("1", "TDS-392", "Salary received (Section 392)",
                        "EMPLOYER ONE PRIVATE LIMITED (MUMA12345B)", "2", "1,20,000")))
                .table("partB.detail.tds", List.of(List.of("1", "Q1", "30/06/2026", "60,000", "6,000", "6,000", "Active"),
                        List.of("2", "Q2", "30/09/2026", "60,000", "6,000", "6,000", "Active")))
                .line("Dividend")
                .table("partB.item", List.of(List.of("2", "TDS-393(1)[Table:<br/>S.No. 7]", "Dividend", "ACME LIMITED (PNEA12345C)", "1",
                        "450")))
                .table("partB.detail.tds", List.of(List.of("1", "Q2", "15/08/2026", "450", "0", "0", "Active")));
    }

    private static StatementFixture rest(StatementFixture statement) {
        return statement.line("Part B2-Information relating to specified financial transaction (SFT)")
                .table("partB.item", List.of()).line("No Transactions Present")
                .line("Part B7-Any other information in relation to sub-rule (2) of rule 114-I")
                .table("partB.item", List.of()).line("No Transactions Present")
                .line("Part B3-Information relating to payment of taxes")
                .table("partB3.payments", List.of(List.of("1", "2026-27", "Income Tax (Other than<br/>Companies)", "Self Assessment",
                        "10,000", "0", "0", "0", "10,000", "0510308", "15/09/2026", "00012", "0510308150920260001")))
                .line("Part B4-Information relating to demand and refund").line("Refund")
                .table("partB4.refunds", List.of(List.of("1", "2025-26", "ECS", "Income tax", "2,340", "20/07/2026")))
                .line("PAN Name Tax Year (T.Y.)").line("ABCDE1234F " + NAME + " 2026-27")
                .line("Download ID : ABCDE1234F-0001 Generation Date : 05/12/2026, Page 1 of 1");
    }

    private static Map<String, ExtractedField> byPath(DocumentReading reading) {
        return reading.extractedFields().stream().collect(Collectors.toMap(ExtractedField::fieldPath, Function.identity()));
    }

    private static Optional<ExtractedValue> text(String text) {
        return Optional.of(new ExtractedValue.TextRead(text));
    }

    private static Optional<ExtractedValue> rupees(String amount) {
        return Optional.of(new ExtractedValue.MoneyRead(Money.of(amount)));
    }

    @Test
    void read_whenAWholeStatement_readsThePanAndEveryItemWithItsDetail() throws Exception {
        // Given
        byte[] pdf = rest(partB1(partA())).pdf();

        // When
        DocumentReading reading = PARSER.read(new DocumentContent(pdf), YEAR);

        // Then
        assertThat(reading.parserNotes()).isEmpty();
        assertThat(reading.unmappedText()).isEmpty();
        assertThat(reading.outcome()).isEqualTo(ParseOutcome.SUCCESS);
        Map<String, ExtractedField> fields = byPath(reading);
        assertThat(fields.get("partA.pan").interpretedValue()).isEqualTo(text("ABCDE1234F"));
        assertThat(fields.get("partB1.item1.category").interpretedValue()).isEqualTo(text("Salary"));
        assertThat(fields.get("partB1.item1.row1.informationCode").interpretedValue()).isEqualTo(text("TDS-392"));
        assertThat(fields.get("partB1.item1.row1.informationDescription").interpretedValue())
                .isEqualTo(text("Salary received (Section 392)"));
        assertThat(fields.get("partB1.item1.row1.informationSource").interpretedValue())
                .isEqualTo(text("EMPLOYER ONE PRIVATE LIMITED (MUMA12345B)"));
        assertThat(fields.get("partB1.item1.row1.count").interpretedValue()).isEqualTo(text("2"));
        assertThat(fields.get("partB1.item1.row1.amount").interpretedValue()).isEqualTo(rupees("120000"));
        assertThat(fields.get("partB1.item1.detail.row1.quarter").interpretedValue()).isEqualTo(text("Q1"));
        assertThat(fields.get("partB1.item1.detail.row2.tdsDeducted").interpretedValue()).isEqualTo(rupees("6000"));
        assertThat(fields.get("partB1.item1.detail.row2.status").interpretedValue()).isEqualTo(text("Active"));
        assertThat(fields.get("partB1.item2.category").interpretedValue()).isEqualTo(text("Dividend"));
        assertThat(fields.get("partB1.item2.row1.amount").interpretedValue()).isEqualTo(rupees("450"));
        assertThat(fields.get("partB1.item2.detail.row1.amountPaid").interpretedValue()).isEqualTo(rupees("450"));
        assertThat(fields.get("partB3.payments.row1.majorHead").interpretedValue()).isEqualTo(text("Income Tax (Other than Companies)"));
        assertThat(fields.get("partB3.payments.row1.total").interpretedValue()).isEqualTo(rupees("10000"));
        assertThat(fields.get("partB3.payments.row1.challanIdentificationNumber").interpretedValue())
                .isEqualTo(text("0510308150920260001"));
        assertThat(fields.get("partB4.refunds.row1.refundAmount").interpretedValue()).isEqualTo(rupees("2340"));
        assertThat(fields.keySet()).noneMatch(path -> path.startsWith("partB2.") || path.startsWith("partB7."));
    }

    @Test
    void read_whenACodeWrapsOntoTheNextLine_joinsItAsPrinted() throws Exception {
        // Given — row 22: "TDS-393(1)[Table:" on one line, "S.No. 7]" on the next
        byte[] pdf = rest(partB1(partA())).pdf();

        // When
        Map<String, ExtractedField> fields = byPath(PARSER.read(new DocumentContent(pdf), YEAR));

        // Then
        assertThat(fields.get("partB1.item2.row1.informationCode").interpretedValue()).isEqualTo(text("TDS-393(1)[Table: S.No. 7]"));
    }

    @Test
    void read_whenPartAPrintsTheNameAndAddressAndThePageRepeatsThem_keepsNeither() throws Exception {
        // Given
        byte[] pdf = rest(partB1(partA())).pdf();

        // When
        DocumentReading reading = PARSER.read(new DocumentContent(pdf), YEAR);

        // Then — W-455 C3a: of Part A only the PAN; the furniture's PAN-and-name line is not a data row
        assertThat(reading.extractedFields()).allSatisfy(field -> assertThat(field.rawText().orElse(""))
                .doesNotContain("ASHA").doesNotContain("PUNE").doesNotContain("1980"));
        assertThat(reading.unmappedText()).allSatisfy(line -> assertThat(line).doesNotContain("ASHA").doesNotContain("PUNE"));
        assertThat(reading.extractedFields()).filteredOn(field -> field.fieldPath().startsWith("partA."))
                .extracting(ExtractedField::fieldPath).containsExactly("partA.pan");
    }

    @Test
    void read_whenADetailTableIsOneTheLayoutDoesNotPrint_keepsItsRowsUnmappedAndReadsPartial() throws Exception {
        // Given — an Annexure II header the layout does not hold (row 34)
        StatementFixture statement = partA().line("Part B1-Information relating to tax deducted or collected at source").line("Salary")
                .table("partB.item", List.of(List.of("1", "TDS-392", "Salary received (Section 392)", "EMPLOYER ONE (MUMA12345B)", "1",
                        "1,20,000")))
                .table(List.of("SR. NO.", "EMPLOYMENT START DATE", "GROSS SALARY"), List.of(List.of("1", "01/04/2026", "1,20,000")));

        // When
        DocumentReading reading = PARSER.read(new DocumentContent(rest(statement).pdf()), YEAR);

        // Then
        assertThat(reading.outcome()).isEqualTo(ParseOutcome.PARTIAL);
        assertThat(reading.unmappedText()).containsExactly("1 01/04/2026 1,20,000");
        assertThat(reading.parserNotes()).anySatisfy(note -> assertThat(note).startsWith("Not read: a table headed \"SR. NO."));
        assertThat(byPath(reading)).containsKey("partB1.item1.row1.amount").doesNotContainKey("partB1.item1.detail.row1.grossSalary");
    }

    @Test
    void read_whenNotAnAis_failsNamingTheMissingHeading() throws Exception {
        // Given
        byte[] pdf = new StatementFixture(LAYOUT).line("Form No. 130").line("PART A").pdf();

        // When
        DocumentReading reading = PARSER.read(new DocumentContent(pdf), YEAR);

        // Then
        assertThat(reading.outcome()).isEqualTo(ParseOutcome.FAILED);
        assertThat(reading.parserNotes()).containsExactly("Not a Form No. 168: no Part A - General Information");
    }

    @Test
    void read_whenTheYearPrescribesNoForm168_failsNamingTheYear() throws Exception {
        // Given — r.245 is TY 2026-27's law; TY 2025-26's pack holds no FORM_168
        byte[] pdf = rest(partB1(partA())).pdf();

        // When
        DocumentReading reading = PARSER.read(new DocumentContent(pdf), TaxYearId.of(2025));

        // Then
        assertThat(reading.outcome()).isEqualTo(ParseOutcome.FAILED);
        assertThat(reading.parserNotes()).containsExactly("No Form No. 168 layout is in force in " + TaxYearId.of(2025).label());
    }

    @Test
    void read_whenThePdfHasAPassword_failsAskingForItWithout() throws Exception {
        // Given
        byte[] pdf = CertificateFixture.withPassword("password-aes.pdf");

        // When
        DocumentReading reading = PARSER.read(new DocumentContent(pdf), YEAR);

        // Then
        assertThat(reading.outcome()).isEqualTo(ParseOutcome.FAILED);
        assertThat(reading.parserNotes()).containsExactly("The PDF is protected by a password: upload it without one (a password is never kept)");
    }

    @Test
    void read_whenADataRowPrintsRightAfterADetailTable_isPartialKeepingTheRowUnread() throws Exception {
        // Given — "9 Remarks 5,000" directly under item 2's one-row detail table: serial number and quarter of its 7 columns
        // (W-530, D-1304)
        byte[] pdf = rest(partB1(partA()).line("9 Remarks 5,000")).pdf();

        // When
        DocumentReading reading = PARSER.read(new DocumentContent(pdf), YEAR);

        // Then — not read as detail row 2 but kept as unread text, so the reading is partial
        assertThat(byPath(reading)).containsKey("partB1.item2.detail.row1.status");
        assertThat(reading.extractedFields()).noneMatch(field -> field.fieldPath().startsWith("partB1.item2.detail.row2."));
        assertThat(reading.unmappedText()).containsExactly("9 Remarks 5,000");
        assertThat(reading.outcome()).isEqualTo(ParseOutcome.PARTIAL);
    }

    @Test
    void read_whenADataRowPrintsUnderNoTable_isPartialKeepingTheRow() throws Exception {
        // Given — a whole statement, and after Part B1's tables a note ending the last table, then a row no table heads (W-499)
        byte[] pdf = rest(partB1(partA()).line("Remarks overleaf").line("9 Remarks 5,000")).pdf();

        // When
        DocumentReading reading = PARSER.read(new DocumentContent(pdf), YEAR);

        // Then — nothing is missing and no note is written, so only the unread row makes the reading partial
        assertThat(reading.parserNotes()).isEmpty();
        assertThat(reading.unmappedText()).containsExactly("9 Remarks 5,000");
        assertThat(reading.outcome()).isEqualTo(ParseOutcome.PARTIAL);
    }

}
