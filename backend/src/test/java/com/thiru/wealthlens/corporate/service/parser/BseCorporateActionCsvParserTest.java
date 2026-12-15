package com.thiru.wealthlens.corporate.service.parser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.service.parser.ExchangeCorporateActionParser.ParsedCsv;
import com.thiru.wealthlens.corporate.service.parser.ExchangeCorporateActionParser.ParsedRow;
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
        assertThat(bonus.stockCode()).isEqualTo("500209");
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
            assertThat(row.stockCode()).isEqualTo("500209");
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
