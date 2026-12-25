package com.thiru.wealthlens.tax.planning.documents.parser;

import com.thiru.wealthlens.tax.engine.api.CertificateLayout;
import com.thiru.wealthlens.tax.engine.api.CertificateLayout.PartHeading;
import com.thiru.wealthlens.tax.engine.api.CertificateLayout.PrintedLine;
import com.thiru.wealthlens.tax.engine.api.CertificateLayout.PrintedTable;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.documents.ingest.ExtractedField;
import com.thiru.wealthlens.tax.planning.documents.ingest.ExtractedValue;
import com.thiru.wealthlens.tax.planning.documents.ingest.FieldLocation;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParseOutcome;
import com.thiru.wealthlens.tax.planning.documents.parser.LabelMatch.Found;
import com.thiru.wealthlens.tax.planning.documents.parser.PrintedText.Word;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Reads a statement whose parts print the same tables again and again, as the AIS (Form No. 168) prints an item row and its
 * detail under each part (W-455b, C2a). The words — headings, labels, columns — are the layout's; how they repeat is this
 * reader's: the first part's lines each by its value on the line below its label; every later part found by its heading
 * wherever it prints, running to the next part found; in a part, each header the layout's tables print, read by the table
 * whose every heading it prints (the most columns where several do). A table under the {@code item} path starts an item, one
 * under {@code detail} is that item's detail, any other is read under its own path. A category printed just above an item's
 * header names it and the items after it. Of the text no table claims, only what looks like a data row (a number first) is
 * kept as unmapped: the rest is the page's furniture, which prints the PAN and the name (C4a).
 */
final class StatementReading {

    private static final String ITEM = "item";
    private static final String DETAIL = "detail";
    /** How many lines a table's header may wrap to: the tax payments' header wraps to five (sources row 35). */
    private static final int HEADER_LINES = 8;

    private StatementReading() {
    }

    /**
     * @param layout the year's layout of the statement, if the year prescribes it
     * @param form the form's name as a reason names it, e.g. "Form No. 168"
     */
    static DocumentReading read(DocumentContent content, TaxYearId year, Optional<CertificateLayout> layout, String form,
            IsolatedPdfRead reader) {
        if (layout.isEmpty()) {
            return CertificateReading.failed("No " + form + " layout is in force in " + year.label());
        }
        PdfText text = reader.words(content);
        return CertificateReading.unread(text).orElseGet(() -> new Matching(layout.get(), text.words(), form).read());
    }

    /** Where a part prints: from after its heading to the next part's heading. */
    private record Span(PartHeading part, int from, int to) {
    }

    private static final class Matching {

        private final CertificateLayout layout;
        private final List<Word> words;
        private final String form;
        private final Set<Word> claimed = Collections.newSetFromMap(new IdentityHashMap<>());
        private final List<ExtractedField> fields = new ArrayList<>();
        private final List<String> notes = new ArrayList<>();
        private boolean missing;

        Matching(CertificateLayout layout, List<Word> words, String form) {
            this.layout = layout;
            this.words = words;
            this.form = form;
        }

        DocumentReading read() {
            PartHeading first = layout.parts().get(0);
            Optional<Found> opening = LabelMatch.find(words, 0, first.heading());
            if (opening.isEmpty()) {
                return CertificateReading.failed("Not a " + form + ": no " + first.heading());
            }
            List<Span> spans = spans(opening.get().end());
            readFirst(first, opening.get().end(), spans.isEmpty() ? words.size() : spans.get(0).from());
            spans.forEach(this::readPart);
            List<String> unmapped = unmapped(spans);
            ParseOutcome outcome = missing || !unmapped.isEmpty() ? ParseOutcome.PARTIAL : ParseOutcome.SUCCESS;
            return new DocumentReading(outcome, fields, unmapped, notes);
        }

        /** Every later part where its heading prints, in printed order, each running to the next. */
        private List<Span> spans(int from) {
            List<Span> found = new ArrayList<>();
            for (PartHeading part : layout.parts().subList(1, layout.parts().size()).stream().filter(this::isPrinted).toList()) {
                Optional<Found> heading = LabelMatch.find(words, from, part.heading());
                heading.ifPresentOrElse(at -> {
                    claimed.addAll(at.label());
                    found.add(new Span(part, words.indexOf(at.label().get(0)), at.end()));
                }, () -> notes.add(part.heading() + " is not in this " + form));
            }
            found.sort(Comparator.comparingInt(Span::from));
            List<Span> spans = new ArrayList<>();
            for (int at = 0; at < found.size(); at++) {
                int to = at + 1 < found.size() ? found.get(at + 1).from() : words.size();
                spans.add(new Span(found.get(at).part(), found.get(at).to(), to));
            }
            return spans;
        }

        /** A part whose path begins another's ({@code partB} of {@code partB1}) only declares the tables they share. */
        private boolean isPrinted(PartHeading part) {
            return layout.parts().stream().noneMatch(other -> other != part && other.path().startsWith(part.path()));
        }

        /** The first part's lines, each label printed in a row of labels and its value on the line below, under the label. */
        private void readFirst(PartHeading first, int from, int to) {
            for (PrintedLine line : layout.lines()) {
                if (!line.path().startsWith(first.path() + ".")) {
                    continue;
                }
                Optional<List<Word>> label = HeadingMatch.find(words, from, to, line.label(), claimed);
                List<Word> value = label.map(found -> below(found, to)).orElse(List.of());
                if (value.isEmpty()) {
                    notes.add("Not found: " + line.path() + " (" + line.label() + ")");
                    missing = true;
                } else {
                    String text = value.stream().map(Word::text).collect(Collectors.joining(" "));
                    fields.add(new ExtractedField(line.path(), Optional.of(text), Optional.of(new ExtractedValue.TextRead(text)),
                            CertificateReading.READ_CONFIDENCE, Optional.of(place(value)), Optional.empty()));
                }
            }
        }

        /** The words on the line below the label's last line that sit under the label. */
        private List<Word> below(List<Word> label, int to) {
            int line = label.get(label.size() - 1).line() + 1;
            float left = (float) label.stream().mapToDouble(Word::left).min().orElseThrow();
            float right = (float) label.stream().mapToDouble(Word::right).max().orElseThrow();
            return words.subList(words.indexOf(label.get(0)), to).stream()
                    .filter(word -> word.line() == line && word.right() > left && word.left() < right).toList();
        }

        /** One part: each header it prints read as the table that prints it, items numbered in printed order. */
        private void readPart(Span span) {
            List<PrintedTable> tables = layout.tables().stream().filter(table -> serves(table, span.part())).toList();
            Item item = new Item(span.part().path());
            int at = span.from();
            while (at < span.to()) {
                Word first = words.get(at);
                boolean header = !claimed.contains(first) && startsLine(at)
                        && tables.stream().anyMatch(table -> firstToken(table).equals(LabelMatch.normal(first.text())));
                at = header ? readTable(at, headerEnd(at, span.to()), tables, item) : at + 1;
            }
        }

        /**
         * A table serves the part it is declared in and, declared in a part whose path begins the part's own ({@code partB}
         * of {@code partB1}), every such part: the item and detail tables every part of Part B prints.
         */
        private static boolean serves(PrintedTable table, PartHeading part) {
            String declaredIn = table.path().substring(0, table.path().indexOf('.'));
            return part.path().startsWith(declaredIn);
        }

        private static String firstToken(PrintedTable table) {
            return LabelMatch.normal(table.columns().get(0).heading().trim().split("\\s+")[0]);
        }

        private boolean startsLine(int at) {
            return at == 0 || words.get(at - 1).line() != words.get(at).line();
        }

        /** The header runs to the first line, within its reach, that starts with a number or another header's first word. */
        private int headerEnd(int from, int to) {
            int firstLine = words.get(from).line();
            int at = from;
            while (at < to && words.get(at).line() <= firstLine + HEADER_LINES
                    && (words.get(at).line() == firstLine || !startsLine(at) || !startsRow(words.get(at), words.get(from)))) {
                at++;
            }
            return at;
        }

        private static boolean startsRow(Word word, Word header) {
            return Character.isDigit(word.text().charAt(0)) || word.text().equals(header.text());
        }

        private int readTable(int from, int to, List<PrintedTable> tables, Item item) {
            Optional<PrintedTable> table = tables.stream().filter(candidate -> printsEveryHeading(candidate, from, to))
                    .max(Comparator.comparingInt(candidate -> candidate.columns().size()));
            if (table.isEmpty()) {
                String header = words.subList(from, to).stream().filter(word -> word.line() == words.get(from).line()).map(Word::text)
                        .collect(Collectors.joining(" "));
                notes.add("Not read: a table headed \"" + header + "\" in " + item.part + ", which the layout does not print");
                missing = true;
                return to;
            }
            Optional<String> path = item.pathFor(table.get());
            if (path.isEmpty()) {
                notes.add("Not read: a second " + table.get().path() + " under " + item.current());
                missing = true;
                return to;
            }
            TableReading.Reading reading = TableReading.repeated(words, from, to, table.get(), path.get(), claimed);
            missing |= !reading.complete();
            notes.addAll(reading.notes());
            if (!reading.fields().isEmpty()) {
                item.read(table.get(), reading.fields(), category(from)).ifPresent(fields::add);
                fields.addAll(reading.fields());
            }
            return Math.max(reading.end(), from + 1);
        }

        private boolean printsEveryHeading(PrintedTable table, int from, int to) {
            Set<Word> scratch = Collections.newSetFromMap(new IdentityHashMap<>());
            scratch.addAll(claimed);
            return table.columns().stream().allMatch(column -> HeadingMatch.find(words, from, to, column.heading(), scratch)
                    .map(scratch::addAll).isPresent());
        }

        /** The line just above a header, where it prints no number and no one has claimed it: a category such as "Salary". */
        private Optional<ExtractedField> category(int header) {
            int line = words.get(header).line() - 1;
            List<Word> above = words.subList(0, header).stream().filter(word -> word.line() == line).toList();
            if (above.isEmpty() || above.stream().anyMatch(word -> claimed.contains(word) || word.text().chars().anyMatch(Character::isDigit))) {
                return Optional.empty();
            }
            claimed.addAll(above);
            String text = above.stream().map(Word::text).collect(Collectors.joining(" "));
            return Optional.of(new ExtractedField("category", Optional.of(text), Optional.of(new ExtractedValue.TextRead(text)),
                    CertificateReading.READ_CONFIDENCE, Optional.of(place(above)), Optional.empty()));
        }

        /**
         * What looks like a data row inside a part that no table claimed, line by line: a number first. A page's furniture, a
         * note or a heading is not kept, since the furniture prints the PAN and the name (sources row 37).
         */
        private List<String> unmapped(List<Span> spans) {
            Map<Integer, List<Word>> byLine = new TreeMap<>();
            for (Span span : spans) {
                for (Word word : words.subList(span.from(), span.to())) {
                    if (!claimed.contains(word)) {
                        byLine.computeIfAbsent(word.line(), line -> new ArrayList<>()).add(word);
                    }
                }
            }
            return byLine.values().stream().filter(line -> Character.isDigit(line.get(0).text().charAt(0)))
                    .map(line -> line.stream().map(Word::text).collect(Collectors.joining(" "))).toList();
        }

        private static FieldLocation place(List<Word> cell) {
            Word first = cell.get(0);
            List<Word> onPage = cell.stream().filter(word -> word.page() == first.page()).toList();
            float left = (float) onPage.stream().mapToDouble(Word::left).min().orElseThrow();
            float right = (float) onPage.stream().mapToDouble(Word::right).max().orElseThrow();
            float top = (float) onPage.stream().mapToDouble(Word::top).min().orElseThrow();
            float bottom = (float) onPage.stream().mapToDouble(Word::bottom).max().orElseThrow();
            return new FieldLocation(first.page(), left, top, right - left, bottom - top);
        }
    }

    /** The items of one part as they are read: how many, the category in force and whether the last has its detail yet. */
    private static final class Item {

        private final String part;
        private int count;
        private boolean hasDetail;
        private Optional<ExtractedField> category = Optional.empty();

        Item(String part) {
            this.part = part;
        }

        String current() {
            return part + "." + ITEM + count;
        }

        /** The path the table's rows are read under; none for a second detail under one item, or a detail before any item. */
        Optional<String> pathFor(PrintedTable table) {
            if (table.path().endsWith("." + ITEM)) {
                return Optional.of(part + "." + ITEM + (count + 1));
            }
            if (table.path().contains("." + DETAIL + ".")) {
                return count == 0 || hasDetail ? Optional.empty() : Optional.of(current() + "." + DETAIL);
            }
            return Optional.of(table.path());
        }

        /** Counts a table read with rows; for an item, its category: the one printed above it, else the one in force. */
        Optional<ExtractedField> read(PrintedTable table, List<ExtractedField> rows, Optional<ExtractedField> printed) {
            if (table.path().contains("." + DETAIL + ".")) {
                hasDetail = true;
                return Optional.empty();
            }
            if (!table.path().endsWith("." + ITEM)) {
                return Optional.empty();
            }
            count++;
            hasDetail = false;
            if (printed.isPresent()) {
                category = printed;
            }
            return category.map(field -> new ExtractedField(current() + ".category", field.rawText(), field.interpretedValue(),
                    field.confidence(), field.location(), field.mappedTo()));
        }
    }
}
