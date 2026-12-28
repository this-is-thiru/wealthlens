package com.thiru.wealthlens.portfolio.importing.service.parser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.portfolio.importing.dto.BrokerTrade;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal.Reason;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * The Fyers tradebook's strict rows (W-440c4) and the owner's shapes: the `-` product and letter ids (W-540g), the `Intraday`
 * product and space-padded ids.
 */
class FyersTradebookTest {

    private static final String HEADER = "Symbol name,Symbol code,Date & time,Side,Product type,Qty,Traded price,Total value,"
            + "Segment,Exchange order ID,OMS order ID";

    @Test
    void read_whenTheProductIsDash_parsesTheRow() {
        // Given — a JIOFIN row, BUY 2 at 252.00 on 16 Jan 2024, product "-"
        List<BrokerTrade> trades = read(row("16 Jan 2024, 12:00:00 AM", "-", "2.00", "252.00", "504.00",
                "=\"NDIR286\"", "=\"NDIR286\""));

        // Then
        assertThat(trades).singleElement().satisfies(trade -> {
            assertThat(trade.quantity()).isEqualTo(2.0);
            assertThat(trade.price()).isEqualTo(252.0);
            // Delivery and "-" both make a delivery trade; the product is stored as given (W-540j J1)
            assertThat(trade.tradeNature()).isEqualTo(TradeNature.DELIVERY);
            assertThat(trade.product()).isEqualTo("-");
        });
    }

    @Test
    void read_whenTheIdHasLetters_parsesIt() {
        // Given — the id NDIR286 (letters and digits)
        List<BrokerTrade> trades = read(row("16 Jan 2024, 12:00:00 AM", "Delivery", "2.00", "252.00", "504.00",
                "=\"NDIR286\"", "=\"NDIR286\""));

        // Then
        assertThat(trades).singleElement().satisfies(trade -> {
            assertThat(trade.orderId()).isEqualTo("NDIR286");
            assertThat(trade.tradeNature()).isEqualTo(TradeNature.DELIVERY);
            assertThat(trade.product()).isEqualTo("Delivery");
        });
    }

    @Test
    void read_whenTheProductIsIntraday_parsesItAsAnIntradayTrade() {
        // Given — an intraday row, product "Intraday"
        List<BrokerTrade> trades = read(row("16 Jan 2024, 12:00:00 AM", "Intraday", "2.00", "252.00", "504.00",
                "=\"NDIR286\"", "=\"NDIR286\""));

        // Then
        assertThat(trades).singleElement().satisfies(trade -> {
            assertThat(trade.tradeNature()).isEqualTo(TradeNature.INTRADAY);
            assertThat(trade.product()).isEqualTo("Intraday");
        });
    }

    @Test
    void read_whenTheIdHasWhitespaceInsideTheQuotes_trimsIt() {
        // Given — Fyers writes a trailing space inside the formula quotes
        List<BrokerTrade> trades = read(row("16 Jan 2024, 12:00:00 AM", "Delivery", "2.00", "252.00", "504.00",
                "=\"202407050004510 \"", "=\" 202407050004510 \""));

        // Then
        assertThat(trades).singleElement().satisfies(trade -> assertThat(trade.orderId()).isEqualTo("202407050004510"));
    }

    @Test
    void read_whenTheProductIsNotKnown_refusesItByName() {
        assertThatThrownBy(() -> read(row("16 Jan 2024, 12:00:00 AM", "Margin", "2.00", "252.00", "504.00",
                "=\"NDIR286\"", "=\"NDIR286\"")))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Product type").hasMessageContaining("Margin");
    }

    @Test
    void read_whenTheIdIsBlank_refusesIt() {
        assertThatThrownBy(() -> read(row("16 Jan 2024, 12:00:00 AM", "Delivery", "2.00", "252.00", "504.00",
                "=\"\"", "=\"NDIR286\"")))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Exchange order ID");
    }

    @Test
    void read_whenTheIdIsNotFormulaQuoted_refusesIt() {
        assertThatThrownBy(() -> read(row("16 Jan 2024, 12:00:00 AM", "Delivery", "2.00", "252.00", "504.00",
                "NDIR286", "=\"NDIR286\"")))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Exchange order ID");
    }

    private static List<BrokerTrade> read(String[] row) {
        String csv = HEADER + "\n" + String.join(",", Arrays.stream(row).map(FyersTradebookTest::csvField).toList()) + "\n";
        return FyersTradebook.read(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)), "NSE", false);
    }

    private static String csvField(String value) {
        return value.contains(",") || value.contains("\"") ? "\"" + value.replace("\"", "\"\"") + "\"" : value;
    }

    private static String[] row(String dateTime, String product, String quantity, String price, String total,
                                String exchangeOrder, String omsOrder) {
        return new String[] {"JIOFIN", "JIOFIN", dateTime, "BUY", product, quantity, price, total, "Equity",
                exchangeOrder, omsOrder};
    }

    @Test
    void read_whenTheTradebookIsRefused_saysWhyAndOnWhichLineAndColumn() {
        // Given
        byte[] notText = {(byte) 0xff, (byte) 0xfe};

        // When / Then
        assertThat(RefusalFacts.of(() -> read(row("16 Jan 2024, 12:00:00 AM", "Margin", "2.00", "252.00", "504.00",
                "=\"NDIR286\"", "=\"NDIR286\"")))).isEqualTo(
                new FileRefusal(Reason.ROW_NOT_READ, Optional.empty(), Optional.of(2), Optional.of("Product type")));
        assertThat(RefusalFacts.of(() -> FyersTradebook.read(new ByteArrayInputStream(notText), "NSE", false))).isEqualTo(
                new FileRefusal(Reason.NOT_THIS_BROKERS_FILE, Optional.empty(), Optional.empty(), Optional.empty()));
        assertThat(RefusalFacts.of(() -> FyersTradebook.read(new ByteArrayInputStream(HEADER.getBytes(StandardCharsets.UTF_8)), "NSE", false)))
                .isEqualTo(new FileRefusal(Reason.NOTHING_IN_FILE, Optional.empty(), Optional.empty(), Optional.empty()));
    }
}
