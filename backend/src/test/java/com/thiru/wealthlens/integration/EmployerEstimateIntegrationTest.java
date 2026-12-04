package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.taxplanning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.taxplanning.workspace.FilingDraftRepository;
import io.restassured.RestAssured;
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
            [{"op": "add", "path": "/entered/employments/-", "value": {
              "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 2400000}}],
              "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
              "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}},
             {"op": "add", "path": "/employerYears", "value": [{"employment": 0,
              "changes": [{"knownOn": "2026-11-01", "code": {"value": "BASIC"},
                           "annualAmountBefore": {"amountInRupees": 1800000}}]}]}]""";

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
        ResponseEntity<String> estimate = call("/drafts/" + draftId + "/employer-estimate?employment=0&asOf=2026-10-31");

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
        ResponseEntity<String> estimate = call("/drafts/" + draftId + "/employer-estimate?employment=0&asOf=2026-11-01");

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
        ResponseEntity<String> estimate = call("/drafts/" + draftId + "/employer-estimate?employment=0");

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
        ResponseEntity<String> refused = call("/drafts/" + draftId + "/employer-estimate?employment=0&asOf=2027-04-01");

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(JSON.readTree(refused.getBody()).at("/detail").asString())
                .isEqualTo("asOf must fall in the draft's tax year, 2026-04-01 to 2027-03-31");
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
        exchange(HttpMethod.POST, "/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT", "holdsPortfolio": false}""", null);
        String profileId = taxpayerProfileRepository.findAll().getFirst().getId();
        exchange(HttpMethod.POST, "/profiles/" + profileId + "/workspaces/2026/drafts", "{\"label\": \"Mine\"}", null);
        String draftId = filingDraftRepository.findAll().getFirst().getId();
        ResponseEntity<String> saved = exchange(HttpMethod.PATCH, "/drafts/" + draftId, RAISED, "\"rev-0\"");
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        return draftId;
    }
}
