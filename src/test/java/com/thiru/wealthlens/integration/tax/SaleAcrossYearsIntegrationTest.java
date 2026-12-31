package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentFundSharesRequest;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentFundSharesService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraftRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/**
 * One sale made before or after 31 March, over both years' tax (W-963 to W-965). Selling 1,000 bought at 1,000 for 1,263.20 gains 2,62,950
 * after charges, and for 700 loses 3,00,228.93; the salary alone is billed 2,92,500 in either year.
 */
class SaleAcrossYearsIntegrationTest extends AbstractTriedSaleIntegrationTest {

    private static final String SOLD = "SOLDBEFORE";
    private static final LocalDate LONG_AGO = LocalDate.of(2025, 6, 2);

    @Autowired
    private InstrumentFundSharesService instrumentFundSharesService;

    @Autowired
    private TaxpayerProfileRepository profiles;

    @Autowired
    private FilingDraftRepository drafts;

    private ResponseEntity<String> asked(String caller, String draftId, String code, String days) {
        return call(HttpMethod.POST, caller, "/drafts/" + draftId + "/sale-across-years", """
                {"stockCode": "%s", "brokerName": "ZERODHA", "exchangeName": "NSE", "quantity": 1000, "price": 1263.2%s}"""
                .formatted(code, days), null);
    }

    private JsonNode tried(String draftId, String code) {
        return answered(asked(OWNER, draftId, code, ""));
    }

    private JsonNode lossesToCarry(String draftId) {
        return answered(call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/losses-to-carry", null, null));
    }

    private static JsonNode answered(ResponseEntity<String> answer) {
        assertThat(answer.getStatusCode()).as(answer.getBody()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(answer.getBody());
    }

    @Test
    void trySale_whenTheLotTurnsLongTermInApril_countsBothYearsAndKeepsNothing() {
        // Given — bought on 2 February 2026: short-term today, long-term on 1 April 2027
        trade(SHARE, TransactionType.BUY, 1000, 1000, BOUGHT);
        String draftId = draft(true);
        Map<String, String> stored = stored();

        // When
        JsonNode view = tried(draftId, SHARE);

        // Then — 20 % of 2,62,950 with cess is 54,693.60; 12.5 % of the 1,37,950 over 1,25,000, with cess, is 17,933.50
        assertThat(view.get("nextYear").asString()).isEqualTo("2027-28");
        assertThat(view.get("nextYearEstimated").asBoolean()).isTrue();
        assertRupees(view, "/noSale/thisYear/asItStands/bill", "292500");
        assertRupees(view, "/noSale/nextYear/asItStands/bill", "292500");
        assertRupees(view, "/noSale/bill", "585000");
        assertThat(view.at("/soldThisYear/sale/lots/0/term").asString()).isEqualTo("SHORT_TERM");
        assertThat(view.at("/soldNextYear/sale/lots/0/term").asString()).isEqualTo("LONG_TERM");
        assertRupees(view, "/soldThisYear/years/bill", "639693.60");
        assertRupees(view, "/soldNextYear/years/bill", "602933.50");
        assertRupees(view, "/waitingSaves", "36760.10");
        assertThat(view.at("/soldNextYear/leftInHandOverBoth/amountInRupees").decimalValue()
                .subtract(view.at("/soldThisYear/leftInHandOverBoth/amountInRupees").decimalValue())).isEqualByComparingTo("36760.10");
        assertThat(view.get("notIncluded").toString()).contains("are a guess", "filed in time", "same on both days");
        assertThat(stored()).isEqualTo(stored);
    }

    @Test
    void trySale_whenThisYearsTaxFreeLimitIsUsed_usesNextYearsToo() {
        // Given — a long-term gain of 2,62,950 already made this year, over its 1,25,000
        registerIsins(SOLD);
        trade(SOLD, TransactionType.BUY, 1000, 1000, LONG_AGO);
        trade(SHARE, TransactionType.BUY, 1000, 1000, LONG_AGO);
        trade(SOLD, TransactionType.SELL, 1000, 1263.2, TODAY);

        // When
        JsonNode view = tried(draft(true), SHARE);

        // Then — this year all of the 2,62,950 is taxed, 34,183.50; next year 17,933.50; between them 12.5 % of 1,25,000 with cess
        assertRupees(view, "/noSale/bill", "602933.50");
        assertRupees(view, "/soldThisYear/years/bill", "637117");
        assertRupees(view, "/soldNextYear/years/bill", "620867");
        assertRupees(view, "/waitingSaves", "16250");
    }

    @Test
    void trySale_whenThisYearLeavesALoss_setsItAgainstNextYearsGain() {
        // Given
        registerIsins(SOLD);
        trade(SOLD, TransactionType.BUY, 1000, 1000, BOUGHT);
        trade(SHARE, TransactionType.BUY, 1000, 1000, BOUGHT);
        trade(SOLD, TransactionType.SELL, 1000, 700, TODAY);
        String draftId = draft(true);

        // When
        JsonNode losses = lossesToCarry(draftId);
        JsonNode view = tried(draftId, SHARE);

        // Then — the loss covers the whole gain in either year, so neither day adds tax
        assertThat(losses.get("losses")).hasSize(1);
        assertThat(losses.at("/losses/0/arose").asString()).isEqualTo("2026-27");
        assertThat(losses.at("/losses/0/lastUsableIn").asString()).isEqualTo("2034-35");
        assertRupees(losses, "/losses/0/shortTerm", "300228.93");
        assertRupees(losses, "/losses/0/longTerm", "0");
        assertThat(losses.get("returnDueOn").asString()).isEqualTo("2027-07-31");
        assertRupees(view, "/soldThisYear/years/bill", "585000");
        assertRupees(view, "/soldNextYear/years/bill", "585000");
        assertRupees(view, "/waitingSaves", "0");
    }

    @Test
    void lossesToCarry_whenNothingIsLost_listsNone() {
        // Given
        trade(SHARE, TransactionType.BUY, 1000, 1000, BOUGHT);

        // When / Then
        assertThat(lossesToCarry(draft(true)).get("losses")).isEmpty();
    }

    @Test
    void trySale_whenAFundsSharesAreKnownTwoYearsBack_estimatesFromThemAndRegistersNone() {
        // Given
        registerIsins("INDEXETF");
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.instruments SET kind = 'EXCHANGE_TRADED_FUND'"
                + " WHERE stock_code = 'INDEXETF'");
        instrumentFundSharesService.register(List.of(new InstrumentFundSharesRequest("INDEXETF", "2025-2026", 9_990, 10, 0, 0, 0)));
        trade("INDEXETF", TransactionType.BUY, 1000, 1000, LONG_AGO);
        String draftId = draft(true);
        Map<String, String> stored = stored();

        // When
        JsonNode view = tried(draftId, "INDEXETF");

        // Then
        assertThat(view.at("/soldThisYear/sale/fundSharesFrom").asString()).isEqualTo("2025-2026");
        assertThat(view.at("/soldNextYear/sale/fundSharesFrom").asString()).isEqualTo("2025-2026");
        assertThat(stored()).isEqualTo(stored);
    }

    @Test
    void trySale_whenADayIsOutsideItsYearOrTheDraftIsAnotherAccounts_expected400() {
        // Given
        trade(SHARE, TransactionType.BUY, 1000, 1000, BOUGHT);
        String draftId = draft(true);

        // When / Then
        assertThat(refused(asked(OWNER, draftId, SHARE, ", \"soldNextYearOn\": \"2027-03-31\"")).get("detail").asString())
                .contains("2027-04-01 to 2028-03-31");
        assertThat(refused(asked(OWNER, draftId, SHARE, ", \"soldNextYearOn\": \"2028-04-01\"")).get("detail").asString())
                .contains("2028-04-01 is not one");
        assertThat(refused(asked(OWNER, draftId, SHARE, ", \"soldOn\": \"2027-04-01\"")).get("detail").asString()).contains("2027-04-01");
        assertThat(refused(asked("stranger@example.com", draftId, SHARE, "")).at("/refusal/reason").asString()).isEqualTo("NO_SUCH_DRAFT");
    }

    @Test
    void compute_whenTheDraftIsForTheGuessedYear_expected400() {
        // Given — next year's draft may be kept, but the guess is never used for it
        draft(true);
        call(HttpMethod.POST, OWNER, "/profiles/" + profiles.findAll().getFirst().getId() + "/workspaces/2027/drafts",
                "{\"label\": \"Next year\"}", null);
        String early = drafts.findAll().stream().filter(kept -> kept.getTaxYearStart() == 2027).findFirst().orElseThrow().getId();
        patch(early, "\"rev-0\"", "[{\"op\": \"replace\", \"path\": \"/filing/dueDate\", \"value\": \"2028-07-31\"}]");

        // When / Then
        assertThat(refused(call(HttpMethod.POST, OWNER, "/drafts/" + early + "/compute", "{\"regime\": \"NEW_TAX_REGIME\"}", null)).get("detail").asString())
                .contains("2027-28");
        assertThat(refused(call(HttpMethod.GET, OWNER, "/drafts/" + early + "/losses-to-carry", null, null)).get("detail").asString())
                .contains("2027-28");
    }
}
