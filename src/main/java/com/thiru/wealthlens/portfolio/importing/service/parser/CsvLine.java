package com.thiru.wealthlens.portfolio.importing.service.parser;

import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal.Reason;
import java.util.ArrayList;
import java.util.List;

/**
 * One line of a broker's CSV export, split into its fields as the owner's Fyers sample writes them (W-440c4, D-1061): fields separated
 * by commas; a field holding a comma or a quote is wrapped in quotes, a quote inside it doubled. A quote anywhere else, or a quoted
 * field left open at the line's end, is refused rather than guessed at.
 */
public final class CsvLine {

    private CsvLine() {
    }

    public static List<String> fields(String line, int lineNumber) {
        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        int index = 0;
        while (true) {
            if (index < line.length() && line.charAt(index) == '"') {
                index = quoted(line, index + 1, field, lineNumber);
            } else {
                while (index < line.length() && line.charAt(index) != ',') {
                    if (line.charAt(index) == '"') {
                        throw FileRefusal.atRow(Reason.ROW_NOT_READ, lineNumber, "Row " + lineNumber + ": a quote inside an unquoted field");
                    }
                    field.append(line.charAt(index++));
                }
            }
            fields.add(field.toString());
            field.setLength(0);
            if (index >= line.length()) {
                return fields;
            }
            if (line.charAt(index) != ',') {
                throw FileRefusal.atRow(Reason.ROW_NOT_READ, lineNumber, "Row " + lineNumber + ": text after a quoted field's closing quote");
            }
            index++;
        }
    }

    /** Reads a quoted field from just after its opening quote; returns the index just after its closing quote. */
    private static int quoted(String line, int start, StringBuilder field, int lineNumber) {
        int index = start;
        while (index < line.length()) {
            char next = line.charAt(index);
            if (next != '"') {
                field.append(next);
                index++;
            } else if (index + 1 < line.length() && line.charAt(index + 1) == '"') {
                field.append('"');
                index += 2;
            } else {
                return index + 1;
            }
        }
        throw FileRefusal.atRow(Reason.ROW_NOT_READ, lineNumber, "Row " + lineNumber + ": a quoted field is not closed");
    }
}
