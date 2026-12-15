package com.thiru.wealthlens.corporate.service.parser;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** BSE's corporate-action CSV export: Security Code, Security Name, Purpose, Ex Date, Record Date, optional ISIN (W-540q2). */
@Component
public final class BseCorporateActionCsvParser implements ExchangeCorporateActionParser {

    public static final String EXCHANGE = "BSE";

    private static final Map<Column, List<String>> ALIASES = Map.of(
            Column.STOCK_CODE, List.of("Security Code", "Scrip Code"),
            Column.COMPANY_NAME, List.of("Security Name", "Company Name"),
            Column.PURPOSE, List.of("Purpose"),
            Column.EX_DATE, List.of("Ex Date"),
            Column.RECORD_DATE, List.of("Record Date"),
            Column.ISIN, List.of("ISIN"));

    @Override
    public String exchange() {
        return EXCHANGE;
    }

    @Override
    public ParsedCsv parse(InputStream csv) {
        return CorporateActionCsvReader.read(EXCHANGE, ALIASES, csv);
    }
}
