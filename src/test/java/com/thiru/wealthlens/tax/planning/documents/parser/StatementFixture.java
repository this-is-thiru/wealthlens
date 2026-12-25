package com.thiru.wealthlens.tax.planning.documents.parser;

import com.thiru.wealthlens.tax.engine.api.CertificateLayout;
import com.thiru.wealthlens.tax.engine.api.CertificateLayout.PrintedColumn;
import com.thiru.wealthlens.tax.engine.api.CertificateLayout.PrintedTable;
import java.io.ByteArrayOutputStream;
import java.util.List;
import org.openpdf.text.DocumentException;
import org.xhtmlrenderer.pdf.ITextRenderer;

/**
 * Statements for the AIS parser's tests, rendered from HTML laid out as the portal's AIS PDF is (W-455b; {@code
 * sources/2026-12-04-ais-import.md} rows 31 – 37): part headings as lines, Part A's labels in a row with their values on the
 * row below, each item's header and row, then its detail's header and rows, a category line above an item. The headings come
 * from the year's layout; the values are the test's own.
 */
final class StatementFixture {

    private final CertificateLayout layout;
    private final StringBuilder html = new StringBuilder("<html><head><style>@page { size: A4 landscape; } body { font-family: serif; font-size: 8pt; }"
            + " table { width: 100%; border-collapse: collapse; margin-bottom: 6pt; } td { border: 0.5pt solid black; padding: 2pt;"
            + " vertical-align: top; } table.a td { border: none; } p { margin: 4pt 0; }</style></head><body>");

    StatementFixture(CertificateLayout layout) {
        this.layout = layout;
    }

    /** A line of text: a part's heading, a category, a note or the page's furniture. */
    StatementFixture line(String text) {
        html.append("<p>").append(text).append("</p>");
        return this;
    }

    /** A row of labels and the row of their values below, as Part A prints them. */
    StatementFixture labels(List<String> labels, List<String> values) {
        html.append("<table class=\"a\"><tr>");
        labels.forEach(label -> html.append("<td>").append(label).append("</td>"));
        html.append("</tr><tr>");
        values.forEach(value -> html.append("<td>").append(value).append("</td>"));
        html.append("</tr></table>");
        return this;
    }

    /** The layout's table at {@code path}: its headings, then each row's cells in column order ({@code <br/>} wraps a cell). */
    StatementFixture table(String path, List<List<String>> rows) {
        PrintedTable table = layout.tables().stream().filter(candidate -> candidate.path().equals(path)).findFirst().orElseThrow();
        return table(table.columns().stream().map(PrintedColumn::heading).toList(), rows);
    }

    /** A table with headings of the test's own, such as one the layout does not print. */
    StatementFixture table(List<String> headings, List<List<String>> rows) {
        html.append("<table><tr>");
        headings.forEach(heading -> html.append("<td>").append(heading).append("</td>"));
        html.append("</tr>");
        for (List<String> row : rows) {
            html.append("<tr>");
            row.forEach(cell -> html.append("<td>").append(cell).append("</td>"));
            html.append("</tr>");
        }
        html.append("</table>");
        return this;
    }

    byte[] pdf() throws DocumentException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ITextRenderer renderer = new ITextRenderer();
        renderer.setDocumentFromString(html + "</body></html>");
        renderer.layout();
        renderer.createPDF(out);
        return out.toByteArray();
    }
}
