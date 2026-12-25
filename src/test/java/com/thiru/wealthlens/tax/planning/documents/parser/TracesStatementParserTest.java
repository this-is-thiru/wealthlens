package com.thiru.wealthlens.tax.planning.documents.parser;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.planning.documents.ingest.ExtractedField;
import com.thiru.wealthlens.tax.planning.documents.ingest.ExtractedValue;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParseOutcome;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * TRACES Annual Tax Statement parser tests on synthetic {@code ^}-delimited UTF-8 fixtures (W-455b2): no real name, TAN, or
 * PAN. Expected values match {@code plans/W-455b2.md (tag docs-history-m6)} by hand.
 */
class TracesStatementParserTest {

    private static final TaxYearId YEAR = TaxYearId.of(2026);
    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks",
            Set.of(TaxYearId.of(2025), YEAR)));
    private static final TracesStatementParser PARSER = new TracesStatementParser(LAW);

    private static final String HEADER = """
            ^Annual Tax Statement^
            File Creation Date^Permanent Account Number (PAN)^Current Status of PAN^Tax Year^Name of Assessee^Address of Assessee^
            05-Dec-2026^ABCDE1234F^Active^2026-27^ASHA RAO^12 MG ROAD PUNE^

            ^Summary for TY^TDS^TCS^Total TDS/TCS Demand Outstanding^TDS/TCS Refund Issued^
            2026-27^₹20,000.00^₹0.00^₹0.00^₹0.00
            """;

    private static final String PART_I = """
            ^PART I - Details of Tax Deducted at Source^
            S.No.^Name of Deductor^TAN of Deductor^PAN of Deductor(If Available)^Total Amount Paid / Credited(₹)^Total Tax Deducted(₹)^Total TDS Deposited(₹)
            1^ACME PRIVATE LIMITED^MUMA12345B^-^2,00,000.00^20,000.00^20,000.00^
            ^S.No.^Section Code^Transaction Date^Status of Booking*^Date of Booking^Remarks**^Amount Paid / Credited(₹)^Tax Deducted(₹)^TDS Deposited(₹)
            ^1.1^1002^30-Jun-2026^U^15-Jul-2026^-^1,00,000.00^10,000.00^10,000.00^
            ^1.2^1002^30-Sep-2026^F^15-Oct-2026^-^1,00,000.00^10,000.00^10,000.00^
            Gross Total(₹)^^^^^^2,00,000.00^20,000.00^20,000.00
            """;

    private static final String EMPTY_PART_VI = """
            ^PART VI - Details of Tax Collected at Source^
            S.No.^Name of Collector^TAN of Collector^^^^^PAN of Collector(If Available)^Total Amount Received / Debited(₹)^Total Tax Collected(₹)^Total TCS Deposited(₹)
            ^^^*********** No Transactions Present **********^
            """;

    private static Map<String, ExtractedField> byPath(DocumentReading reading) {
        return reading.extractedFields().stream().collect(Collectors.toMap(ExtractedField::fieldPath, Function.identity()));
    }

    private static Optional<ExtractedValue> text(String value) {
        return Optional.of(new ExtractedValue.TextRead(value));
    }

    private static Optional<ExtractedValue> rupees(String amount) {
        return Optional.of(new ExtractedValue.MoneyRead(Money.of(amount)));
    }

    @Test
    void read_whenSyntheticPartIStatement_readsPanDeductorTransactionsAndDropsNameAddress() {
        // Given
        String file = HEADER + "\n" + PART_I + "\n" + EMPTY_PART_VI + "\n* Footnote line\n";

        // When
        DocumentReading reading = PARSER.read(new DocumentContent(file.getBytes(StandardCharsets.UTF_8)), YEAR);

        // Then
        assertThat(reading.outcome()).isEqualTo(ParseOutcome.SUCCESS);
        assertThat(reading.unmappedText()).isEmpty();
        assertThat(reading.parserNotes()).isEmpty();
        Map<String, ExtractedField> fields = byPath(reading);
        assertThat(fields.get("partA.pan").interpretedValue()).isEqualTo(text("ABCDE1234F"));
        assertThat(fields.get("partI.deductor1.tanOfDeductor").interpretedValue()).isEqualTo(text("MUMA12345B"));
        assertThat(fields.get("partI.deductor1.totalAmountPaid").interpretedValue()).isEqualTo(rupees("200000.00"));
        assertThat(fields.get("partI.deductor1.totalTaxDeducted").interpretedValue()).isEqualTo(rupees("20000.00"));
        assertThat(fields.get("partI.deductor1.totalTdsDeposited").interpretedValue()).isEqualTo(rupees("20000.00"));
        assertThat(fields.get("partI.deductor1.row1.sectionCode").interpretedValue()).isEqualTo(text("1002"));
        assertThat(fields.get("partI.deductor1.row1.statusOfBooking").interpretedValue()).isEqualTo(text("U"));
        assertThat(fields.get("partI.deductor1.row2.statusOfBooking").interpretedValue()).isEqualTo(text("F"));
        assertThat(fields.get("partI.deductor1.row2.tdsDeposited").interpretedValue()).isEqualTo(rupees("10000.00"));
        assertThat(fields).doesNotContainKey("partI.deductor1.panOfDeductor");
        assertThat(reading.extractedFields()).allSatisfy(field -> assertThat(field.rawText().orElse(""))
                .doesNotContain("ASHA").doesNotContain("PUNE"));
    }

    @Test
    void read_whenPartVIHasACollectorWithPaddingCells_readsCollectorTotals() {
        // Given — Part VI header has 4 empty padding cells between TAN and PAN (U3 row 41)
        String partVi = """
                ^PART VI - Details of Tax Collected at Source^
                S.No.^Name of Collector^TAN of Collector^^^^^PAN of Collector(If Available)^Total Amount Received / Debited(₹)^Total Tax Collected(₹)^Total TCS Deposited(₹)
                1^COLLECTOR LIMITED^PNEA12345C^^^^^-^50,000.00^500.00^500.00^
                """;
        String file = HEADER + "\n" + PART_I + "\n" + partVi;

        // When
        DocumentReading reading = PARSER.read(new DocumentContent(file.getBytes(StandardCharsets.UTF_8)), YEAR);

        // Then
        assertThat(reading.outcome()).isEqualTo(ParseOutcome.SUCCESS);
        Map<String, ExtractedField> fields = byPath(reading);
        assertThat(fields.get("partVI.collector1.tanOfCollector").interpretedValue()).isEqualTo(text("PNEA12345C"));
        assertThat(fields.get("partVI.collector1.totalTaxCollected").interpretedValue()).isEqualTo(rupees("500.00"));
        assertThat(fields.get("partVI.collector1.totalTcsDeposited").interpretedValue()).isEqualTo(rupees("500.00"));
    }

    @Test
    void read_whenPartIIIHasADataRow_returnsPartialKeepingTheLineUnmapped() {
        // Given
        String partIii = """
                ^PART III-Details of Transactions under Section 393(3)^
                S.No.^Name of Deductor^TAN of Deductor^PAN Of Deductor^Total Amount Paid / Credited(₹)
                1^OTHER DEDUCTOR^DELA12345D^-^15,000.00
                """;
        String file = HEADER + "\n" + PART_I + "\n" + partIii;

        // When
        DocumentReading reading = PARSER.read(new DocumentContent(file.getBytes(StandardCharsets.UTF_8)), YEAR);

        // Then
        assertThat(reading.outcome()).isEqualTo(ParseOutcome.PARTIAL);
        assertThat(reading.unmappedText()).containsExactly("1^OTHER DEDUCTOR^DELA12345D^-^15,000.00");
    }

    @Test
    void read_whenYearHasNoLayout_failsNamingTheYear() {
        // When
        DocumentReading reading = PARSER.read(new DocumentContent((HEADER + PART_I).getBytes(StandardCharsets.UTF_8)),
                TaxYearId.of(2025));

        // Then
        assertThat(reading.outcome()).isEqualTo(ParseOutcome.FAILED);
        assertThat(reading.parserNotes()).containsExactly("No Annual Tax Statement layout is in force in 2025-26");
    }
}
