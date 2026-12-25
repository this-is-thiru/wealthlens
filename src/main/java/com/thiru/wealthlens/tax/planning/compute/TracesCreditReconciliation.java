package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.CertificateLayout;
import com.thiru.wealthlens.tax.engine.rules.id.CertificateCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.documents.ingest.DocumentConfirmation;
import com.thiru.wealthlens.tax.planning.documents.ingest.ExtractedValue;
import com.thiru.wealthlens.tax.planning.documents.reconcile.ReconciliationLine;
import com.thiru.wealthlens.tax.planning.documents.reconcile.ReconciliationReason;
import com.thiru.wealthlens.tax.planning.documents.reconcile.Verdict;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Compares a confirmed TRACES Annual Tax Statement's credits against the draft's {@code /filing/taxAtSource} and each
 * employer's confirmed Form No. 130 by {@code EMPLOYER_TAN} (W-455c2 C4a, C5a; {@code DR 12} C3.3). Under 2025 s.390(5) and
 * Income-tax Rules, 2026 r.203(1)(a),(b),(8), only tax paid to the Central Government (deposited) is credited. Both the
 * section-code legend — which codes are certified in Form No. 130 (W-486) — and the final booking-status letters are read from
 * {@code TRACES_STATEMENT.json}, and the rounding step from the year's law, never hardcoded here.
 */
final class TracesCreditReconciliation {

    /** The certificate each employer line is compared with: credits under a code the legend certifies in it count (W-486). */
    private static final CertificateCode FORM_130 = new CertificateCode("FORM_130");
    private static final String FORM_130_TAX_DEDUCTED = "partB.summary.total.taxDeducted";

    static final String NO_TRACES_STATEMENT = "No confirmed Annual Tax Statement (TRACES) for this tax year";
    static final String NO_TAX_AT_SOURCE = "TRACES holds tax credits for this year, but the draft has no /filing/taxAtSource entered";
    static final String TRACES_PARTIAL_NOTE = "This TRACES statement was uploaded on or before the tax year ended, so later"
            + " deductor filings may still add credits.";

    private static final Pattern PART_I_DEDUCTOR = Pattern.compile("^partI\\.deductor(\\d+)\\.([^.]+)$");
    private static final Pattern PART_I_ROW = Pattern.compile("^partI\\.deductor(\\d+)\\.row(\\d+)\\.([^.]+)$");
    private static final Pattern PART_VI_COLLECTOR = Pattern.compile("^partVI\\.collector(\\d+)\\.([^.]+)$");

    private TracesCreditReconciliation() {
    }

    /** Confirmed TRACES statement input. */
    record ConfirmedTraces(String documentId, LocalDate uploadedOn, DocumentConfirmation confirmation) {
    }

    /** Confirmed Form No. 130 input for one employer. */
    record EmployerCertificate(String tan, Money taxDeducted) {
    }

    static DepartmentFigures.Credits compare(TaxYearId year, Optional<ConfirmedTraces> traces,
            Optional<CertificateLayout> tracesLayout, Optional<Money> draftTaxAtSource,
            List<EmployerCertificate> employerCertificates, Money rounding) {
        if (traces.isEmpty() || tracesLayout.isEmpty()) {
            return new DepartmentFigures.Credits(Optional.empty(), Verdict.CANNOT_COMPARE, List.of(),
                    List.of(NO_TRACES_STATEMENT));
        }
        ConfirmedTraces confirmed = traces.get();
        CertificateLayout layout = tracesLayout.get();
        boolean partial = !confirmed.uploadedOn().isAfter(year.endsOn());
        DepartmentFigures.Statement statement = new DepartmentFigures.Statement(confirmed.documentId(), confirmed.uploadedOn(),
                partial, partial ? Optional.of(TRACES_PARTIAL_NOTE) : Optional.empty());
        ParsedTraces parsed = parse(confirmed.confirmation().acceptedFields());
        Set<String> finalStatuses = Set.copyOf(layout.finalBookingStatuses());
        Set<String> form130Codes = layout.codes().stream()
                .filter(entry -> entry.certifiedBy().filter(FORM_130::equals).isPresent())
                .map(CertificateLayout.SectionCode::code)
                .collect(Collectors.toSet());

        if (draftTaxAtSource.isEmpty() && parsed.yearDeposited().isGreaterThan(Money.ZERO)) {
            return new DepartmentFigures.Credits(Optional.of(statement), Verdict.CANNOT_COMPARE, List.of(),
                    List.of(NO_TAX_AT_SOURCE));
        }
        List<ReconciliationLine> lines = new ArrayList<>();
        lines.add(yearLine(parsed, draftTaxAtSource.orElse(Money.ZERO), partial, finalStatuses, rounding));
        for (EmployerCertificate cert : employerCertificates) {
            lines.add(employerLine(parsed, cert, new Bounds(partial, finalStatuses, form130Codes, rounding)));
        }
        List<String> explanations = lines.stream().flatMap(line -> line.reasons().stream()).distinct()
                .map(reason -> reason.sentence(rounding)).toList();
        return new DepartmentFigures.Credits(Optional.of(statement), verdict(lines, rounding), lines, explanations);
    }

    /** What an employer line is read within: whether the statement is partial, the final statuses, the codes, the rounding. */
    private record Bounds(boolean partial, Set<String> finalStatuses, Set<String> form130Codes, Money rounding) {
    }

    private static ReconciliationLine yearLine(ParsedTraces parsed, Money draftTaxAtSource, boolean partial,
            Set<String> finalStatuses, Money rounding) {
        Money deposited = parsed.yearDeposited();
        Money deducted = parsed.yearDeducted();
        Money diff = deposited.minus(draftTaxAtSource);
        boolean anyNotFinal = parsed.allRows().stream().anyMatch(row -> !isFinal(row.status(), finalStatuses));
        return new ReconciliationLine("traces.year.credits", deposited, draftTaxAtSource, diff,
                reasons(diff, anyNotFinal, partial, deposited.isLessThan(deducted), rounding));
    }

    private static ReconciliationLine employerLine(ParsedTraces parsed, EmployerCertificate cert, Bounds bounds) {
        String normalizedTan = cert.tan().trim().toUpperCase(Locale.ROOT);
        List<TxRow> matchedRows = parsed.deductors().values().stream()
                .filter(d -> normalizedTan.equals(d.tan().trim().toUpperCase(Locale.ROOT)))
                .flatMap(d -> d.rows().stream())
                .filter(row -> bounds.form130Codes().contains(row.sectionCode()))
                .toList();
        Money deposited = matchedRows.stream().map(TxRow::tdsDeposited).reduce(Money.ZERO, Money::plus);
        Money deducted = matchedRows.stream().map(TxRow::taxDeducted).reduce(Money.ZERO, Money::plus);
        Money diff = deposited.minus(cert.taxDeducted());
        boolean anyNotFinal = matchedRows.stream().anyMatch(row -> !isFinal(row.status(), bounds.finalStatuses()));
        return new ReconciliationLine("traces.employer." + normalizedTan, deposited, cert.taxDeducted(), diff,
                reasons(diff, anyNotFinal, bounds.partial(), deposited.isLessThan(deducted), bounds.rounding()));
    }

    private static List<ReconciliationReason> reasons(Money diff, boolean anyNotFinal, boolean partial,
            boolean depositedLessThanDeducted, Money rounding) {
        List<ReconciliationReason> list = new ArrayList<>();
        if (anyNotFinal) {
            list.add(ReconciliationReason.BOOKING_NOT_FINAL);
        }
        if (depositedLessThanDeducted) {
            list.add(ReconciliationReason.DEPOSITED_LESS_THAN_DEDUCTED);
        }
        if (partial) {
            list.add(ReconciliationReason.STATEMENT_PARTIAL);
        }
        Money abs = magnitude(diff);
        if (abs.isGreaterThan(Money.ZERO) && !abs.isGreaterThan(rounding)) {
            list.add(ReconciliationReason.ROUNDING);
        }
        return list;
    }

    private static Verdict verdict(List<ReconciliationLine> lines, Money rounding) {
        boolean hasError = lines.stream().flatMap(line -> line.reasons().stream())
                .anyMatch(reason -> reason.kind() == ReconciliationReason.Kind.EMPLOYER_ERROR);
        boolean hasUnexplainedDiff = lines.stream().anyMatch(line -> magnitude(line.difference()).isGreaterThan(rounding)
                && line.reasons().stream().noneMatch(r -> r.kind() == ReconciliationReason.Kind.EXPECTED));
        if (hasError || hasUnexplainedDiff) {
            return Verdict.MATERIAL_DIFFERENCE;
        }
        boolean hasMinorDiff = lines.stream().anyMatch(line -> magnitude(line.difference()).isGreaterThan(rounding));
        return hasMinorDiff ? Verdict.MINOR_DIFFERENCE : Verdict.MATCHED;
    }

    private static Money magnitude(Money value) {
        return value.isLessThan(Money.ZERO) ? Money.ZERO.minus(value) : value;
    }

    private static boolean isFinal(String status, Set<String> finalStatuses) {
        return !status.isEmpty() && finalStatuses.contains(status);
    }

    static Optional<EmployerCertificate> employerCertificateFrom(DocumentConfirmation confirmation, CertificateLayout form130Layout) {
        Optional<String> tanPath = form130Layout.lines().stream()
                .filter(line -> line.fact().map("EMPLOYER_TAN"::equals).orElse(false))
                .map(CertificateLayout.PrintedLine::path)
                .findFirst();
        if (tanPath.isEmpty()) {
            return Optional.empty();
        }
        Optional<String> tan = textOf(confirmation.acceptedFields().get(tanPath.get()));
        Optional<Money> taxDeducted = moneyOf(confirmation.acceptedFields().get(FORM_130_TAX_DEDUCTED));
        if (tan.isEmpty() || taxDeducted.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new EmployerCertificate(tan.get(), taxDeducted.get()));
    }

    private static ParsedTraces parse(Map<String, ExtractedValue> accepted) {
        Map<Integer, Map<String, ExtractedValue>> deductorCells = new HashMap<>();
        Map<Integer, Map<Integer, Map<String, ExtractedValue>>> rowCells = new HashMap<>();
        Map<Integer, Map<String, ExtractedValue>> collectorCells = new HashMap<>();
        for (Map.Entry<String, ExtractedValue> entry : accepted.entrySet()) {
            Matcher row = PART_I_ROW.matcher(entry.getKey());
            if (row.matches()) {
                rowCells.computeIfAbsent(Integer.parseInt(row.group(1)), k -> new HashMap<>())
                        .computeIfAbsent(Integer.parseInt(row.group(2)), k -> new HashMap<>())
                        .put(row.group(3), entry.getValue());
                continue;
            }
            Matcher deductor = PART_I_DEDUCTOR.matcher(entry.getKey());
            if (deductor.matches()) {
                deductorCells.computeIfAbsent(Integer.parseInt(deductor.group(1)), k -> new HashMap<>())
                        .put(deductor.group(2), entry.getValue());
                continue;
            }
            Matcher collector = PART_VI_COLLECTOR.matcher(entry.getKey());
            if (collector.matches()) {
                collectorCells.computeIfAbsent(Integer.parseInt(collector.group(1)), k -> new HashMap<>())
                        .put(collector.group(2), entry.getValue());
            }
        }
        Map<Integer, Deductor> deductors = new LinkedHashMap<>();
        for (Integer idx : deductorCells.keySet().stream().sorted().toList()) {
            Map<String, ExtractedValue> cells = deductorCells.get(idx);
            List<TxRow> rows = rowCells.getOrDefault(idx, Map.of()).entrySet().stream()
                    .sorted(Comparator.comparingInt(Map.Entry::getKey))
                    .map(e -> new TxRow(textOf(e.getValue().get("sectionCode")).orElse(""),
                            textOf(e.getValue().get("statusOfBooking")).orElse(""),
                            moneyOf(e.getValue().get("taxDeducted")).orElse(Money.ZERO),
                            moneyOf(e.getValue().get("tdsDeposited")).orElse(Money.ZERO)))
                    .toList();
            deductors.put(idx, new Deductor(textOf(cells.get("tanOfDeductor")).orElse(""),
                    moneyOf(cells.get("totalTaxDeducted")).orElse(Money.ZERO),
                    moneyOf(cells.get("totalTdsDeposited")).orElse(Money.ZERO), rows));
        }
        List<Collector> collectors = collectorCells.entrySet().stream()
                .sorted(Comparator.comparingInt(Map.Entry::getKey))
                .map(e -> new Collector(moneyOf(e.getValue().get("totalTaxCollected")).orElse(Money.ZERO),
                        moneyOf(e.getValue().get("totalTcsDeposited")).orElse(Money.ZERO)))
                .toList();
        return new ParsedTraces(deductors, collectors);
    }

    private static Optional<String> textOf(ExtractedValue value) {
        return value instanceof ExtractedValue.TextRead text ? Optional.of(text.text()) : Optional.empty();
    }

    private static Optional<Money> moneyOf(ExtractedValue value) {
        return value instanceof ExtractedValue.MoneyRead money ? Optional.of(money.amount()) : Optional.empty();
    }

    private record TxRow(String sectionCode, String status, Money taxDeducted, Money tdsDeposited) {
    }

    private record Deductor(String tan, Money totalTaxDeducted, Money totalTdsDeposited, List<TxRow> rows) {
    }

    private record Collector(Money totalTaxCollected, Money totalTcsDeposited) {
    }

    private record ParsedTraces(Map<Integer, Deductor> deductors, List<Collector> collectors) {

        Money yearDeposited() {
            Money tds = deductors.values().stream().map(Deductor::totalTdsDeposited).reduce(Money.ZERO, Money::plus);
            Money tcs = collectors.stream().map(Collector::totalTcsDeposited).reduce(Money.ZERO, Money::plus);
            return tds.plus(tcs);
        }

        Money yearDeducted() {
            Money tds = deductors.values().stream().map(Deductor::totalTaxDeducted).reduce(Money.ZERO, Money::plus);
            Money tcs = collectors.stream().map(Collector::totalTaxCollected).reduce(Money.ZERO, Money::plus);
            return tds.plus(tcs);
        }

        List<TxRow> allRows() {
            return deductors.values().stream().flatMap(d -> d.rows().stream()).toList();
        }
    }
}
