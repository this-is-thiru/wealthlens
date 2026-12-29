package com.thiru.wealthlens.portfolio.event.service.parser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.portfolio.event.dto.ExchangeFileRefusal;
import com.thiru.wealthlens.portfolio.event.dto.ExchangeFileRefusal.Reason;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.service.parser.ExchangeCorporateActionParser.ParsedCsv;
import com.thiru.wealthlens.portfolio.event.service.parser.ExchangeCorporateActionParser.ParsedRow;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class NseCorporateActionCsvParserTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final NseCorporateActionCsvParser parser = new NseCorporateActionCsvParser();

    private ParsedCsv parse(String csv) {
        return parser.parse(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void parse_whenRowsCoverStructuralAndNoiseRows_classifiesTypesAndCountsSkippedNoise() {
        // Given
        String csv = """
                SYMBOL,COMPANY NAME,SERIES,PURPOSE,EX-DATE,RECORD-DATE
                ACME,Acme Ltd,EQ,Bonus 1:1,10-May-2025,11-May-2025
                BETA,Beta Ltd,EQ,Stock Split 2:1,01-Jun-2025,02-Jun-2025
                GAMMA,Gamma Ltd,EQ,Buy Back of Shares,15-Jun-2025,16-Jun-2025
                DELTA,Delta Ltd,EQ,Demerger 1:1,20-Jun-2025,21-Jun-2025
                EPS,Epsilon Ltd,EQ,Rights Issue 1:5,25-Jun-2025,26-Jun-2025
                ZETA,Zeta Ltd,EQ,Scheme of Arrangement,05-Jul-2025,06-Jul-2025
                ETA,Eta Ltd,EQ,Bonus and Stock Split,10-Jul-2025,11-Jul-2025
                THETA,Theta Ltd,EQ,Dividend Rs 5 per share,12-Jul-2025,12-Jul-2025
                IOTA,Iota Ltd,EQ,Annual General Meeting,13-Jul-2025,13-Jul-2025
                KAPPA,Kappa Ltd,EQ,EGM,14-Jul-2025,14-Jul-2025
                LAMBDA,Lambda Ltd,EQ,Interest on debentures,15-Jul-2025,15-Jul-2025
                """;

        // When
        ParsedCsv parsed = parse(csv);

        // Then
        assertThat(parsed.skippedNonStructural()).isEqualTo(4);
        assertThat(parsed.rows()).hasSize(7);
        ParsedRow bonus = parsed.rows().get(0);
        assertThat(bonus.exchangeCode()).isEqualTo("ACME");
        assertThat(bonus.companyName()).isEqualTo("Acme Ltd");
        assertThat(bonus.rawPurpose()).isEqualTo("Bonus 1:1");
        assertThat(bonus.exDate()).isEqualTo(LocalDate.of(2025, 5, 10));
        assertThat(bonus.recordDate()).isEqualTo(LocalDate.of(2025, 5, 11));
        assertThat(bonus.rawIsin()).isNull();
        assertThat(bonus.proposal().type()).isEqualTo(CorporateActionType.BONUS);
        JsonNode bonusPayload = JSON.readTree(bonus.proposal().payloadJson());
        assertThat(bonusPayload.get("type").asString()).isEqualTo("BONUS");
        assertThat(bonusPayload.get("ratio").asString()).isEqualTo("1:1");

        assertThat(parsed.rows().get(1).proposal().type()).isEqualTo(CorporateActionType.STOCK_SPLIT);
        assertThat(JSON.readTree(parsed.rows().get(1).proposal().payloadJson()).get("ratio").asString()).isEqualTo("2:1");
        ParsedRow buyback = parsed.rows().get(2);
        assertThat(buyback.exchangeCode()).isEqualTo("GAMMA");
        assertThat(buyback.proposal().type()).isEqualTo(CorporateActionType.BUYBACK);
        assertThat(JSON.readTree(buyback.proposal().payloadJson()).has("ratio")).isFalse();
        assertThat(parsed.rows().get(3).proposal().type()).isEqualTo(CorporateActionType.DEMERGER);
        assertThat(JSON.readTree(parsed.rows().get(3).proposal().payloadJson()).get("ratio").asString()).isEqualTo("1:1");
        assertThat(parsed.rows().get(4).proposal().type()).isEqualTo(CorporateActionType.RIGHTS_ISSUANCE);
        assertThat(JSON.readTree(parsed.rows().get(4).proposal().payloadJson()).get("ratio").asString()).isEqualTo("1:5");
        for (int index : new int[] {5, 6}) {
            ParsedRow ambiguous = parsed.rows().get(index);
            assertThat(ambiguous.proposal().type()).isNull();
            assertThat(ambiguous.proposal().payloadJson()).isNull();
        }
    }

    @Test
    void parse_whenHeadersDifferInCaseAndWhitespace_matchesThemAndReadsSlashDates() {
        // Given
        String csv = """
                 symbol , Company  Name , PURPOSE , ex date , RECORD DATE
                ACME,Acme Ltd,Bonus 1:1,10/05/2025,11/05/2025
                """;

        // When
        ParsedCsv parsed = parse(csv);

        // Then
        assertThat(parsed.skippedNonStructural()).isZero();
        assertThat(parsed.rows()).singleElement().satisfies(row -> {
            assertThat(row.exchangeCode()).isEqualTo("ACME");
            assertThat(row.companyName()).isEqualTo("Acme Ltd");
            assertThat(row.exDate()).isEqualTo(LocalDate.of(2025, 5, 10));
            assertThat(row.recordDate()).isEqualTo(LocalDate.of(2025, 5, 11));
            assertThat(row.proposal().type()).isEqualTo(CorporateActionType.BONUS);
        });
    }

    @Test
    void parse_whenRequiredColumnsAreMissing_refusesNamingTheMissingColumn() {
        // When / Then
        assertThatThrownBy(() -> parse("SYMBOL,PURPOSE\nACME,Bonus 1:1\n"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("missing required column(s)")
                .hasMessageContaining("EX-DATE");
        assertThatThrownBy(() -> parse("PURPOSE,EX-DATE\nBonus 1:1,10-May-2025\n"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("missing required column(s)")
                .hasMessageContaining("SYMBOL");
    }

    @Test
    void parse_whenSplitOrDemergerPurposeHasNoSingleExplicitRatio_leavesRatioUnset() {
        // Given — no colon ratio on the split, two conflicting ratios on the demerger; none is guessed
        String csv = """
                SYMBOL,PURPOSE,EX-DATE
                ACME,Face Value Split From Rs 10 To Rs 2,10-May-2025
                BETA,Demerger 1:1 and 2:1,11-May-2025
                """;

        // When
        ParsedCsv parsed = parse(csv);

        // Then
        assertThat(parsed.rows()).hasSize(2);
        assertThat(parsed.rows().get(0).proposal().type()).isEqualTo(CorporateActionType.STOCK_SPLIT);
        JsonNode splitPayload = JSON.readTree(parsed.rows().get(0).proposal().payloadJson());
        assertThat(splitPayload.get("type").asString()).isEqualTo("STOCK_SPLIT");
        assertThat(splitPayload.has("ratio")).isFalse();
        assertThat(parsed.rows().get(1).proposal().type()).isEqualTo(CorporateActionType.DEMERGER);
        assertThat(JSON.readTree(parsed.rows().get(1).proposal().payloadJson()).has("ratio")).isFalse();
    }

    @Test
    void parse_whenExDateIsNotADate_refusesNamingRowColumnAndValue() {
        // When / Then
        assertThatThrownBy(() -> parse("SYMBOL,PURPOSE,EX-DATE\nACME,Bonus 1:1,not-a-date\n"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Row 2")
                .hasMessageContaining("EX-DATE")
                .hasMessageContaining("not-a-date");
    }

    @Test
    void parse_whenPurposeMixesADividendOrMeetingWithAnotherAction_stagesItWithNoProposedType() {
        // Given — only a purpose wholly of dividends, meetings or interest is skipped
        String csv = """
                SYMBOL,COMPANY NAME,SERIES,PURPOSE,EX-DATE,RECORD-DATE
                ACME,Acme Ltd,EQ,Scheme of Arrangement / Interim Dividend,10-May-2025,11-May-2025
                BETA,Beta Ltd,EQ,AGM / Capital Reduction,12-May-2025,13-May-2025
                GAMMA,Gamma Ltd,EQ,Interim Dividend,14-May-2025,15-May-2025
                """;

        // When
        ParsedCsv parsed = parse(csv);

        // Then
        assertThat(parsed.skippedNonStructural()).isEqualTo(1);
        assertThat(parsed.rows()).hasSize(2);
        for (ParsedRow row : parsed.rows()) {
            assertThat(row.proposal().type()).isNull();
            assertThat(row.proposal().payloadJson()).isNull();
        }
    }

    @Test
    void parse_whenADividendStatesItsRateWithASlashDashOrACommaInTheNumber_skipsItAsOneDividend() {
        // Given — "8/-" and "1,000" are amounts, not two parts of a purpose; a comma between words does part it
        String csv = """
                SYMBOL,COMPANY NAME,SERIES,PURPOSE,EX-DATE,RECORD-DATE
                ACME,Acme Ltd,EQ,Interim Dividend - Rs 8/- Per Share,10-May-2025,11-May-2025
                BETA,Beta Ltd,EQ,"Dividend - Rs 1,000 Per Share",12-May-2025,13-May-2025
                GAMMA,Gamma Ltd,EQ,"AGM, Capital Reduction",14-May-2025,15-May-2025
                """;

        // When
        ParsedCsv parsed = parse(csv);

        // Then
        assertThat(parsed.skippedNonStructural()).isEqualTo(2);
        assertThat(parsed.rows()).extracting(ParsedRow::exchangeCode).containsExactly("GAMMA");
    }

    @Test
    void parse_whenTheFileHasNsesBomEveryFieldQuotedAndNineRealHeaders_readsItsRows() {
        // Given — NSE's real shape: a UTF-8 byte-order mark, every field quoted, a closing date of "-" for no date
        String csv = "\uFEFF" + """
                "SYMBOL","COMPANY NAME","SERIES","PURPOSE","FACE VALUE","EX-DATE","RECORD DATE","BOOK CLOSURE START DATE","BOOK CLOSURE END DATE"
                "ACME","Acme Ltd","EQ","Interest on debentures","10","18-Dec-2026","19-Dec-2026","-","-"
                "ACME","Acme Ltd","EQ","Bonus 1:1","10","20-Dec-2026","21-Dec-2026","-","-"
                "ACME","Acme Ltd","EQ","Dividend Rs 5 per share","10","22-Dec-2026","23-Dec-2026","-","-"
                "ACME","Acme Ltd","EQ","Face Value Split From Rs 10 To Rs 2","10","24-Dec-2026","25-Dec-2026","-","-"
                """;

        // When
        ParsedCsv parsed = parse(csv);

        // Then
        assertThat(parsed.skippedNonStructural()).isEqualTo(2);
        assertThat(parsed.rows()).hasSize(2);
        ParsedRow bonus = parsed.rows().get(0);
        assertThat(bonus.exchangeCode()).isEqualTo("ACME");
        assertThat(bonus.companyName()).isEqualTo("Acme Ltd");
        assertThat(bonus.exDate()).isEqualTo(LocalDate.of(2026, 12, 20));
        assertThat(bonus.recordDate()).isEqualTo(LocalDate.of(2026, 12, 21));
        assertThat(bonus.proposal().type()).isEqualTo(CorporateActionType.BONUS);
        assertThat(JSON.readTree(bonus.proposal().payloadJson()).get("ratio").asString()).isEqualTo("1:1");
        ParsedRow split = parsed.rows().get(1);
        assertThat(split.proposal().type()).isEqualTo(CorporateActionType.STOCK_SPLIT);
        assertThat(JSON.readTree(split.proposal().payloadJson()).has("ratio")).isFalse();
    }

    @Test
    void parse_whenIsinColumnIsPresent_readsValidIsinAndRefusesMalformedValue() {
        // Given
        String valid = """
                SYMBOL,PURPOSE,EX-DATE,ISIN
                ACME,Bonus 1:1,10-May-2025,INE000A01011
                """;

        // When
        ParsedCsv parsed = parse(valid);

        // Then
        assertThat(parsed.rows()).singleElement().extracting(ParsedRow::rawIsin).isEqualTo("INE000A01011");
        assertThatThrownBy(() -> parse("SYMBOL,PURPOSE,EX-DATE,ISIN\nACME,Bonus 1:1,10-May-2025,BAD\n"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Row 2")
                .hasMessageContaining("ISIN")
                .hasMessageContaining("BAD");
    }

    /** W-875: each refusal's facts, the row as a spreadsheet numbers it and the column by NSE's own name. */
    @Test
    void parse_whenTheFileIsRefused_givesTheReasonAndTheCell() {
        // Given
        String header = "SYMBOL,PURPOSE,EX-DATE,ISIN\n";
        byte[] notText = {'S', (byte) 0xFF, (byte) 0xFE};

        // When / Then
        assertThat(RefusalFacts.of(() -> parse("\n \n"))).isEqualTo(whole(Reason.NOTHING_IN_FILE));
        assertThat(RefusalFacts.of(() -> parse("SYMBOL,PURPOSE\nACME,Bonus 1:1\n"))).isEqualTo(whole(Reason.NOT_THIS_EXCHANGES_FILE));
        assertThat(RefusalFacts.of(() -> parse("SYMBOL,SYMBOL,PURPOSE,EX-DATE\n"))).isEqualTo(whole(Reason.NOT_THIS_EXCHANGES_FILE));
        assertThat(RefusalFacts.of(() -> parser.parse(new ByteArrayInputStream(notText)))).isEqualTo(whole(Reason.NOT_THIS_EXCHANGES_FILE));
        assertThat(RefusalFacts.of(() -> parse(header + "ACME,Bonus 1:1\n"))).isEqualTo(cell(2, null));
        assertThat(RefusalFacts.of(() -> parse(header + "ACME,\"Bonus 1:1,10-May-2025,\n"))).isEqualTo(cell(2, null));
        assertThat(RefusalFacts.of(() -> parse(header + "ACME,\"Bonus\" 1:1,10-May-2025,\n"))).isEqualTo(cell(2, null));
        assertThat(RefusalFacts.of(() -> parse(header + "ACME,Bonus \"1:1\",10-May-2025,\n"))).isEqualTo(cell(2, null));
        assertThat(RefusalFacts.of(() -> parse(header + "\nACME,,10-May-2025,\n"))).isEqualTo(cell(3, "PURPOSE"));
        assertThat(RefusalFacts.of(() -> parse(header + "ACME,Bonus 1:1,not-a-date,\n"))).isEqualTo(cell(2, "EX-DATE"));
        assertThat(RefusalFacts.of(() -> parse(header + "ACME,Bonus 1:1,10-May-2025,BAD\n"))).isEqualTo(cell(2, "ISIN"));
    }

    private static ExchangeFileRefusal whole(Reason reason) {
        return new ExchangeFileRefusal(reason, Optional.empty(), Optional.empty());
    }

    private static ExchangeFileRefusal cell(int row, String column) {
        return new ExchangeFileRefusal(Reason.ROW_NOT_READ, Optional.of(row), Optional.ofNullable(column));
    }
}
