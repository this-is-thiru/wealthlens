package com.thiru.wealthlens.portfolio.event.service.parser;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;

/** Reads one exchange's corporate-action CSV export into rows for the staged review queue (W-540q2). */
public interface ExchangeCorporateActionParser {

    String exchange();

    /** What the exchange names a stock by in its list. */
    InstrumentAliasKind identifierKind();

    ParsedCsv parse(InputStream csv);

    /** The canonical columns a parser maps its exchange's header names onto. */
    enum Column {
        STOCK_CODE,
        SYMBOL,
        COMPANY_NAME,
        PURPOSE,
        EX_DATE,
        RECORD_DATE,
        ISIN
    }

    /** What a row proposes when its purpose names one structural action; null type when ambiguous. */
    record Proposal(CorporateActionType type, String payloadJson) {
    }

    /** One parsed exchange row: the source facts plus the proposal a reviewer confirms or corrects. */
    record ParsedRow(String exchangeCode, String symbol, String companyName, String rawPurpose, LocalDate exDate,
                     LocalDate recordDate, String rawIsin, Proposal proposal) {
    }

    /** The rows to stage, and how many non-structural rows the parser skipped. */
    record ParsedCsv(List<ParsedRow> rows, int skippedNonStructural) {
    }
}
