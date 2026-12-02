package com.thiru.wealthlens.taxplanning.gazette;

import com.itextpdf.text.ExceptionConverter;
import com.itextpdf.text.pdf.PdfReader;
import com.itextpdf.text.pdf.parser.PdfTextExtractor;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.json.JsonMapper;

/**
 * The child process that reads a Gazette copy (W-398f, {@code DR 14} O6 "Parsing isolation"): with {@code PdfReadChild} the only
 * code that hands untrusted bytes to iText. It reads the copy from stdin and the terms from its one argument, writes one
 * {@link GazetteReading} as JSON to stdout and exits; it has no Spring, no rule pack and no database, so a hostile copy that takes
 * it over reaches nothing but this process.
 *
 * <p>The copy is read page by page, and the first page by which it has named any of {@code leadWhenAny}, or all of
 * {@code leadWhenAll}, makes it a lead — page 1 alone missed the Finance Act, 2026 and the Income-tax Rules, 2026 (English from
 * page 1,533; {@code sources/2026-11-07-gazette-watch-window.md}). That page and the next two are searched for "section N of the
 * Income-tax Act, 1961 / 2025".
 */
public final class GazetteReadChild {

    private static final int PAGES_AFTER_MATCH = 2;

    private static final Pattern SECTION_OF_ACT = Pattern.compile(
            "(?i:\\bsection)\\s+(\\d+[A-Z]*)\\s+(?i:of\\s+the\\s+income-tax\\s+act),\\s*(1961|2025)");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private GazetteReadChild() {
    }

    /** @param args one {@link GazetteReading.Terms} as JSON */
    public static void main(String[] args) throws IOException {
        GazetteReading.Terms terms = JSON.readValue(args[0], GazetteReading.Terms.class);
        GazetteReading reply = read(System.in.readAllBytes(), terms);
        // The reply is the process's output, not a log line: FileDescriptor.out, so no logger can interleave with it.
        try (OutputStream out = new FileOutputStream(FileDescriptor.out)) {
            JSON.writeValue(out, reply);
        }
    }

    static GazetteReading read(byte[] pdf, GazetteReading.Terms terms) {
        PdfReader reader;
        try {
            reader = new PdfReader(pdf);
        } catch (IOException | ExceptionConverter e) {
            return unreadable(e);
        }
        try {
            return search(reader, lowered(terms.leadWhenAny()), lowered(terms.leadWhenAll()));
        } catch (IOException | ExceptionConverter e) {
            return unreadable(e);
        } finally {
            reader.close();
        }
    }

    private static GazetteReading search(PdfReader reader, List<String> any, List<String> all) throws IOException {
        Set<String> seen = new LinkedHashSet<>();
        for (int page = 1; page <= reader.getNumberOfPages(); page++) {
            String lower = normalised(PdfTextExtractor.getTextFromPage(reader, page)).toLowerCase(Locale.ROOT);
            any.stream().filter(lower::contains).forEach(seen::add);
            all.stream().filter(lower::contains).forEach(seen::add);
            if (any.stream().anyMatch(seen::contains) || (!all.isEmpty() && seen.containsAll(all))) {
                return new GazetteReading(GazetteReading.Outcome.READ, page, List.copyOf(seen), sections(reader, page), "");
            }
        }
        return new GazetteReading(GazetteReading.Outcome.READ, 0, List.of(), List.of(), "");
    }

    private static List<String> sections(PdfReader reader, int page) throws IOException {
        Set<String> sections = new TreeSet<>();
        int last = Math.min(reader.getNumberOfPages(), page + PAGES_AFTER_MATCH);
        for (int read = page; read <= last; read++) {
            Matcher section = SECTION_OF_ACT.matcher(normalised(PdfTextExtractor.getTextFromPage(reader, read)));
            while (section.find()) {
                sections.add(section.group(2) + " s." + section.group(1));
            }
        }
        return List.copyOf(sections);
    }

    /** One line of text, and the Gazette's hyphenation as typeset ("Income -tax") read as the word it is. */
    private static String normalised(String text) {
        return text.replaceAll("\\s+", " ").replaceAll("\\s*-\\s*", "-");
    }

    private static List<String> lowered(List<String> terms) {
        return terms.stream().map(term -> term.toLowerCase(Locale.ROOT)).toList();
    }

    private static GazetteReading unreadable(Exception e) {
        Throwable cause = e instanceof ExceptionConverter converter ? converter.getException() : e;
        return new GazetteReading(GazetteReading.Outcome.UNREADABLE, 0, List.of(), List.of(), String.valueOf(cause.getMessage()));
    }
}
