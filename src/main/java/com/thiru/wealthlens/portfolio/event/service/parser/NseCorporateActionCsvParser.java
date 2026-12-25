package com.thiru.wealthlens.portfolio.event.service.parser;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** NSE's corporate-action CSV export: SYMBOL, COMPANY NAME, PURPOSE, EX-DATE, RECORD-DATE, optional ISIN (W-540q2). */
@Component
public final class NseCorporateActionCsvParser implements ExchangeCorporateActionParser {

    public static final String EXCHANGE = "NSE";

    private static final Map<Column, List<String>> ALIASES = Map.of(
            Column.STOCK_CODE, List.of("SYMBOL"),
            Column.COMPANY_NAME, List.of("COMPANY NAME"),
            Column.PURPOSE, List.of("PURPOSE"),
            Column.EX_DATE, List.of("EX-DATE"),
            Column.RECORD_DATE, List.of("RECORD-DATE"),
            Column.ISIN, List.of("ISIN"));

    @Override
    public String exchange() {
        return EXCHANGE;
    }

    @Override
    public InstrumentAliasKind identifierKind() {
        return InstrumentAliasKind.NSE_SYMBOL;
    }

    @Override
    public ParsedCsv parse(InputStream csv) {
        return CorporateActionCsvReader.read(EXCHANGE, ALIASES, csv);
    }
}
