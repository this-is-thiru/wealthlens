package com.thiru.wealthlens.portfolio.event.service.parser;

import com.thiru.wealthlens.portfolio.event.dto.ExchangeFileRefusal;
import com.thiru.wealthlens.portfolio.event.dto.ExchangeFileRefusal.Reason;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.service.parser.ExchangeCorporateActionParser.Column;
import com.thiru.wealthlens.portfolio.event.service.parser.ExchangeCorporateActionParser.ParsedCsv;
import com.thiru.wealthlens.portfolio.event.service.parser.ExchangeCorporateActionParser.ParsedRow;
import com.thiru.wealthlens.portfolio.event.service.parser.ExchangeCorporateActionParser.Proposal;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shared reader for the NSE and BSE corporate-action CSV exports (W-540q2): UTF-8 text, headers matched case-insensitively
 * with spacing, hyphens and underscores ignored, required columns enforced, rows classified into structural proposals,
 * pure non-structural noise (skipped and counted), or ambiguous rows left for human review. BSE breaks some fund rows
 * inside or after the name (W-540q3), so a short row takes the next line with it when that line can be no row of its own. A ratio is
 * proposed only from an explicit {@code new:old} token in the purpose; arithmetic on face values is never guessed.
 */
final class CorporateActionCsvReader {

    private static final List<Column> REQUIRED = List.of(Column.STOCK_CODE, Column.PURPOSE, Column.EX_DATE);

    private static final Pattern BONUS = Pattern.compile("\\bBONUS\\b");
    private static final Pattern SPLIT = Pattern.compile("\\bSPLIT\\b");
    private static final Pattern BUYBACK = Pattern.compile("\\bBUY[\\s-]?BACK\\b");
    private static final Pattern DEMERGER = Pattern.compile("\\bDEMERGER\\w*\\b");
    private static final Pattern RIGHTS = Pattern.compile("\\bRIGHTS?\\b");
    private static final Pattern DIVIDEND = Pattern.compile("\\bDIVIDEND\\b");
    private static final Pattern INTEREST = Pattern.compile("\\bINTEREST\\b");
    private static final Pattern GENERAL_MEETING =
            Pattern.compile("\\b(AGM|EGM|ANNUAL\\s+GENERAL\\s+MEETING|EXTRAORDINARY\\s+GENERAL\\s+MEETING)\\b");
    private static final Pattern RATIO = Pattern.compile("(?<![0-9.])([1-9][0-9]{0,8}):([1-9][0-9]{0,8})(?![0-9.])");
    private static final Pattern ISIN = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}[0-9]");
    private static final DateTimeFormatter MONTH_NAME_DATE = new DateTimeFormatterBuilder().parseCaseInsensitive()
            .appendPattern("dd-MMM-uuuu").toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter DAY_MONTH_NAME_YEAR = new DateTimeFormatterBuilder().parseCaseInsensitive()
            .appendPattern("dd MMM uuuu").toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT);
    /** Not the slash of "Rs 8/-" nor the comma of "1,000", which belong to an amount. */
    private static final Pattern PURPOSE_SEPARATOR = Pattern.compile("\\s*(?:/(?!-)|,(?!\\d)|;|\\+|&|\\band\\b)\\s*",
            Pattern.CASE_INSENSITIVE);
    private static final List<DateTimeFormatter> DATES = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("dd-MM-uuuu").withResolverStyle(ResolverStyle.STRICT),
            DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(ResolverStyle.STRICT),
            MONTH_NAME_DATE,
            DAY_MONTH_NAME_YEAR);

    private CorporateActionCsvReader() {
    }

    static ParsedCsv read(String exchange, Map<Column, List<String>> aliases, InputStream csv) {
        String[] lines = text(exchange, csv).replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        int headerIndex = firstNonBlank(lines);
        if (headerIndex < 0) {
            throw ExchangeFileRefusal.of(Reason.NOTHING_IN_FILE, "The " + exchange + " corporate-action CSV is empty: no header row");
        }
        List<String> header = fields(lines[headerIndex], headerIndex + 1);
        Map<Column, Integer> columns = columns(exchange, header, aliases);
        List<ParsedRow> rows = new ArrayList<>();
        int skippedNonStructural = 0;
        for (int index = headerIndex + 1; index < lines.length; index++) {
            if (lines[index].isBlank()) {
                continue;
            }
            int rowNumber = index + 1;
            List<String> fields = fields(lines[index], rowNumber);
            if (fields.size() < header.size() && index + 1 < lines.length && continuesTheRowBefore(lines[index + 1])) {
                index++;
                fields = fields(lines[index - 1] + lines[index], rowNumber);
            }
            if (fields.size() != header.size()) {
                throw ExchangeFileRefusal.atRow(rowNumber,
                        "Row " + rowNumber + ": " + fields.size() + " fields; the header has " + header.size());
            }
            String purpose = required(fields, columns, Column.PURPOSE, rowNumber, aliases);
            String upperPurpose = purpose.toUpperCase(Locale.ROOT);
            Set<CorporateActionType> types = structuralTypes(upperPurpose);
            if (types.isEmpty() && nonStructural(upperPurpose)) {
                skippedNonStructural++;
                continue;
            }
            rows.add(parsedRow(fields, columns, aliases, rowNumber, purpose, types));
        }
        return new ParsedCsv(List.copyOf(rows), skippedNonStructural);
    }

    /** Every row starts with its code, so a line that starts with a comma or a space is the rest of a broken one. */
    private static boolean continuesTheRowBefore(String line) {
        return line.startsWith(",") || line.startsWith(" ");
    }

    private static ParsedRow parsedRow(List<String> fields, Map<Column, Integer> columns,
                                       Map<Column, List<String>> aliases, int rowNumber, String purpose,
                                       Set<CorporateActionType> types) {
        String stockCode = required(fields, columns, Column.STOCK_CODE, rowNumber, aliases);
        String symbol = optional(fields, columns, Column.SYMBOL);
        if (symbol == null) {
            symbol = stockCode;
        }
        String companyName = optional(fields, columns, Column.COMPANY_NAME);
        if (companyName == null) {
            companyName = symbol;
        }
        String exDateValue = optional(fields, columns, Column.EX_DATE);
        String recordDateValue = optional(fields, columns, Column.RECORD_DATE);
        LocalDate exDate = date(exDateValue, rowNumber, display(aliases, Column.EX_DATE));
        LocalDate recordDate = date(recordDateValue, rowNumber, display(aliases, Column.RECORD_DATE));
        String rawIsin = optional(fields, columns, Column.ISIN);
        requireIsinShape(rawIsin, rowNumber, display(aliases, Column.ISIN));
        return new ParsedRow(stockCode, symbol, companyName, purpose, exDate, recordDate, rawIsin,
                proposal(types, purpose));
    }

    private static Map<Column, Integer> columns(String exchange, List<String> header, Map<Column, List<String>> aliases) {
        Map<String, Column> byAlias = new HashMap<>();
        aliases.forEach((column, names) -> names.forEach(name -> byAlias.put(normalize(name), column)));
        Map<Column, Integer> columns = new EnumMap<>(Column.class);
        for (int index = 0; index < header.size(); index++) {
            Column column = byAlias.get(normalize(header.get(index)));
            if (column != null && columns.putIfAbsent(column, index) != null) {
                throw ExchangeFileRefusal.of(Reason.NOT_THIS_EXCHANGES_FILE,
                        "The " + exchange + " corporate-action CSV header names " + display(aliases, column) + " more than once");
            }
        }
        List<String> missing = REQUIRED.stream().filter(column -> !columns.containsKey(column))
                .map(column -> display(aliases, column)).toList();
        if (!missing.isEmpty()) {
            throw ExchangeFileRefusal.of(Reason.NOT_THIS_EXCHANGES_FILE, "The " + exchange
                    + " corporate-action CSV is missing required column(s): "
                    + String.join(", ", missing) + "; header reads: " + String.join(", ", header));
        }
        return columns;
    }

    private static String required(List<String> fields, Map<Column, Integer> columns, Column column, int rowNumber,
                                   Map<Column, List<String>> aliases) {
        String value = optional(fields, columns, column);
        if (value == null) {
            throw ExchangeFileRefusal.atCell(rowNumber, display(aliases, column),
                    "Row " + rowNumber + ", " + display(aliases, column) + ": blank; every row carries it");
        }
        return value;
    }

    private static String optional(List<String> fields, Map<Column, Integer> columns, Column column) {
        Integer index = columns.get(column);
        if (index == null) {
            return null;
        }
        String value = fields.get(index).strip();
        return value.isEmpty() ? null : value;
    }

    private static String display(Map<Column, List<String>> aliases, Column column) {
        return aliases.get(column).getFirst();
    }

    private static void requireIsinShape(String isin, int rowNumber, String column) {
        if (isin != null && !ISIN.matcher(isin).matches()) {
            throw ExchangeFileRefusal.atCell(rowNumber, column, "Row " + rowNumber + ", " + column + ": \"" + isin
                    + "\" — an ISIN is 12 characters: 2 letters, 9 letters or digits, a digit");
        }
    }

    private static Proposal proposal(Set<CorporateActionType> types, String purpose) {
        if (types.size() != 1) {
            return new Proposal(null, null);
        }
        CorporateActionType type = types.iterator().next();
        String ratio = ratio(purpose);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", type.name());
        if (ratio != null) {
            payload.put("ratio", ratio);
        }
        return new Proposal(type, TJsonMapper.writeValueAsString(payload));
    }

    private static Set<CorporateActionType> structuralTypes(String upperPurpose) {
        EnumSet<CorporateActionType> types = EnumSet.noneOf(CorporateActionType.class);
        if (BONUS.matcher(upperPurpose).find()) {
            types.add(CorporateActionType.BONUS);
        }
        if (SPLIT.matcher(upperPurpose).find()) {
            types.add(CorporateActionType.STOCK_SPLIT);
        }
        if (BUYBACK.matcher(upperPurpose).find()) {
            types.add(CorporateActionType.BUYBACK);
        }
        if (DEMERGER.matcher(upperPurpose).find()) {
            types.add(CorporateActionType.DEMERGER);
        }
        if (RIGHTS.matcher(upperPurpose).find()) {
            types.add(CorporateActionType.RIGHTS_ISSUANCE);
        }
        return types;
    }

    /** Every part of the purpose is a dividend, meeting or interest; any other part needs the reviewer's eye. */
    private static boolean nonStructural(String upperPurpose) {
        for (String part : PURPOSE_SEPARATOR.split(upperPurpose)) {
            if (!DIVIDEND.matcher(part).find() && !INTEREST.matcher(part).find()
                    && !GENERAL_MEETING.matcher(part).find()) {
                return false;
            }
        }
        return true;
    }

    private static String ratio(String purpose) {
        Set<String> ratios = new LinkedHashSet<>();
        Matcher matcher = RATIO.matcher(purpose);
        while (matcher.find()) {
            ratios.add(matcher.group(1) + ":" + matcher.group(2));
        }
        return ratios.size() == 1 ? ratios.iterator().next() : null;
    }

    private static LocalDate date(String value, int rowNumber, String column) {
        if (value == null || "-".equals(value)) {
            return null;
        }
        for (DateTimeFormatter formatter : DATES) {
            LocalDate parsed = tryDate(value, formatter);
            if (parsed != null) {
                return parsed;
            }
        }
        throw ExchangeFileRefusal.atCell(rowNumber, column, "Row " + rowNumber + ", " + column + ": \"" + value
                + "\" — not a date (yyyy-MM-dd, dd-MM-yyyy, dd/MM/yyyy, dd-MMM-yyyy or dd MMM yyyy)");
    }

    private static LocalDate tryDate(String value, DateTimeFormatter formatter) {
        try {
            return LocalDate.parse(value, formatter);
        } catch (DateTimeParseException notADate) {
            return null;
        }
    }

    private static String normalize(String value) {
        return value.strip().replace('-', ' ').replace('_', ' ')
                .replaceAll("\\s+", " ").toUpperCase(Locale.ROOT).strip();
    }

    private static int firstNonBlank(String[] lines) {
        for (int index = 0; index < lines.length; index++) {
            if (!lines[index].isBlank()) {
                return index;
            }
        }
        return -1;
    }

    private static String text(String exchange, InputStream csv) {
        try {
            String decoded = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(csv.readAllBytes())).toString();
            return decoded.startsWith("\uFEFF") ? decoded.substring(1) : decoded;
        } catch (CharacterCodingException notUtf8) {
            throw ExchangeFileRefusal.of(Reason.NOT_THIS_EXCHANGES_FILE, "The " + exchange + " corporate-action CSV is not UTF-8 text");
        } catch (IOException unreadable) {
            throw new UncheckedIOException("The uploaded file could not be read", unreadable);
        }
    }

    /** One CSV line split into fields: commas separate, quotes wrap a field, doubled quotes are one quote (as broker parsers do). */
    private static List<String> fields(String line, int rowNumber) {
        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        int index = 0;
        while (true) {
            if (index < line.length() && line.charAt(index) == '"') {
                index = quoted(line, index + 1, field, rowNumber);
            } else {
                while (index < line.length() && line.charAt(index) != ',') {
                    if (line.charAt(index) == '"') {
                        throw ExchangeFileRefusal.atRow(rowNumber, "Row " + rowNumber + ": a quote inside an unquoted field");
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
                throw ExchangeFileRefusal.atRow(rowNumber, "Row " + rowNumber + ": text after a quoted field's closing quote");
            }
            index++;
        }
    }

    private static int quoted(String line, int start, StringBuilder field, int rowNumber) {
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
        throw ExchangeFileRefusal.atRow(rowNumber, "Row " + rowNumber + ": a quoted field is not closed");
    }
}
