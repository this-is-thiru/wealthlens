package com.thiru.wealthlens.portfolio.importing.service.parser;

import com.thiru.wealthlens.portfolio.holding.dto.BrokerHolding;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingStatement;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal.Reason;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a Fyers holdings statement CSV exactly as the owner's 2026-12-02 sample writes it (W-355a, D-1181; {@code plans/W-355.md (tag docs-history-m6)}
 * §4): UTF-8 text, label lines (client name, id, PAN — never read), the statement's date, a summary, then the 9-column header and
 * one holding per line. Only what the sample shows is accepted (NSE equity, whole shares); anything else refuses the file, naming
 * the line, column and value.
 */
public final class FyersHoldings {

    static final List<String> HEADER = List.of("Name", "Qty", "Buy price", "Invested value", "Current value", "Unrealised P&L",
            "Unrealised P&L %", "Previous close", "ISIN");

    private static final List<String> TITLE = List.of("Report Title", "Holding statements report");

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(ResolverStyle.STRICT);

    /** Two decimals, thousands grouped by commas in threes, as every quantity and price of the sample is ({@code 1,775.00}). */
    private static final Pattern NUMBER = Pattern.compile("\\d{1,3}(,\\d{3})*\\.\\d{2}");

    /** Every name of the sample: an NSE equity symbol ({@code NSE:HDFCBANK-EQ}, an ETF too). */
    private static final Pattern NAME = Pattern.compile("NSE:[A-Z0-9&-]+-EQ");

    /** What every statement read so far writes as an ISIN; Zerodha's is checked against it too (W-355b). */
    static final Pattern ISIN = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}\\d");

    /** The sample writes every quantity to two decimals. */
    private static final int QUANTITY_DECIMALS = 2;

    /** Half a paisa: {@code Invested value} equals Qty × Buy price on every line of the sample. */
    private static final double HALF_PAISA = 0.005;

    private FyersHoldings() {
    }

    public static HoldingStatement read(InputStream file) {
        String[] lines = text(file).split("\n", -1);
        if (!CsvLine.fields(lines[0], 1).equals(TITLE)) {
            throw FileRefusal.of(Reason.NOT_THIS_BROKERS_FILE, "Not a Fyers holdings statement: its first line does not read " + String.join(",", TITLE));
        }
        LocalDate statementDate = null;
        int header = -1;
        for (int index = 1; index < lines.length && header < 0; index++) {
            if (lines[index].isEmpty()) {
                continue;
            }
            List<String> fields = CsvLine.fields(lines[index], index + 1);
            if (fields.equals(HEADER)) {
                header = index;
            } else if (fields.size() == 2 && fields.getFirst().equals("Date")) {
                statementDate = date(fields.get(1), index + 1);
            }
        }
        if (header < 0) {
            throw FileRefusal.of(Reason.NOT_THIS_BROKERS_FILE, "No Fyers holdings header found: a line reading " + String.join(", ", HEADER));
        }
        if (statementDate == null) {
            throw FileRefusal.of(Reason.NOT_THIS_BROKERS_FILE, "The Fyers holdings statement names no Date above its header");
        }
        return new HoldingStatement(statementDate, QUANTITY_DECIMALS, false, holdings(lines, header));
    }

    private static List<BrokerHolding> holdings(String[] lines, int header) {
        List<BrokerHolding> holdings = new ArrayList<>();
        Map<String, Integer> rowOfIsin = new HashMap<>();
        for (int index = header + 1; index < lines.length; index++) {
            if (lines[index].isEmpty()) {
                continue;
            }
            BrokerHolding holding = holding(new Line(index + 1, CsvLine.fields(lines[index], index + 1)));
            Integer earlier = rowOfIsin.putIfAbsent(holding.isin(), holding.row());
            if (earlier != null) {
                throw FileRefusal.atRow(Reason.HOLDING_LISTED_TWICE, holding.row(), "Rows " + earlier + " and " + holding.row() + " both hold ISIN " + holding.isin()
                        + "; the statement lists each holding once");
            }
            holdings.add(holding);
        }
        if (holdings.isEmpty()) {
            throw FileRefusal.of(Reason.NOTHING_IN_FILE, "The Fyers holdings statement holds no holding below its header");
        }
        return holdings;
    }

    private static LocalDate date(String value, int lineNumber) {
        try {
            return LocalDate.parse(value, DATE);
        } catch (DateTimeParseException notADate) {
            throw FileRefusal.atCell(lineNumber, "Date", "Row " + lineNumber + ", Date: \"" + value + "\" — the statement writes it as 02/12/2026");
        }
    }

    private static String text(InputStream file) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(file.readAllBytes())).toString();
        } catch (CharacterCodingException notUtf8) {
            throw FileRefusal.of(Reason.NOT_THIS_BROKERS_FILE, "The Fyers holdings statement is not UTF-8 text");
        } catch (IOException unreadable) {
            throw new UncheckedIOException("The uploaded file could not be read", unreadable);
        }
    }

    private static BrokerHolding holding(Line line) {
        String name = line.matching("Name", NAME, "the statement names an NSE share as NSE:SYMBOL-EQ");
        double quantity = line.number("Qty");
        if (quantity != Math.rint(quantity) || quantity <= 0) {
            throw line.refused("Qty", line.value("Qty"), "shares are held in whole numbers above 0");
        }
        double price = line.number("Buy price");
        if (price <= 0) {
            throw line.refused("Buy price", line.value("Buy price"), "must be above 0");
        }
        double invested = line.number("Invested value");
        if (Math.abs(invested - quantity * price) >= HALF_PAISA) {
            throw line.refused("Invested value", line.value("Invested value"), "not Qty × Buy price (" + quantity * price + ")");
        }
        String isin = line.matching("ISIN", ISIN, "an ISIN is 12 characters: 2 letters, 9 letters or digits, a digit");
        return new BrokerHolding(line.number(), name, isin, quantity, Optional.of(price), Optional.of(AssetType.EQUITY));
    }

    /** One holding line's fields, read by column name; a refusal names the line (the row a spreadsheet shows), column and value. */
    private record Line(int number, List<String> fields) {

        Line {
            if (fields.size() != HEADER.size()) {
                throw FileRefusal.atRow(Reason.ROW_NOT_READ, number, "Row " + number + ": " + fields.size() + " fields; the statement writes " + HEADER.size());
            }
        }

        String value(String column) {
            return fields.get(HEADER.indexOf(column));
        }

        ExplainedRefusalException refused(String column, String value, String reason) {
            return FileRefusal.atCell(number, column, "Row " + number + ", " + column + ": \"" + value + "\" — " + reason);
        }

        String matching(String column, Pattern pattern, String reason) {
            Matcher matcher = pattern.matcher(value(column));
            if (!matcher.matches()) {
                throw refused(column, value(column), reason);
            }
            return value(column);
        }

        double number(String column) {
            String value = value(column);
            if (!NUMBER.matcher(value).matches()) {
                throw refused(column, value, "the statement writes a number as 9,999.99");
            }
            return Double.parseDouble(value.replace(",", ""));
        }
    }
}
