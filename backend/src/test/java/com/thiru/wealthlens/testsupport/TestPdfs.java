package com.thiru.wealthlens.testsupport;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.openpdf.text.Document;
import org.openpdf.text.DocumentException;
import org.openpdf.text.FontFactory;
import org.openpdf.text.Paragraph;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfWriter;

/** Small PDFs built in the test, so a limit is tested at its edge without a file checked in (W-131b). */
public final class TestPdfs {

    private TestPdfs() {
    }

    /** A PDF of {@code pages} pages, each saying its number. */
    public static byte[] pages(int pages) {
        return build(pages, false);
    }

    /** A one-page PDF that opens only with the password "open". */
    public static byte[] locked() {
        return build(1, true);
    }

    /** A page printing {@code text} once in 10-point Helvetica, its first character starting at {@code left}. */
    public static byte[] line(String text, float left) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document();
        PdfWriter writer = PdfWriter.getInstance(document, out);
        document.open();
        PdfContentByte canvas = writer.getDirectContent();
        canvas.beginText();
        canvas.setFontAndSize(FontFactory.getFont(FontFactory.HELVETICA).getCalculatedBaseFont(false), 10);
        canvas.setTextMatrix(left, 700);
        canvas.showText(text);
        canvas.endText();
        document.close();
        return out.toByteArray();
    }

    private static byte[] build(int pages, boolean locked) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document();
        try {
            PdfWriter writer = PdfWriter.getInstance(document, out);
            if (locked) {
                writer.setEncryption("open".getBytes(StandardCharsets.US_ASCII), "owner".getBytes(StandardCharsets.US_ASCII),
                        PdfWriter.ALLOW_PRINTING, PdfWriter.ENCRYPTION_AES_128);
            }
            document.open();
            for (int page = 1; page <= pages; page++) {
                document.newPage();
                document.add(new Paragraph("Page " + page));
            }
        } catch (DocumentException e) {
            throw new IllegalStateException("A test PDF could not be built", e);
        }
        document.close();
        return out.toByteArray();
    }
}
