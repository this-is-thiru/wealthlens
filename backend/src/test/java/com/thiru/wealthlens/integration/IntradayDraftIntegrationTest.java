package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.dto.enums.TradeNature;
import com.thiru.wealthlens.taxplanning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.taxplanning.workspace.FilingDraftRepository;
import io.restassured.RestAssured;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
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
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;

/**
 * An intraday pair recorded through the trade route, priced on the shipped cards, reaches the year's tax bill (W-621, D-1556).
 * TY 2026-27, the new regime, a salary of 20,00,000 after the standard deduction, whose bill alone is 2,08,000. Figures by hand
 * in {@code docs/taxplanning-build/plans/W-621.md}.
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
        ResponseEntity<String> gains = get("/api/v1/me/tax/profiles/" + profileId() + "/capital-gains/2026");
        assertThat(gains.getStatusCode()).as(gains.getBody()).isEqualTo(HttpStatus.OK);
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
        send(HttpMethod.POST, "/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT", "accountHolderId": "%s"}""".formatted(ownHolderId(EMAIL)));
        send(HttpMethod.POST, "/profiles/" + profileId() + "/workspaces/2026/drafts", "{\"label\": \"Mine\"}");
        String draftId = filingDraftRepository.findAll().getFirst().getId();
        send(HttpMethod.PATCH, "/drafts/" + draftId, ENTRIES);
        return call(HttpMethod.POST, "/api/v1/me/tax/drafts/" + draftId + "/compute", generateToken(EMAIL),
                Map.of("regime", "NEW_TAX_REGIME"));
    }

    /** Sends a JSON text as it stands, naming the first revision; any refusal fails the test. */
    private void send(HttpMethod method, String path, String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(EMAIL));
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (method == HttpMethod.PATCH) {
            headers.set(HttpHeaders.IF_MATCH, "\"rev-0\"");
        }
        new RestTemplate(new JdkClientHttpRequestFactory()).exchange(URI.create("http://localhost:" + RestAssured.port
                + "/api/v1/me/tax" + path), method, new HttpEntity<>(body, headers), String.class);
    }
}
