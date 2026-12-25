package com.thiru.wealthlens.portfolio.event.service.parser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.service.parser.ExchangeCorporateActionParser.ParsedCsv;
import com.thiru.wealthlens.portfolio.event.service.parser.ExchangeCorporateActionParser.ParsedRow;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class BseCorporateActionCsvParserTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final BseCorporateActionCsvParser parser = new BseCorporateActionCsvParser();

    private ParsedCsv parse(String csv) {
        return parser.parse(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void parse_whenBseRowsCoverStructuralAndNoiseRows_classifiesTypesAndCountsSkippedNoise() {
        // Given
        String csv = """
                Security Code,Security Name,Purpose,Ex Date,Record Date,ISIN
                500209,Infosys Ltd,Bonus 1:1,10-May-2025,11-May-2025,INE009A01021
                500001,HDFC Bank Ltd,Face Value Split From Face Value Rs 2 To Re 1,01/06/2025,02/06/2025,
                500002,Buyback Co,Buyback,15-Jun-2025,16-Jun-2025,
                500003,Demerger Co,Demerger of Undertaking,20-Jun-2025,21-Jun-2025,
                500004,Rights Co,Rights Issue,25-Jun-2025,26-Jun-2025,
                500009,Unknown Co,Capital Reduction,08-Jul-2025,09-Jul-2025,
                500005,Div Co,Dividend - Rs 5 Per Share,30-Jun-2025,01-Jul-2025,
                500006,Agm Co,AGM,05-Jul-2025,05-Jul-2025,
                500007,Egm Co,Extraordinary General Meeting,06-Jul-2025,06-Jul-2025,
                500008,Int Co,Interest Payment,07-Jul-2025,07-Jul-2025,
                """;

        // When
        ParsedCsv parsed = parse(csv);

        // Then
        assertThat(parsed.skippedNonStructural()).isEqualTo(4);
        assertThat(parsed.rows()).hasSize(6);
        ParsedRow bonus = parsed.rows().get(0);
        assertThat(bonus.exchangeCode()).isEqualTo("500209");
        assertThat(bonus.companyName()).isEqualTo("Infosys Ltd");
        assertThat(bonus.rawPurpose()).isEqualTo("Bonus 1:1");
        assertThat(bonus.exDate()).isEqualTo(LocalDate.of(2025, 5, 10));
        assertThat(bonus.recordDate()).isEqualTo(LocalDate.of(2025, 5, 11));
        assertThat(bonus.rawIsin()).isEqualTo("INE009A01021");
        assertThat(bonus.proposal().type()).isEqualTo(CorporateActionType.BONUS);
        assertThat(JSON.readTree(bonus.proposal().payloadJson()).get("ratio").asString()).isEqualTo("1:1");

        ParsedRow split = parsed.rows().get(1);
        assertThat(split.exDate()).isEqualTo(LocalDate.of(2025, 6, 1));
        assertThat(split.recordDate()).isEqualTo(LocalDate.of(2025, 6, 2));
        assertThat(split.rawIsin()).isNull();
        assertThat(split.proposal().type()).isEqualTo(CorporateActionType.STOCK_SPLIT);
        assertThat(JSON.readTree(split.proposal().payloadJson()).has("ratio")).isFalse();
        assertThat(parsed.rows()).extracting(row -> row.proposal().type()).containsExactly(
                CorporateActionType.BONUS, CorporateActionType.STOCK_SPLIT, CorporateActionType.BUYBACK,
                CorporateActionType.DEMERGER, CorporateActionType.RIGHTS_ISSUANCE, null);
        assertThat(parsed.rows().get(5).proposal().payloadJson()).isNull();
    }

    @Test
    void parse_whenTheFileHasBsesRealShape_readsBothNamesAndTheRealDateForm() {
        // Given — BSE's real shape: eleven unquoted headers (its name columns both present), dates as "18 Dec 2026"
        String csv = "Security Code,Security Name,Company Name,Ex Date,Purpose,Record Date,BC Start Date, BC End Date\t,"
                + "ND Start Date,ND End Date,Actual Payment Date\n"
                + "500100,ACME,Acme Ltd,18 Dec 2026,Right Issue of Equity Shares,19 Dec 2026,20 Dec 2026,21 Dec 2026,22 Dec 2026,"
                + "23 Dec 2026,24 Dec 2026\n"
                + "500100,ACME,Acme Ltd,18 Dec 2026,Resolution Plan -Suspension,19 Dec 2026,20 Dec 2026,21 Dec 2026,22 Dec 2026,"
                + "23 Dec 2026,24 Dec 2026\n"
                + "500100,ACME,Acme Ltd,18 Dec 2026,Dividend - Rs 5 Per Share,19 Dec 2026,20 Dec 2026,21 Dec 2026,22 Dec 2026,"
                + "23 Dec 2026,24 Dec 2026\n"
                + "500100,ACME,Acme Ltd,18 Dec 2026,Bonus 3:1,19 Dec 2026,20 Dec 2026,21 Dec 2026,22 Dec 2026,23 Dec 2026,"
                + "24 Dec 2026\n"
                + "500100,ACME,Acme Ltd,18 Dec 2026,Face Value Split From Rs 10 To Rs 2,19 Dec 2026,20 Dec 2026,21 Dec 2026,"
                + "22 Dec 2026,23 Dec 2026,24 Dec 2026\n";

        // When
        ParsedCsv parsed = parse(csv);

        // Then — right issue, resolution plan, bonus and split are staged; the dividend is skipped
        assertThat(parsed.skippedNonStructural()).isEqualTo(1);
        assertThat(parsed.rows()).hasSize(4);
        ParsedRow rightIssue = parsed.rows().get(0);
        assertThat(rightIssue.exchangeCode()).isEqualTo("500100");
        assertThat(rightIssue.companyName()).isEqualTo("Acme Ltd");
        assertThat(rightIssue.exDate()).isEqualTo(LocalDate.of(2026, 12, 18));
        assertThat(rightIssue.recordDate()).isEqualTo(LocalDate.of(2026, 12, 19));
        assertThat(rightIssue.proposal().type()).isEqualTo(CorporateActionType.RIGHTS_ISSUANCE);
        ParsedRow resolution = parsed.rows().get(1);
        assertThat(resolution.proposal().type()).isNull();
        assertThat(resolution.proposal().payloadJson()).isNull();
        ParsedRow bonus = parsed.rows().get(2);
        assertThat(bonus.proposal().type()).isEqualTo(CorporateActionType.BONUS);
        assertThat(JSON.readTree(bonus.proposal().payloadJson()).get("ratio").asString()).isEqualTo("3:1");
        ParsedRow split = parsed.rows().get(3);
        assertThat(split.proposal().type()).isEqualTo(CorporateActionType.STOCK_SPLIT);
        assertThat(JSON.readTree(split.proposal().payloadJson()).has("ratio")).isFalse();
    }

    @Test
    void parse_whenBseDatesAreDashBlankOrImpossible_readsNoneAndRefusesTheImpossibleDay() {
        // Given — "-" and a blank cell are no date; 32 Dec 2026 is not a date
        String noDates = """
                Security Code,Security Name,Company Name,Ex Date,Record Date,Purpose
                500100,ACME,Acme Ltd,-,-,Bonus 1:1
                500101,BETA,Beta Ltd,,,Split 2:1
                """;

        // When
        ParsedCsv parsed = parse(noDates);

        // Then
        assertThat(parsed.rows()).extracting(ParsedRow::exDate).containsOnlyNulls();
        assertThat(parsed.rows()).extracting(ParsedRow::recordDate).containsOnlyNulls();
        assertThatThrownBy(() -> parse("Security Code,Security Name,Company Name,Ex Date,Record Date,Purpose\n"
                + "500100,ACME,Acme Ltd,32 Dec 2026,19 Dec 2026,Bonus 1:1\n"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Row 2")
                .hasMessageContaining("Ex Date").hasMessageContaining("32 Dec 2026");
    }

    @Test
    void parse_whenARowBreaksAfterTheName_joinsItsTwoLinesAndReadsTheRowsAfter() {
        // Given — BSE ends some fund rows after the name and starts the next line with the comma
        String csv = "Security Code,Security Name,Company Name,Ex Date,Purpose,Record Date\r\n"
                + "500100,ACMEFMP,Acme Fixed Maturity Plan\r\n"
                + ",14 May 2025,Redemption of Mutual Fund ,15 May 2025\r\n"
                + "500101,BETA,Beta Ltd,16 May 2025,Bonus issue 1:1,17 May 2025\r\n";

        // When
        ParsedCsv parsed = parse(csv);

        // Then
        assertThat(parsed.rows()).hasSize(2);
        ParsedRow broken = parsed.rows().getFirst();
        assertThat(broken.exchangeCode()).isEqualTo("500100");
        assertThat(broken.companyName()).isEqualTo("Acme Fixed Maturity Plan");
        assertThat(broken.rawPurpose()).isEqualTo("Redemption of Mutual Fund");
        assertThat(broken.exDate()).isEqualTo(LocalDate.of(2025, 5, 14));
        assertThat(broken.recordDate()).isEqualTo(LocalDate.of(2025, 5, 15));
        assertThat(parsed.rows().getLast().exchangeCode()).isEqualTo("500101");
        assertThat(parsed.rows().getLast().proposal().type()).isEqualTo(CorporateActionType.BONUS);
    }

    @Test
    void parse_whenARowBreaksInsideTheName_joinsTheNameToo() {
        // Given — a lone carriage return inside the fund's name
        String csv = "Security Code,Security Name,Company Name,Ex Date,Purpose,Record Date\r\n"
                + "500100,ACMEFMP,Acme FMP Series 1\r - Regular Growth,14 May 2025,Redemption of Mutual Fund ,15 May 2025\r\n";

        // When
        ParsedCsv parsed = parse(csv);

        // Then
        assertThat(parsed.rows()).hasSize(1);
        assertThat(parsed.rows().getFirst().companyName()).isEqualTo("Acme FMP Series 1 - Regular Growth");
        assertThat(parsed.rows().getFirst().exDate()).isEqualTo(LocalDate.of(2025, 5, 14));
    }

    @Test
    void parse_whenAShortRowIsNotContinued_refusesNamingIt() {
        // Given — two short rows, each starting with its own code, are never joined into one
        String csv = """
                Security Code,Security Name,Company Name,Ex Date,Purpose,Record Date
                500100,ACMEFMP,Acme Fixed Maturity Plan
                500101,BETA,Beta Ltd,16 May 2025
                """;

        // When / Then
        assertThatThrownBy(() -> parse(csv)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Row 2").hasMessageContaining("3 fields");
    }

    @Test
    void parse_whenHeadersDifferInCaseAndHyphens_matchesThem() {
        // Given
        String csv = """
                 security code , security name , purpose , ex-date , record-date
                500209,Infosys Ltd,Stock Split 2:1,10-May-2025,11-May-2025
                """;

        // When
        ParsedCsv parsed = parse(csv);

        // Then
        assertThat(parsed.rows()).singleElement().satisfies(row -> {
            assertThat(row.exchangeCode()).isEqualTo("500209");
            assertThat(row.rawPurpose()).isEqualTo("Stock Split 2:1");
            assertThat(row.proposal().type()).isEqualTo(CorporateActionType.STOCK_SPLIT);
            assertThat(JSON.readTree(row.proposal().payloadJson()).get("ratio").asString()).isEqualTo("2:1");
        });
    }

    @Test
    void parse_whenSecurityCodeColumnIsMissing_refusesNamingIt() {
        // When / Then
        assertThatThrownBy(() -> parse("Security Name,Purpose,Ex Date\nInfosys Ltd,Bonus 1:1,10-May-2025\n"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("missing required column(s)")
                .hasMessageContaining("Security Code");
    }

    @Test
    void parse_whenHeaderIsEmpty_refusesNamingTheEmptyFile() {
        // When / Then
        assertThatThrownBy(() -> parse(""))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("BSE corporate-action CSV is empty");
    }
}
