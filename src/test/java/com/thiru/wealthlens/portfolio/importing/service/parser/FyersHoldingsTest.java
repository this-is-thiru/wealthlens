package com.thiru.wealthlens.portfolio.importing.service.parser;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.thiru.wealthlens.portfolio.holding.dto.BrokerHolding;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingStatement;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal.Reason;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * A Fyers holdings statement in the layout the owner's 2026-12-02 sample shows (W-355a, D-1181): six label lines, a blank, a
 * four-line summary, a blank, the header on line 13 and one holding per line — with made-up names, ISINs and figures; no sample
 * line is copied.
 */
class FyersHoldingsTest {

    private static final String PREAMBLE = """
            Report Title,Holding statements report
            Date,02/12/2026
            Client Name,A HOLDER
            Client ID,XX00000
            PAN,AAAAA0000A
            Download Timestamp,03/12/2026 18:42:15 IST

            Total Invested,"1,000.00"
            Total Current,"1,100.00"
            Profit & loss,+100.00
            Unrealised P&L %,+10.00

            Name,Qty,Buy price,Invested value,Current value,Unrealised P&L,Unrealised P&L %,Previous close,ISIN
            """;

    private static final String ACME = "NSE:ACME-EQ,10.00,752.89,\"7,528.90\",\"8,581.50\",\"+1,052.60\",+13.98,858.15,INE000A01011";
    private static final String BETA = "NSE:M&M-EQ,4.00,\"1,225.56\",\"4,902.24\",\"5,396.40\",+494.16,+10.08,\"1,349.10\",INF000B01AB2";

    private static HoldingStatement read(String text) {
        return FyersHoldings.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void read_whenTheSampleLayout_readsTheDateAndEachHoldingWithItsLine() {
        // Given
        String file = PREAMBLE + ACME + "\n" + BETA + "\n";

        // When
        HoldingStatement statement = read(file);

        // Then — the header is line 13, so the holdings are lines 14 and 15; 1,225.56 read without its separator
        assertThat(statement.statementDate()).isEqualTo(LocalDate.of(2026, 12, 2));
        assertThat(statement.quantityDecimals()).isEqualTo(2);
        assertThat(statement.holdings()).extracting(BrokerHolding::row, BrokerHolding::name, BrokerHolding::isin)
                .containsExactly(tuple(14, "NSE:ACME-EQ", "INE000A01011"),
                        tuple(15, "NSE:M&M-EQ", "INF000B01AB2"));
        assertMoney(10.0, statement.holdings().get(0).quantity());
        assertMoney(752.89, statement.holdings().get(0).averagePrice().orElseThrow());
        assertMoney(1225.56, statement.holdings().get(1).averagePrice().orElseThrow());
    }

    @Test
    void read_whenACellIsNotWhatTheSampleWrites_refusesTheFileNamingLineColumnAndValue() {
        // Given — each mistake on the first holding, line 14
        Map<String, String> mistakes = new LinkedHashMap<>();
        mistakes.put("Name", ACME.replace("NSE:ACME-EQ", "BSE:ACME-EQ"));
        mistakes.put("Qty", ACME.replace("10.00,752.89", "10.50,752.89"));
        mistakes.put("Buy price", ACME.replace("752.89", "752.9"));
        mistakes.put("Invested value", ACME.replace("7,528.90", "7,528.91"));
        mistakes.put("ISIN", ACME.replace("INE000A01011", "INE000A0101"));

        mistakes.forEach((column, line) ->
                // When / Then
                assertThatThrownBy(() -> read(PREAMBLE + line + "\n")).isInstanceOf(BadRequestException.class)
                        .hasMessageStartingWith("Row 14, " + column + ":"));
    }

    @Test
    void read_whenTheFileIsNotAFyersHoldingsStatement_refusesIt() {
        // Given
        String noTitle = PREAMBLE.replace("Holding statements report", "Tradebook") + ACME + "\n";
        String noDate = PREAMBLE.replace("Date,02/12/2026\n", "") + ACME + "\n";
        String badDate = PREAMBLE.replace("02/12/2026", "2026-12-02") + ACME + "\n";
        String noHeader = PREAMBLE.replace("Previous close,ISIN", "Previous close") + ACME + "\n";
        String noHolding = PREAMBLE;
        String shortLine = PREAMBLE + "NSE:ACME-EQ,10.00\n";
        String sameIsinTwice = PREAMBLE + ACME + "\n" + ACME + "\n";

        // When / Then
        assertThatThrownBy(() -> read(noTitle)).hasMessageContaining("first line");
        assertThatThrownBy(() -> read(noDate)).hasMessageContaining("names no Date");
        assertThatThrownBy(() -> read(badDate)).hasMessageStartingWith("Row 2, Date:");
        assertThatThrownBy(() -> read(noHeader)).hasMessageContaining("No Fyers holdings header");
        assertThatThrownBy(() -> read(noHolding)).hasMessageContaining("holds no holding");
        assertThatThrownBy(() -> read(shortLine)).hasMessageContaining("Row 14: 2 fields");
        assertThatThrownBy(() -> read(sameIsinTwice)).hasMessageContaining("Rows 14 and 15 both hold ISIN INE000A01011");
    }

    @Test
    void read_whenTheStatementIsRefused_saysWhyAndOnWhichLineAndColumn() {
        // When / Then — the first holding is line 14
        assertThat(RefusalFacts.of(() -> read(ACME))).isEqualTo(new FileRefusal(Reason.NOT_THIS_BROKERS_FILE, Optional.empty(),
                Optional.empty(), Optional.empty()));
        assertThat(RefusalFacts.of(() -> read(PREAMBLE + ACME.replace("10.00,752.89", "10.50,752.89") + "\n"))).isEqualTo(
                new FileRefusal(Reason.ROW_NOT_READ, Optional.empty(), Optional.of(14), Optional.of("Qty")));
        assertThat(RefusalFacts.of(() -> read(PREAMBLE + "NSE:ACME-EQ,10.00\n"))).isEqualTo(
                new FileRefusal(Reason.ROW_NOT_READ, Optional.empty(), Optional.of(14), Optional.empty()));
        assertThat(RefusalFacts.of(() -> read(PREAMBLE + "\"NSE:ACME-EQ\n"))).isEqualTo(
                new FileRefusal(Reason.ROW_NOT_READ, Optional.empty(), Optional.of(14), Optional.empty()));
        assertThat(RefusalFacts.of(() -> read(PREAMBLE))).isEqualTo(new FileRefusal(Reason.NOTHING_IN_FILE, Optional.empty(),
                Optional.empty(), Optional.empty()));
        assertThat(RefusalFacts.of(() -> read(PREAMBLE + ACME + "\n" + ACME + "\n"))).isEqualTo(
                new FileRefusal(Reason.HOLDING_LISTED_TWICE, Optional.empty(), Optional.of(15), Optional.empty()));
    }
}
