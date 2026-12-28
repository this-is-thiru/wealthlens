package com.thiru.wealthlens.portfolio.importing.service.parser;

import com.thiru.wealthlens.portfolio.importing.dto.BrokerTrade;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal.Reason;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSettlement;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a Fyers tradebook CSV exactly as the owner's 2025-26 sample writes it (W-440c4, D-1061; {@code plans/W-440.md (tag docs-history-m6)} §3): UTF-8 text,
 * label lines (client name, id, PAN — never read), then the 11-column header, then one trade per line. The file names no exchange, so
 * the import names it for the whole file (D-1060 C7b), and no ISIN, so the instrument is its {@code Symbol code}, registered for
 * FYERS (W-440b). Strict until the owner eases it (D-1057 C3a).
 *
 * <p>{@code Product type} accepts {@code Delivery}, {@code -} (W-540g) or {@code Intraday}: Fyers does not document {@code -}, and the
 * owner's 2023-24 file writes it, so {@code Delivery} and {@code -} make a delivery trade; {@code Intraday} makes an intraday trade,
 * kept out of holdings (W-540j). The product is stored as given. An order id is {@code ="…"} around letters and digits, with
 * optional whitespace inside the quotes that Fyers sometimes writes.
 */
public final class FyersTradebook {

    static final List<String> HEADER = List.of("Symbol name", "Symbol code", "Date & time", "Side", "Product type", "Qty",
            "Traded price", "Total value", "Segment", "Exchange order ID", "OMS order ID");

    /**
     * The sample's rows are all {@code SELL}; a buy is taken as {@code BUY} in the same form (owner, D-1185) — any other text is
     * refused naming it, so a file writing buys otherwise records nothing.
     */
    private static final Map<String, TransactionType> SIDES = Map.of("BUY", TransactionType.BUY, "SELL", TransactionType.SELL);

    /** As the sample writes it: {@code 02 Apr 2025, 12:38:01 PM}, local to India (its download line says IST). */
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd MMM uuuu, hh:mm:ss a", Locale.ENGLISH)
            .withResolverStyle(ResolverStyle.STRICT);

    /** Two decimals, thousands grouped by commas in threes, as every number of the sample is ({@code 9,999.99}). */
    private static final Pattern NUMBER = Pattern.compile("\\d{1,3}(,\\d{3})*\\.\\d{2}");

    /** An id the file writes as a spreadsheet formula, {@code ="…"}, so a spreadsheet keeps its digits; Fyers pads some ids with spaces. */
    private static final Pattern ID = Pattern.compile("=\"\\s*([A-Za-z0-9]+)\\s*\"");

    /** The product types Fyers writes; {@code -} is undocumented but in the owner's 2023-24 file (W-540g). */
    private static final Set<String> PRODUCT_TYPES = Set.of("Delivery", "-", "Intraday");

    /** Half a paisa: {@code Total value} equals quantity × price on every row of the sample. */
    private static final double HALF_PAISA = 0.005;

    private FyersTradebook() {
    }

    public static List<BrokerTrade> read(InputStream file, String exchange, boolean allowEmpty) {
        String[] lines = text(file).split("\n", -1);
        int header = -1;
        for (int index = 0; index < lines.length && header < 0; index++) {
            if (!lines[index].isEmpty() && CsvLine.fields(lines[index], index + 1).equals(HEADER)) {
                header = index;
            }
        }
        if (header < 0) {
            throw FileRefusal.of(Reason.NOT_THIS_BROKERS_FILE, "No Fyers tradebook header found: a line reading " + String.join(", ", HEADER));
        }
        List<BrokerTrade> trades = new ArrayList<>();
        for (int index = header + 1; index < lines.length; index++) {
            if (!lines[index].isEmpty()) {
                trades.add(trade(new Line(index + 1, CsvLine.fields(lines[index], index + 1)), exchange));
            }
        }
        if (trades.isEmpty() && !allowEmpty) {
            throw FileRefusal.of(Reason.NOTHING_IN_FILE, "The Fyers tradebook holds no trade below its header");
        }
        return trades;
    }

    private static String text(InputStream file) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(file.readAllBytes())).toString();
        } catch (CharacterCodingException notUtf8) {
            throw FileRefusal.of(Reason.NOT_THIS_BROKERS_FILE, "The Fyers tradebook is not UTF-8 text");
        } catch (IOException unreadable) {
            throw new UncheckedIOException("The uploaded file could not be read", unreadable);
        }
    }

    private static BrokerTrade trade(Line line, String exchange) {
        String name = line.required("Symbol name");
        String code = line.required("Symbol code");
        LocalDateTime executedAt = line.dateTime();
        TransactionType side = SIDES.get(line.oneOf("Side", SIDES.keySet()));
        String product = line.oneOf("Product type", PRODUCT_TYPES);
        double quantity = line.number("Qty");
        if (quantity != Math.rint(quantity) || quantity <= 0) {
            throw line.refused("Qty", line.value("Qty"), "shares trade in whole numbers above 0");
        }
        double price = line.number("Traded price");
        if (price <= 0) {
            throw line.refused("Traded price", line.value("Traded price"), "must be above 0");
        }
        double total = line.number("Total value");
        if (Math.abs(total - quantity * price) >= HALF_PAISA) {
            throw line.refused("Total value", line.value("Total value"), "not Qty × Traded price (" + quantity * price + ")");
        }
        line.oneOf("Segment", Set.of("Equity"));
        String exchangeOrder = line.id("Exchange order ID");
        line.id("OMS order ID");
        // Delivery and "-" make a delivery trade, "-" meaning undocumented (W-540j J1); Intraday stays out of holdings.
        TradeNature nature = "Intraday".equals(product) ? TradeNature.INTRADAY : TradeNature.DELIVERY;
        return new BrokerTrade(line.number(), name, InstrumentAliasKind.BROKER_SYMBOL, code, executedAt.toLocalDate(), exchange,
                AssetType.EQUITY, side, quantity, price, exchangeOrder, executedAt, null, nature, product,
                TradeSettlement.NETTED);
    }

    /** One trade line's fields, read by column name; a refusal names the line (the row a spreadsheet shows), column and value. */
    private record Line(int number, List<String> fields) {

        Line {
            if (fields.size() != HEADER.size()) {
                throw FileRefusal.atRow(Reason.ROW_NOT_READ, number, "Row " + number + ": " + fields.size() + " fields; the tradebook writes " + HEADER.size());
            }
        }

        String value(String column) {
            return fields.get(HEADER.indexOf(column));
        }

        ExplainedRefusalException refused(String column, String value, String reason) {
            return FileRefusal.atCell(number, column, "Row " + number + ", " + column + ": \"" + value + "\" — " + reason);
        }

        String required(String column) {
            String value = value(column);
            if (value.isBlank()) {
                throw refused(column, value, "blank; every trade carries it");
            }
            return value;
        }

        String oneOf(String column, Set<String> accepted) {
            String value = value(column);
            if (!accepted.contains(value)) {
                throw refused(column, value, "not one of " + accepted + ", which is all the tradebook writes here");
            }
            return value;
        }

        double number(String column) {
            String value = value(column);
            if (!NUMBER.matcher(value).matches()) {
                throw refused(column, value, "the tradebook writes a number as 9,999.99");
            }
            return Double.parseDouble(value.replace(",", ""));
        }

        String id(String column) {
            Matcher id = ID.matcher(value(column));
            if (!id.matches()) {
                throw refused(column, value(column), "the tradebook writes an id as =\"letters and digits\"");
            }
            return id.group(1);
        }

        LocalDateTime dateTime() {
            String value = value("Date & time");
            try {
                return LocalDateTime.parse(value, DATE_TIME);
            } catch (DateTimeParseException notADateTime) {
                throw refused("Date & time", value, "the tradebook writes it as 02 Apr 2025, 12:38:01 PM");
            }
        }
    }
}
