package com.thiru.wealthlens.tax.planning.documents.parser;

import com.thiru.wealthlens.tax.engine.api.CertificateLayout;
import com.thiru.wealthlens.tax.engine.api.CertificateLayout.PartHeading;
import com.thiru.wealthlens.tax.engine.api.CertificateLayout.PrintedColumn;
import com.thiru.wealthlens.tax.engine.api.CertificateLayout.PrintedLine;
import com.thiru.wealthlens.tax.engine.api.CertificateLayout.PrintedTable;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.documents.ingest.ExtractedField;
import com.thiru.wealthlens.tax.planning.documents.ingest.ExtractedValue;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParseOutcome;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Reads a {@code ^}-delimited UTF-8 statement (TRACES' Annual Tax Statement; W-455b2 C3a) against its year's layout:
 * Part A's declared lines (only the PAN — name and address are neither read nor kept), each declared part's entity header
 * (printed once at the top of the part) and repeating transaction header (indented by a leading {@code ^}), and data rows of
 * any other part kept as unmapped text so nothing is dropped silently. Empty-part markers and footnotes are ignored.
 */
final class DelimitedReading {

    private static final String DELIMITER = "\\^";
    private static final String OTHER_PART = "_other";
    private static final String EMPTY_PART_MARKER = "no transactions present";

    private DelimitedReading() {
    }

    static DocumentReading read(DocumentContent content, TaxYearId year, Optional<CertificateLayout> layout, String form) {
        if (layout.isEmpty()) {
            return CertificateReading.failed("No " + form + " layout is in force in " + year.label());
        }
        Optional<String> decoded = decodeUtf8(content.bytes());
        if (decoded.isEmpty()) {
            return CertificateReading.failed("Not valid UTF-8 text");
        }
        return new Reader(layout.get(), decoded.get().split("\\r?\\n", -1), form).read();
    }

    private static Optional<String> decodeUtf8(byte[] bytes) {
        try {
            return Optional.of(StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString());
        } catch (CharacterCodingException e) {
            return Optional.empty();
        }
    }

    private record MappedTable(PrintedTable table, Map<String, Integer> columns, int serialColumn) {
    }

    private static final class Reader {

        private final CertificateLayout layout;
        private final String[] lines;
        private final String form;
        private final List<ExtractedField> fields = new ArrayList<>();
        private final List<String> unmapped = new ArrayList<>();
        private final List<String> notes = new ArrayList<>();
        private final Set<String> foundLines = new HashSet<>();
        private boolean missing;

        private String currentPart;
        private MappedTable entityTable;
        private MappedTable rowTable;
        private int entityCount;
        private int txCount;

        Reader(CertificateLayout layout, String[] lines, String form) {
            this.layout = layout;
            this.lines = lines;
            this.form = form;
        }

        DocumentReading read() {
            PartHeading first = layout.parts().get(0);
            int start = findTitle(first.heading());
            if (start < 0) {
                return CertificateReading.failed("Not a " + form + ": no " + first.heading());
            }
            currentPart = first.path();
            for (int i = start + 1; i < lines.length; i++) {
                processLine(i);
            }
            checkRequiredLines(first.path());
            ParseOutcome outcome = missing || !unmapped.isEmpty() ? ParseOutcome.PARTIAL : ParseOutcome.SUCCESS;
            return new DocumentReading(outcome, fields, unmapped, notes);
        }

        private int findTitle(String heading) {
            for (int i = 0; i < lines.length; i++) {
                if (heading.equals(stripCarets(lines[i]))) {
                    return i;
                }
            }
            return -1;
        }

        private void processLine(int index) {
            String raw = lines[index];
            String stripped = stripCarets(raw);
            if (stripped.isEmpty() || isIgnored(stripped)) {
                return;
            }
            if (switchPart(stripped)) {
                return;
            }
            String[] cells = raw.split(DELIMITER, -1);
            if (layout.parts().get(0).path().equals(currentPart)) {
                readHeaderLines(cells, index);
                return;
            }
            if (OTHER_PART.equals(currentPart)) {
                if (looksLikeDataRow(cells)) {
                    unmapped.add(raw.trim());
                }
                return;
            }
            readPartLine(raw, cells);
        }

        private boolean switchPart(String stripped) {
            for (int i = 1; i < layout.parts().size(); i++) {
                PartHeading part = layout.parts().get(i);
                if (part.heading().equals(stripped)) {
                    currentPart = part.path();
                    resetPartState();
                    return true;
                }
            }
            String lower = stripped.toLowerCase(Locale.ROOT);
            if (lower.startsWith("part ") || lower.startsWith("part-")) {
                currentPart = OTHER_PART;
                resetPartState();
                return true;
            }
            return false;
        }

        private void resetPartState() {
            entityTable = null;
            rowTable = null;
            entityCount = 0;
            txCount = 0;
        }

        private void readHeaderLines(String[] cells, int index) {
            if (index + 1 >= lines.length) {
                return;
            }
            String[] values = lines[index + 1].split(DELIMITER, -1);
            for (PrintedLine line : layout.lines()) {
                if (!line.path().startsWith(currentPart + ".") || foundLines.contains(line.path())) {
                    continue;
                }
                int col = indexOfCell(cells, line.label());
                if (col >= 0 && col < values.length && !values[col].trim().isEmpty()) {
                    String text = values[col].trim();
                    fields.add(new ExtractedField(line.path(), Optional.of(text), Optional.of(new ExtractedValue.TextRead(text)),
                            CertificateReading.READ_CONFIDENCE, Optional.empty(), Optional.empty()));
                    foundLines.add(line.path());
                }
            }
        }

        private void readPartLine(String raw, String[] cells) {
            Optional<MappedTable> matched = matchTable(cells);
            if (matched.isPresent()) {
                if (matched.get().table().path().endsWith(".row")) {
                    rowTable = matched.get();
                } else {
                    entityTable = matched.get();
                }
                return;
            }
            if (!looksLikeDataRow(cells)) {
                return;
            }
            if (isRowData(cells)) {
                txCount++;
                emitRow(entityTable.table().path() + entityCount + ".row" + txCount, rowTable, cells);
            } else if (isEntityData(cells)) {
                entityCount++;
                txCount = 0;
                emitRow(entityTable.table().path() + entityCount, entityTable, cells);
            } else {
                unmapped.add(raw.trim());
            }
        }

        private boolean isRowData(String[] cells) {
            return rowTable != null && entityCount > 0 && cells[0].trim().isEmpty()
                    && startsWithDigit(cellAt(cells, rowTable.serialColumn()));
        }

        private boolean isEntityData(String[] cells) {
            return entityTable != null && startsWithDigit(cellAt(cells, entityTable.serialColumn()));
        }

        private Optional<MappedTable> matchTable(String[] cells) {
            for (PrintedTable table : layout.tables()) {
                if (!table.path().startsWith(currentPart + ".")) {
                    continue;
                }
                Map<String, Integer> cols = mapColumns(table, cells);
                if (cols.size() == table.columns().size()) {
                    int serialCol = cols.get(table.columns().get(0).key());
                    return Optional.of(new MappedTable(table, cols, serialCol));
                }
            }
            return Optional.empty();
        }

        private static Map<String, Integer> mapColumns(PrintedTable table, String[] cells) {
            Map<String, Integer> mapped = new LinkedHashMap<>();
            for (PrintedColumn column : table.columns()) {
                int idx = indexOfCell(cells, column.heading());
                if (idx >= 0) {
                    mapped.put(column.key(), idx);
                }
            }
            return mapped;
        }

        private void emitRow(String prefix, MappedTable mapped, String[] cells) {
            Map<String, String> kinds = new HashMap<>();
            mapped.table().columns().forEach(c -> kinds.put(c.key(), c.kind()));
            for (Map.Entry<String, Integer> entry : mapped.columns().entrySet()) {
                String value = cellAt(cells, entry.getValue());
                if (value.isEmpty() || "-".equals(value)) {
                    continue;
                }
                String path = prefix + "." + entry.getKey();
                emitCell(path, value, kinds.get(entry.getKey()));
            }
        }

        private void emitCell(String path, String raw, String kind) {
            if ("AMOUNT".equals(kind)) {
                String cleaned = raw.replace("₹", "").replace(",", "").trim();
                try {
                    fields.add(new ExtractedField(path, Optional.of(raw), Optional.of(new ExtractedValue.MoneyRead(Money.of(cleaned))),
                            CertificateReading.READ_CONFIDENCE, Optional.empty(), Optional.empty()));
                } catch (IllegalArgumentException e) {
                    notes.add("Not a number at " + path + ": " + raw);
                    missing = true;
                }
            } else {
                fields.add(new ExtractedField(path, Optional.of(raw), Optional.of(new ExtractedValue.TextRead(raw)),
                        CertificateReading.READ_CONFIDENCE, Optional.empty(), Optional.empty()));
            }
        }

        private void checkRequiredLines(String firstPart) {
            for (PrintedLine line : layout.lines()) {
                if (line.path().startsWith(firstPart + ".") && !foundLines.contains(line.path())) {
                    notes.add("Not found: " + line.path() + " (" + line.label() + ")");
                    missing = true;
                }
            }
        }

        private static boolean isIgnored(String stripped) {
            String lower = stripped.toLowerCase(Locale.ROOT);
            return lower.contains(EMPTY_PART_MARKER)
                    || lower.startsWith("gross total")
                    || stripped.startsWith("*")
                    || stripped.startsWith("###");
        }

        private static boolean looksLikeDataRow(String[] cells) {
            for (String cell : cells) {
                String trimmed = cell.trim();
                if (!trimmed.isEmpty()) {
                    return startsWithDigit(trimmed);
                }
            }
            return false;
        }

        private static boolean startsWithDigit(String text) {
            return !text.isEmpty() && Character.isDigit(text.charAt(0));
        }

        private static String cellAt(String[] cells, int index) {
            return index >= 0 && index < cells.length ? cells[index].trim() : "";
        }

        private static int indexOfCell(String[] cells, String heading) {
            for (int i = 0; i < cells.length; i++) {
                if (heading.equals(cells[i].trim())) {
                    return i;
                }
            }
            return -1;
        }

        private static String stripCarets(String line) {
            String trimmed = line.trim();
            int start = 0;
            int end = trimmed.length();
            while (start < end && trimmed.charAt(start) == '^') {
                start++;
            }
            while (end > start && trimmed.charAt(end - 1) == '^') {
                end--;
            }
            return trimmed.substring(start, end).trim();
        }
    }
}
