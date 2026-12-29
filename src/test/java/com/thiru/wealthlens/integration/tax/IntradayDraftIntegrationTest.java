package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraftRepository;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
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
import tools.jackson.databind.JsonNode;

/**
 * An intraday pair recorded through the trade route, priced on the shipped cards, reaches the year's tax bill (W-621, D-1556).
 * TY 2026-27, the new regime, a salary of 20,00,000 after the standard deduction, whose bill alone is 2,08,000. Figures by hand
 * in {@code docs/taxplanning-build/plans/W-621.md (tag docs-history-m6)}.
 */
class IntradayDraftIntegrationTest extends AbstractChargeAuditIntegrationTest {

    /** The day every computation here is made on. */
    @TestConfiguration
    static class FixedDay {

        @Bean
        @Primary
        Clock fixedDay() {
            return Clock.fixed(Instant.parse("2026-11-06T06:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    private static final String DAY = "2026-06-10";
    private static final String ENTRIES = """
            [{"op": "add", "path": "/entered/employments/-", "value": {
              "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 2075000}}],
              "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
              "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}},
             {"op": "replace", "path": "/filing/dueDate", "value": "2027-07-31"},
             {"op": "replace", "path": "/filing/taxAtSource", "value": {"amountInRupees": 0}}]""";

    @Autowired
    private TaxpayerProfileRepository taxpayerProfileRepository;

    @Autowired
    private FilingDraftRepository filingDraftRepository;

    @BeforeEach
    void registerTheTradedIsin() {
        registerIsins("INFY");
    }

    @Test
    void compute_whenAnIntradayPairMadeAProfit_taxesItAfterItsCharges() {
        // Given
        intraday("BUY", 100, 1000, 0);
        intraday("SELL", 100, 1080, 0);

        // When / Then -- 8,000 less 30.34 and 54.65 is 7,915.01; income 20,07,920, tax 2,01,980 and 8,079.20 cess;
        // only the amount payable is rounded to ten (2025 s.516)
        assertBill("210059.20");
    }

    @Test
    void compute_whenAChargeWasEnteredWithoutAType_doesNotDeductIt() {
        // Given
        intraday("BUY", 100, 1000, 0);
        intraday("SELL", 100, 1080, 50);

        // When / Then -- the 50 is told but not deducted
        assertBill("210059.20");
    }

    @Test
    void compute_whenAnIntradayPairMadeALoss_leavesTheSalarysBill() {
        // Given
        intraday("BUY", 100, 1080, 0);
        intraday("SELL", 100, 1000, 0);

        // When / Then
        assertBill("208000");
    }

    @Test
    void compute_whenADayIsNotSquaredOff_expected400WhileTheGainsViewStillAnswers() {
        // Given
        intraday("BUY", 100, 1000, 0);
        intraday("SELL", 60, 1080, 0);

        // When
        ResponseEntity<String> computed = compute();

        // Then
        assertThat(computed.getStatusCode()).as(computed.getBody()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(json(computed).get("detail").asString()).contains("INFY on " + DAY + " at ZERODHA are not squared off");
        assertThat(json(computed).at("/refusal/reason").asString()).isEqualTo("SAME_DAY_TRADES_NOT_MATCHED");
        assertThat(json(computed).at("/refusal/tradedOn").asString()).isEqualTo(DAY.toString());
        ResponseEntity<String> gains = get("/api/v1/me/tax/profiles/" + profileId() + "/capital-gains/2026");
        assertThat(gains.getStatusCode()).as(gains.getBody()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void calendar_whenThereAreIntradayTrades_notesTheLawsDueDatesOnTheReturn() {
        // Given — 31 July stated; with business income it is 31 August, or 31 October with an audit (W-628)
        intraday("BUY", 100, 1000, 0);
        intraday("SELL", 100, 1080, 0);

        // When
        ResponseEntity<String> calendar = get("/api/v1/me/tax/drafts/" + draft(ENTRIES) + "/calendar");

        // Then
        assertThat(calendar.getStatusCode()).as(calendar.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(json(calendar).get("entries").findValuesAsString("note")).filteredOn(note -> !note.isEmpty())
                .singleElement().asString().contains("due on 2027-08-31 or 2027-10-31, depending on ACCOUNTS_AUDIT_REQUIRED");
    }

    @Test
    void forecast_whenAnEarlierOldRegimeChoiceContinues_standsOnItUntilItIsWithdrawn() {
        // Given -- the old regime chosen for 2024-25 with business income, as the draft states it (W-082e)
        intraday("BUY", 100, 1000, 0);
        intraday("SELL", 100, 1080, 0);
        String draftId = draft(ENTRIES.replace("[{\"op\": \"add\"", "[" + chosenFor2024(null) + ", {\"op\": \"add\""));

        // When
        ResponseEntity<String> forecast = get("/api/v1/me/tax/drafts/" + draftId + "/forecast");
        ResponseEntity<String> compared = call(HttpMethod.POST, "/api/v1/me/tax/drafts/" + draftId + "/compare-regimes",
                generateToken(EMAIL), Map.of());

        // Then
        assertThat(forecast.getStatusCode()).as(forecast.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(json(forecast).get("regime").asString()).isEqualTo("FIRST_SCHEDULE_RATES");
        assertThat(compared.getStatusCode()).as(compared.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(json(compared).at("/standings/0/standing").asString()).isEqualTo("CONTINUING");
        assertThat(json(compared).at("/standings/1/standing").asString()).isEqualTo("BY_WITHDRAWAL");
    }

    @Test
    void compute_whenTheOldRegimeWasWithdrawnBefore_expected400ForItAndABillForTheNew() {
        // Given
        intraday("BUY", 100, 1000, 0);
        intraday("SELL", 100, 1080, 0);
        String draftId = draft(ENTRIES.replace("[{\"op\": \"add\"", "[" + chosenFor2024(2025) + ", {\"op\": \"add\""));

        // When
        ResponseEntity<String> old = compute(draftId, "FIRST_SCHEDULE_RATES");

        // Then
        assertThat(old.getStatusCode()).as(old.getBody()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(json(old).get("detail").asString()).contains("chosen for 2024-25 and withdrawn for 2025-26");
        assertThat(compute(draftId, "NEW_TAX_REGIME").getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void compute_whenTheReturnIsLate_expected400ForTheOldRegimeUntilThePersonSaysTheyFiledOnIt() {
        // Given -- due 31-7-2027 and furnished the day after (W-626)
        String draftId = draft(ENTRIES.replace("[{\"op\": \"add\"",
                "[{\"op\": \"add\", \"path\": \"/filing/furnishedOn\", \"value\": \"2027-08-01\"}, {\"op\": \"add\""));

        // When
        ResponseEntity<String> old = compute(draftId, "FIRST_SCHEDULE_RATES");
        ResponseEntity<String> form = call(HttpMethod.POST, "/api/v1/me/tax/drafts/" + draftId + "/itr-form",
                generateToken(EMAIL), Map.of("regime", "FIRST_SCHEDULE_RATES", "returnKind", "S263_1"));

        // Then
        assertThat(old.getStatusCode()).as(old.getBody()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(json(old).get("detail").asString()).contains("had to be chosen by 2027-07-31", "furnished on 2027-08-01");
        assertThat(form.getStatusCode()).as(form.getBody()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(json(form).get("detail").asString()).contains("had to be chosen by 2027-07-31");
        assertThat(json(old).at("/refusal/reason").asString()).isEqualTo("REGIME_CHOSEN_TOO_LATE");
        assertThat(json(form).at("/refusal/reason").asString()).isEqualTo("REGIME_CHOSEN_TOO_LATE");
        assertThat(compute(draftId, "NEW_TAX_REGIME").getStatusCode()).isEqualTo(HttpStatus.OK);

        // When -- they say they filed on it
        for (Map<String, String> status : List.of(Map.of("status", "READY"),
                Map.of("status", "ACTED_ON", "regimeCode", "FIRST_SCHEDULE_RATES"))) {
            ResponseEntity<String> moved = call(HttpMethod.POST, "/api/v1/me/tax/drafts/" + draftId + "/status",
                    generateToken(EMAIL), status);
            assertThat(moved.getStatusCode()).as(moved.getBody()).isEqualTo(HttpStatus.OK);
        }

        // Then
        assertThat(compute(draftId, "FIRST_SCHEDULE_RATES").getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void compute_whenTheReturnWasRevised_chargesTheRevisionFeeAndNothingForLateness() {
        // Given -- furnished in time on 20-7-2027 under the new regime, revised on 10-1-2028 (W-631)
        String draftId = draft(ENTRIES.replace("[{\"op\": \"add\"", "[" + revisedFrom("NEW_TAX_REGIME") + ", {\"op\": \"add\""));

        // When
        ResponseEntity<String> computed = compute(draftId, "NEW_TAX_REGIME");
        ResponseEntity<String> old = compute(draftId, "FIRST_SCHEDULE_RATES");

        // Then -- 2025 s.428(b)(ii): 5,000 above 5,00,000 of total income
        assertThat(computed.getStatusCode()).as(computed.getBody()).isEqualTo(HttpStatus.OK);
        List<JsonNode> charged = json(computed).at("/tax/interestAndFees").valueStream().toList();
        assertThat(charged).extracting(item -> item.get("rule").asString()).contains("FEE-REVISED-RETURN")
                .doesNotContain("FEE-LATE-RETURN", "INT-LATE-RETURN");
        assertThat(charged).filteredOn(item -> item.get("rule").asString().equals("FEE-REVISED-RETURN")).singleElement()
                .satisfies(item -> assertThat(item.at("/amount/amountInRupees").decimalValue()).isEqualByComparingTo("5000"));
        assertThat(old.getStatusCode()).as(old.getBody()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(json(old).get("detail").asString()).contains("the first return used NEW_TAX_REGIME");
    }

    @Test
    void patch_whenTheFirstReturnsRegimeIsNotTheYears_expected400() {
        // Given
        String entries = ENTRIES.replace("[{\"op\": \"add\"", "[" + revisedFrom("NO_SUCH_REGIME") + ", {\"op\": \"add\"");

        // When / Then
        ResponseEntity<String> refused = enter(newDraft(), entries);
        assertThat(refused.getStatusCode()).as(refused.getBody()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(json(refused).get("detail").asString()).contains("offers no regime NO_SUCH_REGIME");
    }

    private static String revisedFrom(String firstRegime) {
        return "{\"op\": \"add\", \"path\": \"/filing/furnishedOn\", \"value\": \"2027-07-20\"}, {\"op\": \"add\", \"path\":"
                + " \"/filing/revisedReturn\", \"value\": {\"furnishedOn\": \"2028-01-10\", \"firstReturnRegime\": {\"value\": \""
                + firstRegime + "\"}}}";
    }

    private static String chosenFor2024(Integer withdrawnFor) {
        String withdrawn = withdrawnFor == null ? "" : ", \"withdrawnFor\": {\"startYear\": " + withdrawnFor + "}";
        return "{\"op\": \"add\", \"path\": \"/brought/regimeOptionsExercised/FIRST_SCHEDULE_RATES\", \"value\":"
                + " {\"chosenFor\": {\"startYear\": 2024}" + withdrawn + "}}";
    }

    private void assertBill(String rupees) {
        ResponseEntity<String> computed = compute();
        assertThat(computed.getStatusCode()).as(computed.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode bill = json(computed).at("/tax/bill/amountInRupees");
        assertThat(bill.decimalValue()).isEqualByComparingTo(new BigDecimal(rupees));
    }

    private void intraday(String side, double quantity, double price, double miscCharges) {
        Map<String, Object> body = trade("INFY", "DELIVERY", side, quantity, price, DAY);
        body.put("tradeNature", TradeNature.INTRADAY.name());
        body.put("miscCharges", miscCharges);
        ResponseEntity<String> recorded = tradeV2(body);
        assertThat(recorded.getStatusCode()).as(recorded.getBody()).isEqualTo(HttpStatus.OK);
    }

    private String profileId() {
        return taxpayerProfileRepository.findAll().getFirst().getId();
    }

    /** Computes a new draft holding the salary, on a profile that takes the account's own trades. */
    private ResponseEntity<String> compute() {
        return compute(draft(ENTRIES), "NEW_TAX_REGIME");
    }

    private ResponseEntity<String> compute(String draftId, String regime) {
        return call(HttpMethod.POST, "/api/v1/me/tax/drafts/" + draftId + "/compute", generateToken(EMAIL), Map.of("regime", regime));
    }

    private String draft(String entries) {
        String draftId = newDraft();
        ResponseEntity<String> entered = enter(draftId, entries);
        assertThat(entered.getStatusCode().is2xxSuccessful()).as(entered.getBody()).isTrue();
        return draftId;
    }

    private String newDraft() {
        send("/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT", "accountHolderId": "%s"}""".formatted(ownHolderId(EMAIL)));
        send("/profiles/" + profileId() + "/workspaces/2026/drafts", "{\"label\": \"Mine\"}");
        return filingDraftRepository.findAll().getFirst().getId();
    }

    private ResponseEntity<String> enter(String draftId, String entries) {
        HttpHeaders headers = jsonHeaders();
        headers.set(HttpHeaders.IF_MATCH, "\"rev-0\"");
        return exchange(URI.create(serverUrl + "/api/v1/me/tax/drafts/" + draftId), HttpMethod.PATCH, new HttpEntity<>(entries, headers),
                String.class);
    }

    /** Posts a JSON text as it stands; any refusal fails the test. */
    private void send(String path, String body) {
        exchangeSuccessfully(URI.create(serverUrl + "/api/v1/me/tax" + path), HttpMethod.POST, new HttpEntity<>(body, jsonHeaders()),
                String.class);
    }

    private HttpHeaders jsonHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(EMAIL));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }
}
