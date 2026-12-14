package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.taxplanning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.taxplanning.workspace.FilingDraftRepository;
import io.restassured.RestAssured;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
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
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * One employer's estimate of the year over HTTP, by the shipped pipeline (W-454b1, D-1223): a raise the employer did not
 * yet know is reckoned at the earlier figure. TY 2026-27, the new regime (the year's default), a resident under sixty.
 */
class EmployerEstimateIntegrationTest extends AbstractIntegrationTest {

    /** The day an estimate is made on when none is asked for: 4-12-2026. */
    @TestConfiguration
    static class FixedDay {

        @Bean
        @Primary
        Clock fixedDay() {
            return Clock.fixed(Instant.parse("2026-12-04T06:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    private static final String OWNER = "estimate@example.com";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String RAISED = """
            [{"op": "add", "path": "/entered/employments/-", "value": {"id": "e1",
              "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 2400000}}],
              "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
              "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}},
             {"op": "add", "path": "/employerYears", "value": [{"employmentId": "e1",
              "changes": [{"knownOn": "2026-11-01", "code": {"value": "BASIC"},
                           "annualAmountBefore": {"amountInRupees": 1800000}}]}]}]""";

    /** BASIC 24,00,000 known all year, and the employer's year with nothing yet told. */
    private static final String STEADY = """
            [{"op": "add", "path": "/entered/employments/-", "value": {"id": "e1",
              "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 2400000}}],
              "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
              "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}},
             {"op": "add", "path": "/employerYears", "value": [{"employmentId": "e1"}]}]""";

    @Autowired
    private TaxpayerProfileRepository taxpayerProfileRepository;

    @Autowired
    private FilingDraftRepository filingDraftRepository;

    @Test
    void employerEstimate_whenTheRaiseIsNotYetKnown_taxesTheEarlierFigure() {
        // Given — 18,00,000 − 75,000 = 17,25,000; 4,00,000 at 5 %, 10 %, 15 % = 20,000 + 40,000 + 60,000, and 1,25,000 at
        // 20 % = 25,000: 1,45,000; no rebate above 12,00,000; cess 4 % = 5,800 → 1,50,800
        String draftId = raisedDraft();

        // When
        ResponseEntity<String> estimate = call("/drafts/" + draftId + "/employer-estimate?employmentId=e1&asOf=2026-10-31");

        // Then
        assertThat(estimate.getStatusCode()).as(estimate.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode body = JSON.readTree(estimate.getBody());
        assertThat(body.at("/salaryAsKnown/amountInRupees").decimalValue()).isEqualByComparingTo("1800000");
        assertThat(body.at("/taxForYear/amountInRupees").decimalValue()).isEqualByComparingTo("150800");
        assertThat(body.at("/regime").asString()).isEqualTo("NEW_TAX_REGIME");
        assertThat(body.at("/changesKnown").isEmpty()).isTrue();
    }

    @Test
    void employerEstimate_whenTheRaiseIsKnown_taxesTheEnteredFigure() {
        // Given — 24,00,000 − 75,000 = 23,25,000; 20,000 + 40,000 + 60,000 + 4,00,000 at 20 % (80,000) + 3,25,000 at 25 %
        // (81,250) = 2,81,250; cess 11,250 → 2,92,500
        String draftId = raisedDraft();

        // When
        ResponseEntity<String> estimate = call("/drafts/" + draftId + "/employer-estimate?employmentId=e1&asOf=2026-11-01");

        // Then
        assertThat(estimate.getStatusCode()).as(estimate.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode body = JSON.readTree(estimate.getBody());
        assertThat(body.at("/taxForYear/amountInRupees").decimalValue()).isEqualByComparingTo("292500");
        assertThat(body.at("/changesKnown/0/knownOn").asString()).isEqualTo("2026-11-01");
    }

    @Test
    void employerEstimate_whenNoDayIsAsked_estimatesOnToday() {
        // Given — 4-12-2026, after the raise became known
        String draftId = raisedDraft();

        // When
        ResponseEntity<String> estimate = call("/drafts/" + draftId + "/employer-estimate?employmentId=e1");

        // Then
        JsonNode body = JSON.readTree(estimate.getBody());
        assertThat(body.at("/asOf").asString()).isEqualTo("2026-12-04");
        assertThat(body.at("/taxForYear/amountInRupees").decimalValue()).isEqualByComparingTo("292500");
    }

    @Test
    void employerEstimate_whenTheDayIsAfterTheTaxYear_answers400() {
        // Given
        String draftId = raisedDraft();

        // When
        ResponseEntity<String> refused = call("/drafts/" + draftId + "/employer-estimate?employmentId=e1&asOf=2027-04-01");

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(JSON.readTree(refused.getBody()).at("/detail").asString())
                .isEqualTo("asOf must fall in the draft's tax year, 2026-04-01 to 2027-03-31");
    }

    @Test
    void employerEstimate_whenOtherIncomeAndTaxDeductedAreTold_raisesByTheIncomeLessTheCredit() {
        // Given — told on 1-8-2026: deposit interest 1,00,000 and 10,000 deducted. 24,25,000 taxable: 20,000 + 40,000 +
        // 60,000 + 80,000 + 1,00,000 + 25,000 at 30 % (7,500) = 3,07,500, cess 12,300 → 3,19,800, less 10,000 = 3,09,800.
        // The floor counts only the credit: 2,92,500 − 10,000 = 2,82,500
        String draftId = toldDraft(INTEREST + ", " + particulars("[\"OTHER_HEAD_INCOME\", \"TAX_DEDUCTED\"]", "10000"));

        // When
        JsonNode body = estimateOk(draftId, "2026-11-01");

        // Then
        assertThat(body.at("/taxForYear/amountInRupees").decimalValue()).isEqualByComparingTo("292500");
        assertThat(body.at("/deductibleBeforeFloor/amountInRupees").decimalValue()).isEqualByComparingTo("309800");
        assertThat(body.at("/lowestDeductible/amountInRupees").decimalValue()).isEqualByComparingTo("282500");
        assertThat(body.at("/deductibleForYear/amountInRupees").decimalValue()).isEqualByComparingTo("309800");
        assertThat(body.at("/particulars/furnishedOn").asString()).isEqualTo("2026-08-01");
    }

    @Test
    void employerEstimate_whenTheDayIsBeforeAnythingWasTold_answersTheOwnSalaryAlone() {
        // Given — the same draft, estimated on 31-7-2026
        String draftId = toldDraft(INTEREST + ", " + particulars("[\"OTHER_HEAD_INCOME\", \"TAX_DEDUCTED\"]", "10000"));

        // When
        JsonNode body = estimateOk(draftId, "2026-07-31");

        // Then
        assertThat(body.at("/particulars").isNull() || body.at("/particulars").isMissingNode()).isTrue();
        assertThat(body.at("/deductibleForYear/amountInRupees").decimalValue()).isEqualByComparingTo("292500");
    }

    @Test
    void employerEstimate_whenTheArrearsReliefIsTold_holdsTheFloorInTy2026_27() {
        // Given — an arrears share of 1,00,000 for TY 2024-25 and the relief told; s.392(4)(b) does not let the relief lower
        // the deduction, so the floor is the own salary's 2,92,500
        String share = "{\"op\": \"add\", \"path\": \"/entered/additionalSalaryShares/-\", \"value\": {\"relatesTo\":"
                + " {\"startYear\": 2024}, \"amount\": " + money("100000") + ", \"taxOnTotalIncome\": " + money("0")
                + ", \"taxOnEnhancedTotalIncome\": " + money("0") + "}}";
        String draftId = toldDraft(share + ", " + particulars("[\"SALARY_ARREARS_RELIEF\"]", "0"));

        // When
        JsonNode body = estimateOk(draftId, "2026-11-01");

        // Then
        assertThat(body.at("/deductibleBeforeFloor/amountInRupees").decimalValue()).isLessThan(new BigDecimal("292500"));
        assertThat(body.at("/lowestDeductible/amountInRupees").decimalValue()).isEqualByComparingTo("292500");
        assertThat(body.at("/deductibleForYear/amountInRupees").decimalValue()).isEqualByComparingTo("292500");
    }

    private static final String INTEREST = "{\"op\": \"add\", \"path\": \"/entered/otherSourceItems/-\", \"value\":"
            + " {\"kind\": \"DEPOSIT_INTEREST\", \"received\": " + money("100000") + ", \"bankerCommission\": " + money("0")
            + ", \"interestExpense\": " + money("0") + ", \"otherExpenditure\": " + money("0")
            + ", \"payableOutsideIndiaUntaxed\": false}}";

    private static String particulars(String kinds, String taxDeducted) {
        return "{\"op\": \"add\", \"path\": \"/employerYears/0/particulars\", \"value\": [{\"furnishedOn\": \"2026-08-01\","
                + " \"kinds\": " + kinds + ", \"taxDeducted\": " + money(taxDeducted) + ", \"taxCollected\": " + money("0")
                + "}]}";
    }

    private static String money(String rupees) {
        return "{\"amountInRupees\": " + rupees + "}";
    }

    private JsonNode estimateOk(String draftId, String asOf) {
        ResponseEntity<String> estimate = call("/drafts/" + draftId + "/employer-estimate?employmentId=e1&asOf=" + asOf);
        assertThat(estimate.getStatusCode()).as(estimate.getBody()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(estimate.getBody());
    }

    /** A TY 2026-27 draft with BASIC 24,00,000 known all year, then {@code ops} applied at rev-1. */
    private String toldDraft(String ops) {
        String draftId = draftWith(STEADY);
        ResponseEntity<String> saved = exchange(HttpMethod.PATCH, "/drafts/" + draftId, "[" + ops + "]", "\"rev-1\"");
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        return draftId;
    }

    private ResponseEntity<String> call(String path) {
        return exchange(HttpMethod.GET, path, null, null);
    }

    private ResponseEntity<String> exchange(HttpMethod method, String path, String body, String ifMatch) {
        RestTemplate client = new RestTemplate(new JdkClientHttpRequestFactory());
        client.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(OWNER));
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (ifMatch != null) {
            headers.set(HttpHeaders.IF_MATCH, ifMatch);
        }
        return client.exchange(URI.create("http://localhost:" + RestAssured.port + "/api/v1/me/tax" + path), method,
                new HttpEntity<>(body, headers), String.class);
    }

    /** A profile born 1-6-1985, its TY 2026-27 draft with BASIC 24,00,000 reckoned at 18,00,000 until 1-11-2026. */
    private String raisedDraft() {
        return draftWith(RAISED);
    }

    private String draftWith(String patch) {
        exchange(HttpMethod.POST, "/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT"}""", null);
        String profileId = taxpayerProfileRepository.findAll().getFirst().getId();
        exchange(HttpMethod.POST, "/profiles/" + profileId + "/workspaces/2026/drafts", "{\"label\": \"Mine\"}", null);
        String draftId = filingDraftRepository.findAll().getFirst().getId();
        ResponseEntity<String> saved = exchange(HttpMethod.PATCH, "/drafts/" + draftId, patch, "\"rev-0\"");
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        return draftId;
    }
}
