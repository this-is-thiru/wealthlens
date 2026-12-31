package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.charges.service.ChargeSeederService;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentFundSharesRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentFundSharesService;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraftRepository;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A sale tried on a TY 2026-27 draft, now and once its units are long-term (W-957, W-958), on the shipped rate cards and rules.
 *
 * <p>By hand. Salary 24,00,000 less 75,000 is 23,25,000: 2,81,250, with 4 % cess 2,92,500. 1,000 shares bought at 1,000 on 2-2-2026 bear,
 * besides securities transaction tax, exchange 29.70, IPFT 1.00, SEBI 1.00, stamp duty 150 and GST 5.71: 187.41, so they cost 10,00,187.41.
 * Sold at 1,263.20 they fetch 12,63,200 and bear exchange 38.78, SEBI 1.26, DP 13, GST 9.55 (62.59) and transaction tax 1,263, in all
 * 1,325.59. That tax reduces no gain, so the gain is 12,63,200 − 10,00,187.41 − 62.59 = 2,62,950.
 */
class SaleWhatIfIntegrationTest extends AbstractIntegrationTest {

    /** The day every sale here is tried on. */
    @TestConfiguration
    static class FixedDay {

        @Bean
        @Primary
        Clock fixedDay() {
            return Clock.fixed(Instant.parse("2026-12-31T06:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    private static final String OWNER = "sale-trier@example.com";
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 31);
    private static final LocalDate BOUGHT = LocalDate.of(2026, 2, 2);
    private static final String SHARE = "TRIED";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private PortfolioService portfolioService;

    @Autowired
    private ChargeSeederService chargeSeederService;

    @Autowired
    private InstrumentFundSharesService instrumentFundSharesService;

    @Autowired
    private TaxpayerProfileRepository taxpayerProfileRepository;

    @Autowired
    private FilingDraftRepository filingDraftRepository;

    @BeforeEach
    void seedTheCards() {
        haveAccounts(OWNER);
        chargeSeederService.seed("sale-what-if");
        registerIsins(SHARE);
    }

    private ResponseEntity<String> call(HttpMethod method, String caller, String path, String body, String ifMatch) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(caller));
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (ifMatch != null) {
            headers.set(HttpHeaders.IF_MATCH, ifMatch);
        }
        return exchange(URI.create(serverUrl + "/api/v1/me/tax" + path), method, new HttpEntity<>(body, headers), String.class);
    }

    private String draft(boolean takesTrades) {
        call(HttpMethod.POST, OWNER, "/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT", "accountHolderId": %s}""".formatted(takesTrades ? "\"" + ownHolderId(OWNER) + "\"" : "null"), null);
        call(HttpMethod.POST, OWNER, "/profiles/" + taxpayerProfileRepository.findAll().getFirst().getId() + "/workspaces/2026/drafts",
                "{\"label\": \"Mine\"}", null);
        String draftId = filingDraftRepository.findAll().getFirst().getId();
        patch(draftId, "\"rev-0\"", """
                [{"op": "add", "path": "/entered/employments/-", "value": {
                  "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 2400000}}],
                  "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
                  "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}},
                 {"op": "replace", "path": "/filing/dueDate", "value": "2027-07-31"},
                 {"op": "replace", "path": "/filing/taxAtSource", "value": {"amountInRupees": 292500}}]""");
        return draftId;
    }

    private void patch(String draftId, String ifMatch, String body) {
        ResponseEntity<String> saved = call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId, body, ifMatch);
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
    }

    private String trade(String code, TransactionType type, double quantity, double price, LocalDate on) {
        AssetRequest request = new AssetRequest();
        request.setStockCode(code);
        request.setStockName(code);
        request.setExchangeName("NSE");
        request.setBrokerName(BrokerName.ZERODHA);
        request.setAssetType(AssetType.EQUITY);
        request.setTransactionType(type);
        request.setQuantity(quantity);
        request.setPrice(price);
        request.setTransactionDate(on);
        request.setAccountHolderId(ownHolderId(OWNER));
        return portfolioService.addTransactionV2(UserMail.from(OWNER), request);
    }

    private ResponseEntity<String> trySale(String caller, String draftId, String code, String quantity, String price, String soldOn) {
        return call(HttpMethod.POST, caller, "/drafts/" + draftId + "/sale-what-if", """
                {"stockCode": "%s", "brokerName": "ZERODHA", "exchangeName": "NSE", "quantity": %s, "price": %s%s}"""
                .formatted(code, quantity, price, soldOn == null ? "" : ", \"soldOn\": \"" + soldOn + "\""), null);
    }

    private JsonNode tried(String draftId, String code, String quantity, String price) {
        ResponseEntity<String> answered = trySale(OWNER, draftId, code, quantity, price, null);
        assertThat(answered.getStatusCode()).as(answered.getBody()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(answered.getBody());
    }

    private static void assertRupees(JsonNode view, String pointer, String expected) {
        assertThat(view.at(pointer + "/amountInRupees").decimalValue()).as(pointer).isEqualByComparingTo(new BigDecimal(expected));
    }

    private static JsonNode refused(ResponseEntity<String> answered) {
        assertThat(answered.getStatusCode()).as(answered.getBody()).isEqualTo(HttpStatus.BAD_REQUEST);
        return JSON.readTree(answered.getBody());
    }

    /** Every table's rows but the log of requests themselves, so a try that leaves anything behind anywhere is seen. */
    private Map<String, String> stored() {
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        Map<String, String> sums = new TreeMap<>();
        jdbc.queryForList("SELECT table_schema || '.' || table_name FROM information_schema.tables"
                + " WHERE table_schema IN ('identity', 'portfolio', 'tax') AND table_type = 'BASE TABLE'"
                + " AND table_name <> 'privacy_processing_log'", String.class)
                .forEach(table -> sums.put(table, jdbc.queryForObject("SELECT count(*) || ':' || coalesce(md5(string_agg(t::text, '|'"
                        + " ORDER BY t::text)), '') FROM " + table + " t", String.class)));
        return sums;
    }

    @Test
    void trySale_whenTheUnitsAreShortTerm_answersTheSaleNowAndOnTheDayTheyTurnLongTermAndKeepsNothing() {
        // Given
        trade(SHARE, TransactionType.BUY, 1000, 1000, BOUGHT);
        String draftId = draft(true);
        Map<String, String> stored = stored();

        // When
        JsonNode view = tried(draftId, SHARE, "1000", "1263.2");

        // Then — now: 20 % of 2,62,950 is 52,590, with cess 54,693.60
        assertRupees(view, "/before/asItStands/bill", "292500");
        assertThat(view.at("/sale/soldOn").asString()).isEqualTo("2026-12-31");
        assertThat(view.at("/sale/lots").size()).isEqualTo(1);
        assertThat(view.at("/sale/lots/0/term").asString()).isEqualTo("SHORT_TERM");
        assertRupees(view, "/sale/lots/0/gain", "262950");
        assertRupees(view, "/sale/saleValue", "1263200");
        assertRupees(view, "/sale/charges", "1325.59");
        assertThat(view.at("/sale/chargesPriced").asBoolean()).isTrue();
        assertRupees(view, "/sale/after/asItStands/totalIncome", "2587950");
        assertRupees(view, "/sale/after/asItStands/bill", "347193.60");
        assertRupees(view, "/sale/change/asItStands", "54693.60");
        assertRupees(view, "/sale/leftInHand", "1207180.81");
        assertThat(view.at("/sale/fundSharesFrom").isNull()).isTrue();

        // And — twelve months end 2-2-2027. From the 3rd, 12.5 % of 2,62,950 less 1,25,000 is 17,243.75, with cess 17,933.50
        assertThat(view.at("/waiting/longTermFrom").asString()).isEqualTo("2027-02-03");
        assertThat(view.at("/waiting/sale/soldOn").asString()).isEqualTo("2027-02-03");
        assertThat(view.at("/waiting/sale/lots/0/term").asString()).isEqualTo("LONG_TERM");
        assertRupees(view, "/waiting/sale/change/asItStands", "17933.50");
        assertRupees(view, "/waiting/sale/leftInHand", "1243940.91");
        assertThat(view.at("/waiting/says").isNull()).isTrue();
        assertThat(view.get("notIncluded").toString()).contains("waiting assumes it stays the same", "ask a tax expert", "Interest for paying tax late");
        assertThat(stored()).isEqualTo(stored);
    }

    @Test
    void trySale_whenTheSaleIsThenMade_isWhatItCameTo() {
        // Given — two purchases, the sale taking all of the first and part of the second, and the same sale just made of other units
        trade(SHARE, TransactionType.BUY, 100, 900, BOUGHT);
        trade(SHARE, TransactionType.BUY, 100, 1000, LocalDate.of(2026, 7, 1));
        trade(SHARE, TransactionType.BUY, 100, 1100, LocalDate.of(2026, 8, 3));
        String draftId = draft(true);
        trade(SHARE, TransactionType.SELL, 50, 1500, TODAY);

        // When — equal to the sale just made in every fact, so a repeat by the look of it
        JsonNode view = tried(draftId, SHARE, "50", "1500");
        JsonNode larger = tried(draftId, SHARE, "120", "1500");
        trade(SHARE, TransactionType.SELL, 120, 1500, TODAY);
        ResponseEntity<String> computed = call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/compute", "{\"regime\": \"NEW_TAX_REGIME\"}", null);

        // Then
        assertThat(view.at("/sale/lots").size()).isEqualTo(1);
        assertRupees(view, "/sale/saleValue", "75000");
        assertThat(larger.at("/sale/lots").size()).isEqualTo(2);
        assertThat(larger.at("/sale/lots/0/quantity").asDouble()).isEqualTo(50);
        assertThat(larger.at("/sale/lots/1/quantity").asDouble()).isEqualTo(70);
        assertThat(computed.getStatusCode()).as(computed.getBody()).isEqualTo(HttpStatus.OK);
        assertRupees(JSON.readTree(computed.getBody()), "/tax/bill", larger.at("/sale/after/asItStands/bill/amountInRupees").asString());
        double charged = userChargeOfTheLastSale();
        assertRupees(larger, "/sale/charges", BigDecimal.valueOf(charged).toPlainString());
    }

    private double userChargeOfTheLastSale() {
        return new JdbcTemplate(postgresDataSource).queryForObject("SELECT total_charges FROM portfolio.user_charges WHERE event = 'SELL'"
                + " AND quantity = 120", Double.class);
    }

    @Test
    void trySale_whenItIsALoss_cutsTheTaxOnlyWhereThereIsAGainToMeet() {
        // Given — sold at 995.80: 9,95,800 less 10,00,187.41 and 52.59 (exchange 30.57, SEBI 1.00, DP 13, GST 8.02) is a loss of 4,440; with
        // transaction tax of 996 the sale bears 1,048.59
        registerIsins("GAINED");
        trade(SHARE, TransactionType.BUY, 1000, 1000, BOUGHT);
        String draftId = draft(true);

        // When
        JsonNode alone = tried(draftId, SHARE, "1000", "995.8");
        trade("GAINED", TransactionType.BUY, 1000, 1000, BOUGHT);
        trade("GAINED", TransactionType.SELL, 1000, 1263.2, TODAY);
        JsonNode besideAGain = tried(draftId, SHARE, "1000", "995.8");

        // Then — salary cannot meet it; a gain of 2,62,950 does: 20 % of 4,440 is 888, with cess 923.52
        assertRupees(alone, "/sale/lots/0/gain", "-4440");
        assertRupees(alone, "/sale/change/asItStands", "0");
        assertRupees(alone, "/sale/leftInHand", "994751.41");
        assertRupees(besideAGain, "/sale/change/asItStands", "-923.52");
        assertRupees(besideAGain, "/sale/leftInHand", "995674.93");
    }

    @Test
    void trySale_whenALossWasCarriedIn_taxesWhatIsLeftOfTheGain() {
        // Given — 1,00,000 of short-term loss from TY 2024-25: 20 % of 1,62,950 is 32,590, with cess 33,893.60
        trade(SHARE, TransactionType.BUY, 1000, 1000, BOUGHT);
        String draftId = draft(true);
        patch(draftId, "\"rev-1\"", """
                [{"op": "add", "path": "/brought/capitalLossCarriedForward/2024", "value": {
                  "shortTermLoss": {"amountInRupees": 100000}, "longTermLoss": {"amountInRupees": 0},
                  "shortTermAbsorbedSince": {"amountInRupees": 0}, "longTermAbsorbedSince": {"amountInRupees": 0},
                  "determinedInReturnFiledInTime": true}}]""");

        // When / Then
        assertRupees(tried(draftId, SHARE, "1000", "1263.2"), "/sale/change/asItStands", "33893.60");
    }

    @Test
    void trySale_whenThereIsNoLaterDayToCompare_saysWhy() {
        // Given — twelve months from 1-7-2026 end after the year; from 2-6-2025 they are over
        registerIsins("LONGHELD");
        trade(SHARE, TransactionType.BUY, 10, 1000, LocalDate.of(2026, 7, 1));
        trade("LONGHELD", TransactionType.BUY, 10, 1000, LocalDate.of(2025, 6, 2));
        String draftId = draft(true);

        // When
        JsonNode nextYear = tried(draftId, SHARE, "10", "1200").get("waiting");
        JsonNode already = tried(draftId, "LONGHELD", "10", "1200").get("waiting");

        // Then
        assertThat(nextYear.get("longTermFrom").isNull()).isTrue();
        assertThat(nextYear.get("sale").isNull()).isTrue();
        assertThat(nextYear.get("says").asString()).contains("only after 2027-03-31");
        assertThat(already.get("longTermFrom").asString()).isEqualTo("2026-06-03");
        assertThat(already.get("sale").isNull()).isTrue();
        assertThat(already.get("says").asString()).isEqualTo("Every unit sold is long-term already");
    }

    @Test
    void trySale_whenOnlyLastYearsFundSharesAreRegistered_estimatesFromThemAndRegistersNone() {
        // Given — a fund 99.9 % in listed shares in 2025-26, and one with no figures
        registerIsins("INDEXETF", "NEWETF");
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.instruments SET kind = 'EXCHANGE_TRADED_FUND'"
                + " WHERE stock_code IN ('INDEXETF', 'NEWETF')");
        instrumentFundSharesService.register(List.of(new InstrumentFundSharesRequest("INDEXETF", "2025-2026", 9_990, 10, 0, 0, 0)));
        trade("INDEXETF", TransactionType.BUY, 100, 250, LocalDate.of(2025, 6, 2));
        trade("NEWETF", TransactionType.BUY, 100, 250, LocalDate.of(2025, 6, 2));
        String draftId = draft(true);
        Map<String, String> stored = stored();

        // When
        JsonNode estimated = tried(draftId, "INDEXETF", "100", "300");
        JsonNode unknown = refused(trySale(OWNER, draftId, "NEWETF", "100", "300", null));

        // Then
        assertThat(estimated.at("/sale/fundSharesFrom").asString()).isEqualTo("2025-2026");
        assertThat(estimated.at("/sale/lots/0/term").asString()).isEqualTo("LONG_TERM");
        assertThat(unknown.get("detail").asString()).contains("NEWETF");
        assertThat(stored()).isEqualTo(stored);
    }

    @Test
    void trySale_whenMakingItWouldBeRefusedOrWait_isRefusedSayingWhy() {
        // Given — ten bought today, so selling ten at the same price would ask whether the pair is a returned tender
        trade(SHARE, TransactionType.BUY, 10, 1000, TODAY);
        String draftId = draft(true);
        Map<String, String> stored = stored();

        // When
        JsonNode waits = refused(trySale(OWNER, draftId, SHARE, "10", "1000", null));
        JsonNode tooMany = refused(trySale(OWNER, draftId, SHARE, "11", "1200", null));
        JsonNode notHeld = refused(trySale(OWNER, draftId, "NOTHELD", "1", "1200", null));

        // Then
        assertThat(waits.at("/refusal/reason").asString()).isEqualTo("WAITS_FOR_ANSWER");
        assertThat(tooMany.at("/refusal/reason").asString()).isEqualTo("NOT_ENOUGH_SHARES");
        assertThat(notHeld.at("/refusal/reason").asString()).isEqualTo("NOT_ENOUGH_SHARES");
        assertThat(stored()).isEqualTo(stored);
    }

    @Test
    void trySale_whenTheDayIsNotOneLeftOfTheYear_expected400() {
        // Given
        trade(SHARE, TransactionType.BUY, 10, 1000, BOUGHT);
        String draftId = draft(true);

        // When / Then
        assertThat(refused(trySale(OWNER, draftId, SHARE, "10", "1200", "2026-12-30")).get("detail").asString()).contains("2026-12-30 is not one");
        assertThat(refused(trySale(OWNER, draftId, SHARE, "10", "1200", "2027-04-01")).get("detail").asString()).contains("2027-04-01 is not one");
    }

    @Test
    void trySale_whenTheDraftIsAnotherAccountsOrTakesNoTrades_expected400() {
        // Given
        trade(SHARE, TransactionType.BUY, 10, 1000, BOUGHT);
        String draftId = draft(false);

        // When / Then
        assertThat(refused(trySale("stranger@example.com", draftId, SHARE, "10", "1200", null)).at("/refusal/reason").asString())
                .isEqualTo("NO_SUCH_DRAFT");
        assertThat(refused(trySale(OWNER, draftId, SHARE, "10", "1200", null)).at("/refusal/reason").asString()).isEqualTo("TAKES_NO_TRADES");
    }
}
