package com.thiru.wealthlens.tax.planning.documents.parser;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.font.PDFontDescriptor;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

/**
 * A PDF's printed words with their places, page by page, top to bottom and left to right (W-126b): what L1 matches labels
 * against ({@code DR 06} G5.1). Places are in points, measured from the page's top left.
 */
record PrintedText(List<Word> words) {

    PrintedText {
        words = List.copyOf(words);
    }

    /** Two runs of text whose baselines are this close, in points, are on one line. */
    private static final float SAME_LINE = 2.0f;
    /** Two runs this close, in points, with no space between them, are one word. */
    private static final float SAME_WORD = 0.8f;

    /** One printed word: its page, its line's number in the whole document, its text and its box. */
    record Word(int page, int line, String text, float left, float right, float top, float bottom) {
    }

    /** One run of text as the PDF draws it, with where each of its characters starts and ends. */
    private record Run(String text, List<Float> lefts, List<Float> rights, float baseline, float top, float bottom) {

        float left() {
            return lefts.getFirst();
        }
    }

    /** @throws IOException where a page's content cannot be read */
    static PrintedText of(PDDocument document) throws IOException {
        Runs runs = new Runs();
        runs.writeText(document, Writer.nullWriter());
        return new PrintedText(runs.words);
    }

    private static int addLines(List<Word> words, List<Run> runs, int page, int firstLine) {
        List<Run> ordered = new ArrayList<>(runs);
        ordered.sort(Comparator.comparingDouble(Run::baseline).thenComparingDouble(Run::left));
        int line = firstLine;
        float lineBaseline = Float.NaN;
        List<Run> current = new ArrayList<>();
        for (Run run : ordered) {
            if (!current.isEmpty() && Math.abs(run.baseline() - lineBaseline) > SAME_LINE) {
                addWords(words, current, page, line++);
                current.clear();
            }
            if (current.isEmpty()) {
                lineBaseline = run.baseline();
            }
            current.add(run);
        }
        if (!current.isEmpty()) {
            addWords(words, current, page, line++);
        }
        return line;
    }

    private static void addWords(List<Word> words, List<Run> line, int page, int lineNumber) {
        line.sort(Comparator.comparingDouble(Run::left));
        Word previous = null;
        boolean spaceBefore = true;
        for (Run run : line) {
            String text = run.text();
            int start = 0;
            while (start < text.length()) {
                if (Character.isWhitespace(text.charAt(start))) {
                    spaceBefore = true;
                    start++;
                    continue;
                }
                int end = start;
                while (end < text.length() && !Character.isWhitespace(text.charAt(end))) {
                    end++;
                }
                Word word = new Word(page, lineNumber, text.substring(start, end), run.lefts().get(start),
                        run.rights().get(end - 1), run.top(), run.bottom());
                if (previous != null && !spaceBefore && word.left() - previous.right() < SAME_WORD) {
                    word = new Word(page, lineNumber, previous.text() + word.text(), previous.left(), word.right(),
                            Math.min(previous.top(), word.top()), Math.max(previous.bottom(), word.bottom()));
                    words.remove(words.size() - 1);
                }
                words.add(word);
                previous = word;
                spaceBefore = false;
                start = end;
            }
            spaceBefore = spaceBefore || text.isEmpty();
        }
    }

    /** Gathers each run a page draws, then sets the page's runs into words. */
    private static final class Runs extends PDFTextStripper {

        private final List<Word> words = new ArrayList<>();
        private final List<Run> page = new ArrayList<>();
        private final List<TextPosition> shown = new ArrayList<>();
        private int line;

        @Override
        protected void startPage(PDPage started) {
            page.clear();
        }

        @Override
        protected void showText(byte[] string) throws IOException {
            shown.clear();
            super.showText(string);
            if (!shown.isEmpty()) {
                page.add(run(shown));
            }
        }

        /** Keeps the glyph; not handed on, as the stripper's own layout of the text is not used. */
        @Override
        protected void processTextPosition(TextPosition glyph) {
            if (!glyph.getUnicode().isEmpty()) {
                shown.add(glyph);
            }
        }

        @Override
        protected void endPage(PDPage ended) {
            line = addLines(words, page, getCurrentPageNo(), line);
        }

        private static Run run(List<TextPosition> glyphs) {
            StringBuilder text = new StringBuilder();
            List<Float> lefts = new ArrayList<>();
            List<Float> rights = new ArrayList<>();
            for (TextPosition glyph : glyphs) {
                // One glyph may stand for several characters, as "fi" does
                String characters = glyph.getUnicode();
                float width = glyph.getWidth() / characters.length();
                for (int at = 0; at < characters.length(); at++) {
                    lefts.add(glyph.getX() + width * at);
                    rights.add(glyph.getX() + width * (at + 1));
                }
                text.append(characters);
            }
            TextPosition first = glyphs.getFirst();
            float baseline = first.getY();
            PDFontDescriptor font = first.getFont().getFontDescriptor();
            // A font that states no ascent or descent is measured by its glyph
            boolean measured = font != null && font.getAscent() != 0;
            float top = measured ? baseline - font.getAscent() / 1000 * first.getYScale() : baseline - first.getHeight();
            float bottom = measured ? baseline + Math.abs(font.getDescent()) / 1000 * first.getYScale() : baseline;
            return new Run(text.toString(), lefts, rights, baseline, top, bottom);
        }
    }
}
