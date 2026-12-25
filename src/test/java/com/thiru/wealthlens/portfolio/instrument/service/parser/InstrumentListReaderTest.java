package com.thiru.wealthlens.portfolio.instrument.service.parser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import org.junit.jupiter.api.Test;

/** The lists as NSE, BSE and AMFI wrote them on 2026-12-23: their headers, spacing and closing notes, with made-up instruments (W-650c). */
class InstrumentListReaderTest {

    static final String NSE_HEADER = "SYMBOL,NAME OF COMPANY, SERIES, DATE OF LISTING, PAID UP VALUE, MARKET LOT, ISIN NUMBER, FACE VALUE\n";
    static final String NSE_ETF_HEADER =
            "Symbol,Underlying Asset,SecurityName,DateofListing,MarketLot,ISINNumber,FaceValue,ETF Underlying,Underlying Key\n";
    static final String BSE_HEADER = "TradDt,Src,FinInstrmId,ISIN,TckrSymb,SctySrs,FinInstrmNm\n";
    static final String AMFI_HEADER =
            "Scheme Code;ISIN Div Payout/ ISIN Growth;ISIN Div Reinvestment;Scheme Name;Plan;Option;Net Asset Value;Date\n";

    @Test
    void read_whenNseListsTrustsAndShares_tellsThemApartByTheirSeries() {
        // Given — NSE's REIT list ends with a blank row and a quoted note, neither an instrument
        String text = NSE_HEADER + "ACME,Acme Limited,EQ,06-OCT-2008,5,1,INE000A01011,5\n"
                + "OFFICES,Acme Office Parks REIT,RR,16-Feb-21,275,200,INE000B25010,275\n"
                + "ROADS,Acme Road Trust,IV,9-May-18,100,200000,INE000C23010,100\n"
                + ",,,,,,,\n\"Note: the Market lot is updated as on the date of listing, see the circular. \",,,,,,,\n";

        // When / Then
        assertThat(InstrumentListReader.read("nse.csv", text)).containsExactly(
                nse("INE000A01011", "Acme Limited", InstrumentKind.COMPANY_SHARE, "ACME"),
                nse("INE000B25010", "Acme Office Parks REIT", InstrumentKind.REIT, "OFFICES"),
                nse("INE000C23010", "Acme Road Trust", InstrumentKind.INVIT, "ROADS"));
    }

    @Test
    void read_whenNseListsExchangeTradedFunds_keepsWhatTheyInvestInAsWritten() {
        // Given
        String text = NSE_ETF_HEADER + "ACMESILVER,Silver,ACMEAMCSILVER,08-Jan-24,1,INF000A01014,1,COMMODITY,Silver\n";

        // When / Then
        assertThat(InstrumentListReader.read("etf.csv", text)).containsExactly(new ListedInstrument(InstrumentList.NSE_ETFS, "INF000A01014",
                "ACMEAMCSILVER", InstrumentKind.EXCHANGE_TRADED_FUND, "COMMODITY", InstrumentAliasKind.NSE_SYMBOL, "ACMESILVER"));
    }

    @Test
    void read_whenAmfiListsFunds_takesTheHeadingAboveAsCategoryAndBothIsins() {
        // Given — AMFI writes "-" for an ISIN the plan does not have, and leaves plan and option blank for an exchange-traded fund
        String text = AMFI_HEADER + " \nOpen Ended Schemes(Index Funds - Debt Funds)\n \nAcme Mutual Fund\n \n"
                + "1;INF000A01022;-;Acme Gilt Index Fund;Direct Plan;Growth Option;10.0;23-Dec-2026\n"
                + "2;INF000A01030;INF000A01048;Acme Gilt Index Fund;Direct Plan;IDCW Option;10.0;23-Dec-2026\n"
                + "Open Ended Schemes(Exchange Traded Funds (ETFs) - Gold ETF)\n3;INF000A01055;-;Acme Gold ETF;;;10.0;23-Dec-2026\n";

        // When / Then
        assertThat(InstrumentListReader.read("amfi.txt", text)).containsExactly(
                amfi("INF000A01022", "Acme Gilt Index Fund - Direct Plan - Growth Option", InstrumentKind.MUTUAL_FUND, "Index Funds - Debt Funds"),
                amfi("INF000A01030", "Acme Gilt Index Fund - Direct Plan - IDCW Option", InstrumentKind.MUTUAL_FUND, "Index Funds - Debt Funds"),
                amfi("INF000A01048", "Acme Gilt Index Fund - Direct Plan - IDCW Option", InstrumentKind.MUTUAL_FUND, "Index Funds - Debt Funds"),
                amfi("INF000A01055", "Acme Gold ETF", InstrumentKind.EXCHANGE_TRADED_FUND, "Exchange Traded Funds (ETFs) - Gold ETF"));
    }

    @Test
    void read_whenBseListsASecurity_givesItsNumberAndNoKind() {
        // Given
        String text = BSE_HEADER + "2026-12-23,BSE,500001,INE000A01011,ACME,A,ACME LIMITED\n";

        // When / Then
        assertThat(InstrumentListReader.read("bse.csv", text)).containsExactly(new ListedInstrument(InstrumentList.BSE_DAILY, "INE000A01011",
                "ACME LIMITED", null, null, InstrumentAliasKind.BSE_NUMBER, "500001"));
    }

    @Test
    void read_whenTheDailyPricesAreNses_refusesSinceItsNumbersAreNotBses() {
        // Given — NSE's daily prices have the same columns
        String text = BSE_HEADER + "2026-12-23,NSE,11,INE000A01011,ACME,EQ,ACME LIMITED\n";

        // When / Then
        assertThatThrownBy(() -> InstrumentListReader.read("prices.csv", text)).isInstanceOf(BadRequestException.class)
                .hasMessage("prices.csv holds the daily prices of NSE, not of BSE");
    }

    @Test
    void read_whenTheHeaderIsNoKnownList_refusesNamingTheFile() {
        // When / Then
        assertThatThrownBy(() -> InstrumentListReader.read("holdings.csv", "Symbol,Quantity\nACME,1\n")).isInstanceOf(BadRequestException.class)
                .hasMessageStartingWith("holdings.csv is not one of the lists known here");
        assertThatThrownBy(() -> InstrumentListReader.read("empty.csv", "")).isInstanceOf(BadRequestException.class)
                .hasMessageStartingWith("empty.csv is not one of the lists known here");
    }

    @Test
    void read_whenARowWithAnIsinIsCutShort_refusesNamingTheRow() {
        // When / Then
        assertThatThrownBy(() -> InstrumentListReader.read("nse.csv", NSE_HEADER + "ACME,Acme Limited,EQ,INE000A01011\n"))
                .isInstanceOf(BadRequestException.class).hasMessage("nse.csv, row 2: 4 fields; the header has 8");
    }

    private static ListedInstrument nse(String isin, String name, InstrumentKind kind, String symbol) {
        return new ListedInstrument(InstrumentList.NSE_SECURITIES, isin, name, kind, null, InstrumentAliasKind.NSE_SYMBOL, symbol);
    }

    private static ListedInstrument amfi(String isin, String name, InstrumentKind kind, String category) {
        return new ListedInstrument(InstrumentList.AMFI, isin, name, kind, category, null, null);
    }
}
