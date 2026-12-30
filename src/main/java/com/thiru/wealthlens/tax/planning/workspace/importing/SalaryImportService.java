package com.thiru.wealthlens.tax.planning.workspace.importing;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.engine.api.PayLineComponent;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.documents.parser.DocumentContent;
import com.thiru.wealthlens.tax.planning.documents.store.DocumentSettings;
import com.thiru.wealthlens.tax.planning.isolation.ChildReply;
import com.thiru.wealthlens.tax.planning.isolation.IsolatedChild;
import com.thiru.wealthlens.tax.planning.workspace.DraftSaveRetry;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.DraftView;
import com.thiru.wealthlens.tax.planning.workspace.WorkbookImport;
import com.thiru.wealthlens.tax.planning.workspace.importing.SalaryImportPreview.ReturnedReason;
import com.thiru.wealthlens.tax.planning.workspace.importing.SalaryImportRefusal.Reason;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Previews a salary workbook against a draft (F28; W-133a): the workbook is read in a child process ({@link SalaryStructureWorkbook},
 * C3a), and each row's label is matched to a pay-line component of the draft's year by its code or its name, exactly, once spaces
 * and case are set aside (C4a). A row that does not match comes back with its amount for the user to map: never guessed, never
 * dropped (F28.2, F28.3). A row that only adds up the rows above it is named as their total and left out (W-802). A preview stores nothing; {@link #apply} adds one employment through the draft's own save, the revision
 * recording the workbook (W-133b). No figure reaches the log (O1.1).
 */
@Service
@Log4j2
@RequiredArgsConstructor
public class SalaryImportService {

    /** A salary workbook is a few kilobytes; a megabyte leaves room for formatting (W-133a's number, the owner's to change). */
    static final int MAX_BYTES = 1_048_576;
    private static final int MONTHS = 12;

    /** One cell that is no figure returns its row; it no longer fails the sheet (W-483 C2a, F28.3). */
    private static final String NO_FIGURE = "The row's amount is not a rupee figure: correct it in the sheet, or leave the row out";
    private static final String NOT_THE_SUM = "The row is named a total but is not the sum of the rows above it: leave it out, or choose what it is";
    private static final JsonMapper STRICT = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES,
                    DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES, DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
            .build();

    private final DraftService drafts;
    private final DraftSaveRetry draftSaves;
    private final TaxLaw taxLaw;
    private final DocumentSettings settings;
    /** The workbook's child process ({@link SalaryImportConfig}). */
    private final IsolatedChild reader;

    /**
     * A row whose amount is no rupee figure is returned with why, never read as a figure (W-483 C2a).
     *
     * @throws BadRequestException for another account's draft, or an empty, oversized or unreadable workbook
     */
    public SalaryImportPreview preview(String email, String draftId, byte[] workbook) {
        TaxYearId year = TaxYearId.of(drafts.ownedDraft(email, draftId).draft().getTaxYearStart());
        if (workbook.length == 0) {
            throw SalaryImportRefusal.of(Reason.WORKBOOK_EMPTY, "The workbook is empty");
        }
        if (workbook.length > MAX_BYTES) {
            throw SalaryImportRefusal.of(Reason.WORKBOOK_TOO_LARGE, "A salary workbook is at most " + MAX_BYTES + " bytes");
        }
        List<WorkbookRows.Row> rows = rowsOf(workbook);
        List<PayLineComponent> components = taxLaw.payLineComponents(year);
        Map<String, PayLineComponent> byName = new HashMap<>();
        components.forEach(component -> {
            byName.put(key(component.code()), component);
            byName.put(key(component.displayName()), component);
        });
        List<SalaryImportPreview.ImportedLine> matched = new ArrayList<>();
        List<SalaryImportPreview.ReturnedRow> returned = new ArrayList<>();
        List<SalaryImportPreview.TotalRow> totals = new ArrayList<>();
        SheetTotals sheetTotals = new SheetTotals();
        for (WorkbookRows.Row row : rows) {
            Optional<Money> amount = amount(row);
            boolean fromMonthly = row.annual().isEmpty() && !row.monthly().isEmpty();
            Optional<PayLineComponent> component = Optional.ofNullable(byName.get(key(row.label())));
            Optional<List<Integer>> adds = component.isPresent() ? Optional.empty()
                    : amount.flatMap(figure -> sheetTotals.addedBy(row.label(), figure));
            if (adds.isPresent()) {
                totals.add(new SalaryImportPreview.TotalRow(row.number(), row.label(), amount.orElseThrow(), fromMonthly, adds.get()));
                continue;
            }
            amount.ifPresent(figure -> sheetTotals.count(row.number(), figure));
            Optional<Why> why = whyReturned(row, amount, component, year);
            if (why.isPresent()) {
                returned.add(new SalaryImportPreview.ReturnedRow(row.number(), row.label(), amount, fromMonthly, why.get().says(), why.get().code()));
            } else {
                PayLineComponent named = component.orElseThrow();
                matched.add(new SalaryImportPreview.ImportedLine(row.number(), row.label(), named.code(), named.displayName(),
                        amount.orElseThrow(), fromMonthly));
            }
        }
        log.info("Previewed a salary workbook for draft {}: {} row(s) matched, {} returned, {} total(s)", draftId, matched.size(), returned.size(),
                totals.size());
        return new SalaryImportPreview(draftId, year.label(), matched, returned, totals,
                matched.stream().map(SalaryImportPreview.ImportedLine::annualAmount).reduce(Money.ZERO, Money::plus), components);
    }

    /** Why the user must decide this row; empty where it names a component and gives its amount. */
    private static Optional<Why> whyReturned(WorkbookRows.Row row, Optional<Money> amount, Optional<PayLineComponent> component, TaxYearId year) {
        if (row.label().isEmpty()) {
            return Optional.of(new Why(ReturnedReason.NO_NAME, "The row names no component"));
        }
        if (hasNoFigure(row, amount)) {
            return Optional.of(new Why(ReturnedReason.AMOUNT_NOT_A_FIGURE, NO_FIGURE));
        }
        if (component.isEmpty()) {
            return Optional.of(amount.isPresent() && SheetTotals.isNamedTotal(row.label()) ? new Why(ReturnedReason.NOT_THE_SUM, NOT_THE_SUM)
                    : new Why(ReturnedReason.NAME_NOT_KNOWN, "No pay-line component of " + year.label() + " is named this: choose one"));
        }
        return amount.isEmpty() ? Optional.of(new Why(ReturnedReason.NO_AMOUNT, "The row gives no amount")) : Optional.empty();
    }

    private record Why(ReturnedReason code, String says) {
    }

    /**
     * The workbook read again (C1a), every returned row decided (C2a), and its pay lines added as one employment with the user's
     * facts (C4a), through the draft's save at {@code expectedRevision}; the revision records the import (C5a).
     *
     * @throws BadRequestException for an undecided, unknown or doubly decided row, a code not in the year, a row with no amount,
     *     one component twice, nothing to import, or a workbook already imported into the draft (C6a)
     */
    public DraftView apply(String email, String draftId, int expectedRevision, byte[] workbook, SalaryImportDecisions decisions) {
        SalaryImportPreview preview = preview(email, draftId, workbook);
        Map<Integer, SalaryImportPreview.ReturnedRow> returned = new LinkedHashMap<>();
        preview.returned().forEach(row -> returned.put(row.row(), row));
        requireEachDecidedOnce(returned.keySet(), decisions);
        Map<String, PayLineComponent> components = preview.components().stream()
                .collect(Collectors.toMap(PayLineComponent::code, component -> component));
        Map<String, Integer> rowOfCode = new HashMap<>();
        ArrayNode lines = JsonNodeFactory.instance.arrayNode();
        preview.matched().forEach(line -> addLine(lines, rowOfCode, line.row(), line.code(), line.annualAmount()));
        for (SalaryImportDecisions.Mapping mapping : decisions.mappings()) {
            if (!components.containsKey(mapping.code())) {
                throw SalaryImportRefusal.ofRows(Reason.NOT_A_PAY_COMPONENT, List.of(mapping.row()),
                        "Row " + mapping.row() + ": " + mapping.code() + " is no pay-line component of " + preview.taxYear());
            }
            Money amount = returned.get(mapping.row()).annualAmount().orElseThrow(() -> SalaryImportRefusal.ofRows(
                    Reason.ROW_WITHOUT_AMOUNT, List.of(mapping.row()),
                    "Row " + mapping.row() + " gives no amount: fill it in the sheet, or leave the row out"));
            addLine(lines, rowOfCode, mapping.row(), mapping.code(), amount);
        }
        if (lines.isEmpty()) {
            throw SalaryImportRefusal.of(Reason.EVERY_ROW_LEFT_OUT, "Nothing to import: every row was left out");
        }
        if (decisions.employment().has("components")) {
            throw SalaryImportRefusal.of(Reason.PAY_LINES_SENT, "The employment's pay lines are the workbook's: send it without components");
        }
        ObjectNode employment = decisions.employment().deepCopy();
        employment.set("components", lines);
        ArrayNode patch = JsonNodeFactory.instance.arrayNode();
        patch.addObject().put("op", "add").put("path", "/entered/employments/-").set("value", employment);
        List<Integer> mapped = decisions.mappings().stream().map(SalaryImportDecisions.Mapping::row).sorted().toList();
        List<Integer> leftOut = Stream.concat(decisions.leftOut().stream(), preview.totals().stream().map(SalaryImportPreview.TotalRow::row))
                .sorted().toList();
        WorkbookImport imported = new WorkbookImport(new DocumentContent(workbook).sha256(), List.copyOf(new TreeSet<>(rowOfCode.values())),
                mapped, leftOut);
        DraftView saved = draftSaves.importInto(email, draftId, expectedRevision, patch, imported);
        log.info("Imported a salary workbook into draft {} at revision {}: {} pay line(s)", draftId, saved.revision(), lines.size());
        return saved;
    }

    /** Every returned row decided once, by a mapping or by leaving it out; no decision for a row that was not returned. */
    private static void requireEachDecidedOnce(Set<Integer> returned, SalaryImportDecisions decisions) {
        List<Integer> decided = new ArrayList<>(decisions.mappings().stream().map(SalaryImportDecisions.Mapping::row).toList());
        decided.addAll(decisions.leftOut());
        Set<Integer> twice = decided.stream().filter(row -> decided.indexOf(row) != decided.lastIndexOf(row)).collect(Collectors.toCollection(TreeSet::new));
        if (!twice.isEmpty()) {
            throw SalaryImportRefusal.ofRows(Reason.ROWS_DECIDED_TWICE, twice, "Rows decided more than once: " + twice);
        }
        Set<Integer> stray = decided.stream().filter(row -> !returned.contains(row)).collect(Collectors.toCollection(TreeSet::new));
        if (!stray.isEmpty()) {
            throw SalaryImportRefusal.ofRows(Reason.ROWS_NOT_ASKED, stray, "Rows not returned for a decision: " + stray);
        }
        Set<Integer> undecided = returned.stream().filter(row -> !decided.contains(row)).collect(Collectors.toCollection(TreeSet::new));
        if (!undecided.isEmpty()) {
            throw SalaryImportRefusal.ofRows(Reason.ROWS_UNDECIDED, undecided,
                    "Rows " + undecided + " need a decision: map each to a component, or leave it out");
        }
    }

    /** One pay line, as a draft's employment holds it; one component twice is refused, naming both rows (C3a). */
    private static void addLine(ArrayNode lines, Map<String, Integer> rowOfCode, int row, String code, Money amount) {
        Integer earlier = rowOfCode.putIfAbsent(code, row);
        if (earlier != null) {
            throw SalaryImportRefusal.ofRows(Reason.SAME_COMPONENT_TWICE, List.of(earlier, row),
                    "Rows " + Math.min(earlier, row) + " and " + Math.max(earlier, row) + " are both " + code
                    + ": merge them in the sheet");
        }
        ObjectNode line = lines.addObject();
        line.putObject("code").put("value", code);
        line.putObject("annualAmount").put("amountInRupees", amount.amountInRupees());
    }

    private List<WorkbookRows.Row> rowsOf(byte[] workbook) {
        WorkbookRows read = switch (reader.run("SALARY_STRUCTURE", workbook, settings.isolation().uploadReadBudget())) {
            case ChildReply.Answered answered -> understood(answered.bytes());
            case ChildReply.Failed failed -> throw SalaryImportRefusal.of(Reason.WORKBOOK_NOT_READ,
                    "The workbook could not be read: " + failed.reason());
        };
        if (read.outcome() == WorkbookRows.Outcome.UNREADABLE) {
            throw SalaryImportRefusal.of(Reason.WORKBOOK_NOT_READ, read.reason());
        }
        return read.rows();
    }

    private static WorkbookRows understood(byte[] reply) {
        try {
            return STRICT.readValue(reply, WorkbookRows.class);
        } catch (JacksonException e) {
            throw SalaryImportRefusal.of(Reason.WORKBOOK_NOT_READ, "The workbook could not be read: the reader's reply was not understood");
        }
    }

    /** The annual amount, else the monthly × 12 (C5a); a cell that is no amount, or a negative one, is refused by its row. */
    /** Empty for a row with no amount, and for one whose amount is no rupee figure ({@link #hasNoFigure}). */
    private static Optional<Money> amount(WorkbookRows.Row row) {
        if (!row.annual().isEmpty()) {
            return rupees(row.annual(), 1);
        }
        if (!row.monthly().isEmpty()) {
            return rupees(row.monthly(), MONTHS);
        }
        return Optional.empty();
    }

    private static boolean hasNoFigure(WorkbookRows.Row row, Optional<Money> amount) {
        return amount.isEmpty() && !(row.annual().isEmpty() && row.monthly().isEmpty());
    }

    /**
     * Digits, with Indian or Western grouping commas, and any decimals: a formula's cell holds its full computed value
     * ({@code =100000/12} is 8333.333333333334), so the year's amount is multiplied at that value and rounded once, by
     * {@code Money}, to the paisa — what the formula's author meant (W-483, D-1271 C1a).
     */
    private static Optional<Money> rupees(String text, int multiplier) {
        String digits = text.replace(",", "");
        if (!digits.matches("\\d+(\\.\\d+)?")) {
            return Optional.empty();
        }
        return Optional.of(Money.ofExact(new BigDecimal(digits).multiply(BigDecimal.valueOf(multiplier))));
    }

    private static String key(String name) {
        return name.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
