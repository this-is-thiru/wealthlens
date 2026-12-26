package com.thiru.wealthlens.portfolio.instrument.service.parser;

import com.thiru.wealthlens.portfolio.importing.service.parser.CsvLine;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** The official lists the owner downloads (W-650c), each known by its own header, so a file cannot be taken for another. */
public enum InstrumentList {
    /** AMFI's daily NAVs: every fund, and its category as a heading above it. */
    AMFI(";", "ISIN Div Payout/ ISIN Growth", "ISIN Div Reinvestment", "Scheme Name", "Plan", "Option"),
    /** NSE's lists of shares, of REITs and of InvITs, which share one header; the series tells them apart. */
    NSE_SECURITIES(",", "SYMBOL", "NAME OF COMPANY", "SERIES", "ISIN NUMBER"),
    NSE_ETFS(",", "Symbol", "SecurityName", "ISINNumber", "ETF Underlying", "Underlying Key"),
    /** BSE's daily prices, which name every security it trades. */
    BSE_DAILY(",", "Src", "FinInstrmId", "ISIN", "FinInstrmNm");

    private final String separator;
    private final List<String> columns;

    InstrumentList(String separator, String... columns) {
        this.separator = separator;
        this.columns = List.of(columns);
    }

    static Optional<InstrumentList> ofHeader(String header) {
        return Arrays.stream(values()).filter(list -> list.fields(header, 1).containsAll(list.columns)).findFirst();
    }

    List<String> columns() {
        return columns;
    }

    List<String> fields(String line, int lineNumber) {
        List<String> fields = ",".equals(separator) ? CsvLine.fields(line, lineNumber) : Arrays.asList(line.split(separator, -1));
        return fields.stream().map(String::strip).toList();
    }
}
