package com.thiru.wealthlens.tax.planning.compute;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.api.CertificateLayout;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.rules.id.CertificateCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.planning.documents.ingest.DocumentConfirmation;
import com.thiru.wealthlens.tax.planning.documents.ingest.ExtractedValue;
import com.thiru.wealthlens.tax.planning.documents.reconcile.ReconciliationReason;
import com.thiru.wealthlens.tax.planning.documents.reconcile.Verdict;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Hand-worked expected values for W-455c2 C5a ({@code plans/W-455c.md (tag docs-history-m6)}): year credits (Part I deposited + Part VI deposited
 * against {@code /filing/taxAtSource}) and per-employer s.392 credits by {@code EMPLOYER_TAN} against Form No. 130 Part B.
 */
class TracesCreditReconciliationTest {

    private static final TaxYearId YEAR = TaxYearId.of(2026);
    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(YEAR)));
    private static final CertificateLayout LAYOUT = LAW.certificate(YEAR, new CertificateCode("TRACES_STATEMENT")).orElseThrow();
    private static final LocalDate AFTER_YEAR_END = LocalDate.of(2027, 5, 1);
    /** The step the amount payable is rounded to in TY 2026-27 ({@code SalaryCertificateLawTest}). */
    private static final Money STEP = Money.TEN;

    private static TracesCreditReconciliation.ConfirmedTraces traces(LocalDate uploadedOn, String sectionCode, String rowStatus,
            String deducted, String deposited, String collected) {
        Map<String, ExtractedValue> fields = new LinkedHashMap<>();
        fields.put("partA.pan", new ExtractedValue.TextRead("ABCDE1234F"));
        fields.put("partI.deductor1.tanOfDeductor", new ExtractedValue.TextRead("MUMA12345B"));
        fields.put("partI.deductor1.totalTaxDeducted", new ExtractedValue.MoneyRead(Money.of(deducted)));
        fields.put("partI.deductor1.totalTdsDeposited", new ExtractedValue.MoneyRead(Money.of(deposited)));
        fields.put("partI.deductor1.row1.sectionCode", new ExtractedValue.TextRead(sectionCode));
        fields.put("partI.deductor1.row1.statusOfBooking", new ExtractedValue.TextRead(rowStatus));
        fields.put("partI.deductor1.row1.taxDeducted", new ExtractedValue.MoneyRead(Money.of(deducted)));
        fields.put("partI.deductor1.row1.tdsDeposited", new ExtractedValue.MoneyRead(Money.of(deposited)));
        if (collected != null) {
            fields.put("partVI.collector1.totalTaxCollected", new ExtractedValue.MoneyRead(Money.of(collected)));
            fields.put("partVI.collector1.totalTcsDeposited", new ExtractedValue.MoneyRead(Money.of(collected)));
        }
        DocumentConfirmation conf = new DocumentConfirmation("att-1", "owner@example.com",
                LocalDateTime.parse("2027-05-01T10:00:00"), fields, Set.of());
        return new TracesCreditReconciliation.ConfirmedTraces("traces-1", uploadedOn, conf);
    }

    @Test
    void compare_whenYearAndEmployerMatch_returnsMatched() {
        // Given — 2,40,000 TDS (F) + 1,000 TCS (F) = 2,41,000; employer MUMA12345B Form 130 = 2,40,000
        var confirmed = traces(AFTER_YEAR_END, "1002", "F", "240000", "240000", "1000");
        var emp = List.of(new TracesCreditReconciliation.EmployerCertificate("MUMA12345B", Money.of("240000")));

        // When
        DepartmentFigures.Credits credits = TracesCreditReconciliation.compare(YEAR, Optional.of(confirmed),
                Optional.of(LAYOUT), Optional.of(Money.of("241000")), emp, STEP);

        // Then
        assertThat(credits.verdict()).isEqualTo(Verdict.MATCHED);
        assertThat(credits.lines()).hasSize(2);
        assertThat(credits.lines().get(0).printed()).isEqualTo("traces.year.credits");
        assertThat(credits.lines().get(0).difference()).isEqualTo(Money.ZERO);
        assertThat(credits.lines().get(1).printed()).isEqualTo("traces.employer.MUMA12345B");
        assertThat(credits.lines().get(1).difference()).isEqualTo(Money.ZERO);
    }

    @Test
    void compare_whenTaxAtSourceDiffersWithNoReason_returnsMaterialDifference() {
        // Given — TRACES 2,41,000 vs taxAtSource 2,30,000 → difference 11,000
        var confirmed = traces(AFTER_YEAR_END, "1002", "F", "240000", "240000", "1000");

        // When
        DepartmentFigures.Credits credits = TracesCreditReconciliation.compare(YEAR, Optional.of(confirmed),
                Optional.of(LAYOUT), Optional.of(Money.of("230000")), List.of(), STEP);

        // Then
        assertThat(credits.verdict()).isEqualTo(Verdict.MATERIAL_DIFFERENCE);
        assertThat(credits.lines().get(0).difference()).isEqualTo(Money.of("11000"));
        assertThat(credits.lines().get(0).reasons()).isEmpty();
    }

    @Test
    void compare_whenBookingNotFinalOrDepositedLessThanDeducted_flagsReasonsAndMaterial() {
        // Given — row status U and deposited 2,00,000 < deducted 2,40,000
        var confirmed = traces(AFTER_YEAR_END, "1002", "U", "240000", "200000", null);

        // When
        DepartmentFigures.Credits credits = TracesCreditReconciliation.compare(YEAR, Optional.of(confirmed),
                Optional.of(LAYOUT), Optional.of(Money.of("200000")), List.of(), STEP);

        // Then
        assertThat(credits.verdict()).isEqualTo(Verdict.MATERIAL_DIFFERENCE);
        assertThat(credits.lines().get(0).reasons()).containsExactly(ReconciliationReason.BOOKING_NOT_FINAL,
                ReconciliationReason.DEPOSITED_LESS_THAN_DEDUCTED);
    }

    @Test
    void compare_whenNoTracesOrNoTaxAtSource_returnsCannotCompare() {
        // Given — no TRACES statement
        DepartmentFigures.Credits noTraces = TracesCreditReconciliation.compare(YEAR, Optional.empty(), Optional.of(LAYOUT),
                Optional.of(Money.of("240000")), List.of(), STEP);
        // Given — TRACES holds credits but draft has no /filing/taxAtSource
        var confirmed = traces(AFTER_YEAR_END, "1002", "F", "240000", "240000", null);
        DepartmentFigures.Credits noTaxAtSource = TracesCreditReconciliation.compare(YEAR, Optional.of(confirmed),
                Optional.of(LAYOUT), Optional.empty(), List.of(), STEP);

        // Then
        assertThat(noTraces.verdict()).isEqualTo(Verdict.CANNOT_COMPARE);
        assertThat(noTaxAtSource.verdict()).isEqualTo(Verdict.CANNOT_COMPARE);
    }

    @Test
    void compare_whenUploadedBeforeYearEnded_flagsStatementPartial() {
        // Given — uploaded mid-year 2026-12-05, TRACES 2,40,000 vs draft 2,60,000
        var confirmed = traces(LocalDate.of(2026, 12, 5), "1002", "F", "240000", "240000", null);

        // When
        DepartmentFigures.Credits credits = TracesCreditReconciliation.compare(YEAR, Optional.of(confirmed),
                Optional.of(LAYOUT), Optional.of(Money.of("260000")), List.of(), STEP);

        // Then — difference explained by STATEMENT_PARTIAL (EXPECTED) → MINOR_DIFFERENCE
        assertThat(credits.verdict()).isEqualTo(Verdict.MINOR_DIFFERENCE);
        assertThat(credits.lines().get(0).reasons()).containsExactly(ReconciliationReason.STATEMENT_PARTIAL);
    }

    @Test
    void compare_whenTheLegendCertifiesASection192CodeInForm130_countsItsDepositsForTheEmployer() {
        // Given — the legend as a 1961-Act year would print it: the salary codes under s.192, each certified in Form No. 130;
        // 2,40,000 deposited under 1002 by MUMA12345B, whose Form No. 130 says 2,40,000
        List<CertificateLayout.SectionCode> codes = LAYOUT.codes().stream().map(code -> code.certifiedBy().isPresent()
                ? new CertificateLayout.SectionCode(code.code(), "192", code.description(), code.certifiedBy()) : code).toList();
        CertificateLayout legend1961 = new CertificateLayout(LAYOUT.code(), LAYOUT.title(), LAYOUT.parts(), LAYOUT.lines(), LAYOUT.tables(),
                LAYOUT.checks(), LAYOUT.incomeMappings(), codes, LAYOUT.finalBookingStatuses(), LAYOUT.source());
        var confirmed = traces(AFTER_YEAR_END, "1002", "F", "240000", "240000", null);
        var emp = List.of(new TracesCreditReconciliation.EmployerCertificate("MUMA12345B", Money.of("240000")));

        // When
        DepartmentFigures.Credits credits = TracesCreditReconciliation.compare(YEAR, Optional.of(confirmed), Optional.of(legend1961),
                Optional.of(Money.of("240000")), emp, STEP);

        // Then — the employer line reads the 2,40,000 deposited, not ₹0
        assertThat(credits.verdict()).isEqualTo(Verdict.MATCHED);
        assertThat(credits.lines().get(1).documentValue()).isEqualTo(Money.of("240000"));
    }

    @Test
    void compare_whenASpecifiedBankDepositsUnderCode1032_countsItAgainstItsForm130() {
        // Given — r.215(1) Table Sl. 1 certifies s.393(1) [Table: Sl. No. 8(iii)] in Form No. 130 (W-513); 50,000 deposited
        // under 1032 by MUMA12345B, whose Form No. 130 says 50,000; tax at source 50,000
        var confirmed = traces(AFTER_YEAR_END, "1032", "F", "50000", "50000", null);
        var bank = List.of(new TracesCreditReconciliation.EmployerCertificate("MUMA12345B", Money.of("50000")));

        // When
        DepartmentFigures.Credits credits = TracesCreditReconciliation.compare(YEAR, Optional.of(confirmed), Optional.of(LAYOUT),
                Optional.of(Money.of("50000")), bank, STEP);

        // Then — the bank's line reads the 50,000 deposited, not ₹0
        assertThat(credits.lines().get(1).documentValue()).isEqualTo(Money.of("50000"));
        assertThat(credits.lines().get(1).difference()).isEqualTo(Money.ZERO);
        assertThat(credits.verdict()).isEqualTo(Verdict.MATCHED);
    }

    @Test
    void compare_whenADifferenceIsBeyondTheYearsRoundingStep_isNotRounding() {
        // Given — a year whose step is ₹5: TRACES 2,40,000 against 2,40,007 entered, ₹7 apart
        var confirmed = traces(AFTER_YEAR_END, "1002", "F", "240000", "240000", null);

        // When
        DepartmentFigures.Credits credits = TracesCreditReconciliation.compare(YEAR, Optional.of(confirmed),
                Optional.of(LAYOUT), Optional.of(Money.of("240007")), List.of(), Money.of("5"));

        // Then — beyond ₹5 and unexplained
        assertThat(credits.verdict()).isEqualTo(Verdict.MATERIAL_DIFFERENCE);
        assertThat(credits.lines().get(0).reasons()).doesNotContain(ReconciliationReason.ROUNDING);
    }

    @Test
    void compare_whenADifferenceIsWithinTheYearsRoundingStep_explainsItWithThatStep() {
        // Given — a year whose step is ₹5 (W-514): TRACES 2,40,000 against 2,40,003 entered, ₹3 apart
        var confirmed = traces(AFTER_YEAR_END, "1002", "F", "240000", "240000", null);

        // When
        DepartmentFigures.Credits credits = TracesCreditReconciliation.compare(YEAR, Optional.of(confirmed),
                Optional.of(LAYOUT), Optional.of(Money.of("240003")), List.of(), Money.of("5"));

        // Then
        assertThat(credits.lines().get(0).reasons()).contains(ReconciliationReason.ROUNDING);
        assertThat(credits.explanations()).contains("A difference of ₹5 or less is rounding to the nearest ₹5");
    }
}
