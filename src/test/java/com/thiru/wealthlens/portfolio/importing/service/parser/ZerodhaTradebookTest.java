package com.thiru.wealthlens.portfolio.importing.service.parser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerTrade;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerTradebook;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSettlement;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class ZerodhaTradebookTest {

    private static final String ACME_ISIN = "INE000A01011";

    private static BrokerTradebook read(String[]... rows) {
        return ZerodhaTradebook.read(new ByteArrayInputStream(workbook(List.of(rows))), false);
    }

    @Test
    void read_whenARowIsAnIpoCreditWithBlankIsin_readsItsFields() {
        // Given — a made-up IPO row: blank ISIN, both ids IPO, NSE EQ/EQ buy, whole shares at a price
        String[] row = ipoRow("IPOA", "2025-05-02", 15, 240.5);

        // When
        BrokerTradebook book = read(row);

        // Then
        assertThat(book.trades()).isEmpty();
        assertThat(book.credits()).singleElement().satisfies(credit -> {
            assertThat(credit.row()).isEqualTo(2);
            assertThat(credit.symbol()).isEqualTo("IPOA");
            assertThat(credit.instrumentKind()).isEqualTo(InstrumentAliasKind.BROKER_SYMBOL);
            assertThat(credit.instrument()).isEqualTo("IPOA");
            assertThat(credit.statementDate()).isEqualTo(LocalDate.of(2025, 5, 2));
            assertThat(credit.quantity()).isEqualTo(15.0);
            assertThat(credit.unitPrice()).isEqualTo(240.5);
            assertThat(credit.reasonCode()).isEqualTo(MovementReasonCode.IPO_CREDIT);
        });
    }

    @Test
    void read_whenAFileMixesIpoAndRegularRows_returnsOneCreditAndOneTrade() {
        // Given
        String[] regular = regularRow("ACME", ACME_ISIN, "2025-05-02", "buy", 10, 100);
        String[] ipo = ipoRow("IPOB", "2025-05-03", 8, 310);

        // When
        BrokerTradebook book = read(regular, ipo);

        // Then
        assertThat(book.trades()).singleElement().extracting(BrokerTrade::instrument).isEqualTo(ACME_ISIN);
        assertThat(book.credits()).singleElement().satisfies(credit -> {
            assertThat(credit.symbol()).isEqualTo("IPOB");
            assertThat(credit.quantity()).isEqualTo(8.0);
            assertThat(credit.unitPrice()).isEqualTo(310.0);
        });
    }

    @Test
    void read_whenAnIpoRowHasAnUnsupportedValue_refusesItNamingRowColumnAndValue() {
        // Given — each deviation from what an IPO credit row accepts
        List<Mistake> mistakes = new ArrayList<>();
        mistakes.add(new Mistake("Exchange", "BSE", row -> row[3] = "BSE"));
        mistakes.add(new Mistake("Segment", "MF", row -> row[4] = "MF"));
        mistakes.add(new Mistake("Series", "BE", row -> row[5] = "BE"));
        mistakes.add(new Mistake("Trade Type", "sell", row -> row[6] = "sell"));
        mistakes.add(new Mistake("Auction", "true", row -> row[7] = "true"));
        mistakes.add(new Mistake("Quantity", "1.5", row -> row[8] = "1.5"));
        mistakes.add(new Mistake("Quantity", "0.0", row -> row[8] = "0"));
        mistakes.add(new Mistake("Price", "0.0", row -> row[9] = "0"));
        mistakes.add(new Mistake("Order Execution Time", "2025-05-03T09:15:00", row -> row[12] = "2025-05-03T09:15:00"));

        mistakes.forEach(mistake -> {
            String[] row = ipoRow("IPOA", "2025-05-02", 15, 240.5);
            mistake.change().accept(row);

            // When / Then
            assertThatThrownBy(() -> read(row)).isInstanceOf(BadRequestException.class)
                    .hasMessageContaining("Row 2, " + mistake.column() + ":")
                    .hasMessageContaining(mistake.value());
        });
    }

    @Test
    void read_whenABlankIsinRowDoesNotCarryBothIpoIds_refusesItAsATrade() {
        // Given — blank ISIN with ordinary ids, and with only one IPO id
        String[] ordinaryIds = regularRow("ACME", "", "2025-05-02", "buy", 10, 100);
        String[] oneIpoId = regularRow("ACME", "", "2025-05-02", "buy", 10, 100);
        oneIpoId[10] = "IPO";
        oneIpoId[11] = "O1";

        // When / Then
        for (String[] row : List.of(ordinaryIds, oneIpoId)) {
            assertThatThrownBy(() -> read(row)).isInstanceOf(BadRequestException.class)
                    .hasMessageContaining("Row 2, ISIN:").hasMessageContaining("blank; every trade carries it");
        }
    }

    @Test
    void read_whenAShareRowIsInEachSeriesTheFilesHold_settlesOnlyBsesTTradeForTrade() {
        // Given
        List<String[]> rows = new ArrayList<>();
        for (String series : List.of("EQ", "RR", "A", "B", "T")) {
            String[] row = regularRow("ACME", ACME_ISIN, "2025-05-02", "buy", 10, 100);
            row[5] = series;
            rows.add(row);
        }

        // When
        BrokerTradebook book = read(rows.toArray(String[][]::new));

        // Then
        assertThat(book.trades()).extracting(BrokerTrade::settlement).containsExactly(TradeSettlement.NETTED, TradeSettlement.NETTED,
                TradeSettlement.NETTED, TradeSettlement.NETTED, TradeSettlement.TRADE_FOR_TRADE);
    }

    @Test
    void read_whenARowIsABuyback_readsASaleNamedByItsSymbol() {
        // Given / When
        BrokerTradebook book = read(buybackRow());

        // Then
        assertThat(book.credits()).isEmpty();
        assertThat(book.trades()).singleElement().satisfies(trade -> {
            assertThat(trade.instrumentKind()).isEqualTo(InstrumentAliasKind.BROKER_SYMBOL);
            assertThat(trade.instrument()).isEqualTo("BUYCO");
            assertThat(trade.side()).isEqualTo(TransactionType.SELL);
            assertThat(trade.exchange()).isEqualTo("NSE");
            assertThat(trade.orderId()).isNull();
            assertThat(trade.settlement()).isEqualTo(TradeSettlement.BUYBACK);
        });
    }

    @Test
    void read_whenABuybackRowHasAnUnsupportedValue_refusesItNamingRowColumnAndValue() {
        // Given
        List<Mistake> mistakes = List.of(new Mistake("Exchange", "NSE", row -> row[3] = "NSE"),
                new Mistake("Series", "B", row -> row[5] = "B"),
                new Mistake("Trade Type", "buy", row -> row[6] = "buy"),
                new Mistake("ISIN", "", row -> row[11] = "O1"));

        mistakes.forEach(mistake -> {
            String[] row = buybackRow();
            mistake.change().accept(row);

            // When / Then
            assertThatThrownBy(() -> read(row)).isInstanceOf(BadRequestException.class)
                    .hasMessageContaining("Row 2, " + mistake.column() + ":").hasMessageContaining(mistake.value());
        });
    }

    @Test
    void read_whenAnOrdinaryRowNamesNoKnownExchange_refusesIt() {
        // Given
        String[] row = regularRow("ACME", ACME_ISIN, "2025-05-02", "buy", 10, 100);
        row[3] = "UNKNOWN";

        // When / Then
        assertThatThrownBy(() -> read(row)).isInstanceOf(BadRequestException.class).hasMessageContaining("Row 2, Exchange:");
    }

    private record Mistake(String column, String value, Consumer<String[]> change) {
    }

    private static String[] regularRow(String symbol, String isin, String date, String side, double quantity, double price) {
        return new String[] {symbol, isin, date, "NSE", "EQ", "EQ", side, "false", String.valueOf(quantity),
            String.valueOf(price), "T-" + date + "-" + side, "O-" + date + "-" + side, date + "T10:15:30"};
    }

    private static String[] buybackRow() {
        String[] row = regularRow("BUYCO", "", "2025-06-10", "sell", 1, 4000);
        row[3] = "UNKNOWN";
        row[10] = "BUYBACK";
        row[11] = "BUYBACK";
        return row;
    }

    private static String[] ipoRow(String symbol, String date, double quantity, double price) {
        String[] row = regularRow(symbol, "", date, "buy", quantity, price);
        row[10] = "IPO";
        row[11] = "IPO";
        return row;
    }

    private static byte[] workbook(List<String[]> rows) {
        try (Workbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet("Equity");
            Row header = sheet.createRow(0);
            for (int column = 0; column < ZerodhaTradebook.HEADER.size(); column++) {
                header.createCell(column).setCellValue(ZerodhaTradebook.HEADER.get(column));
            }
            for (int index = 0; index < rows.size(); index++) {
                Row row = sheet.createRow(index + 1);
                String[] cells = rows.get(index);
                for (int column = 0; column < cells.length; column++) {
                    write(row, column, cells[column]);
                }
            }
            book.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void write(Row row, int column, String value) {
        switch (column) {
            case 7 -> row.createCell(column).setCellValue(Boolean.parseBoolean(value));
            case 8, 9 -> row.createCell(column).setCellValue(Double.parseDouble(value));
            default -> row.createCell(column).setCellValue(value);
        }
    }
}
