package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.taxplanning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.taxplanning.workspace.FilingDraftRepository;
import io.restassured.RestAssured;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;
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
 * The employer's cut-off for the evidence of claims over HTTP, by the shipped pipeline (W-454d): after it, a Chapter VIII
 * claim counts only as far as it is evidenced (2025 s.392(5)(b), Rules 2026 r.205(2) Table Sl. 4), and the projection
 * says what the unproved part costs. TY 2026-27, the employer deducting under the old regime (`FIRST_SCHEDULE_RATES`), a
 * resident under sixty: slabs 2.5 L / 5 L / 10 L at 5, 20, 30 % (RATE-SLAB-FIRST-SCHEDULE), standard deduction 50,000
 * (SAL-STANDARD-DEDUCTION-ANY-OTHER-CASE), Schedule XV ceiling 1,50,000 (DED-SCHEDULE-XV), cess 4 %.
 */
class ProofsDueIntegrationTest extends AbstractIntegrationTest {

    /** The clock the estimate falls back to; every run here is dated, so it is never read. */
    @TestConfiguration
    static class FixedDay {

        @Bean
        @Primary
        Clock fixedDay() {
            return Clock.fixed(Instant.parse("2026-12-04T06:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    private static final String OWNER = "proofs@example.com";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private TaxpayerProfileRepository taxpayerProfileRepository;

    @Autowired
    private FilingDraftRepository filingDraftRepository;

    @Test
    void tdsProjection_whenPartOfAClaimIsUnprovedByTheCutOff_raisesTheRunsAfterIt() {
        // Given — BASIC 12,00,000, tuition 1,50,000 declared and 50,000 evidenced, proofs due by 31-1-2027. As declared:
        // 12,00,000 − 50,000 − 1,50,000 = 10,00,000: 12,500 + 1,00,000 = 1,12,500, cess 4,500 → 1,17,000; ÷ 12 = 9,750 a
        // run, Apr – Jan deducting 97,500. Cut to the evidence: 11,00,000: 12,500 + 1,00,000 + 30,000 = 1,42,500, cess
        // 5,700 → 1,48,200; Feb and Mar (1,48,200 − 97,500) ÷ 2 = 25,350. Unproved: 1,50,000 − 50,000 = 1,00,000
        String draftId = draftWith(facts(Optional.of("2027-01-31")), evidence("50000"));

        // When
        JsonNode body = projectionOk(draftId);

        // Then
        JsonNode runs = body.at("/runs");
        for (int run = 0; run < 10; run++) {
            assertThat(runs.get(run).at("/deduction/amountInRupees").decimalValue()).isEqualByComparingTo("9750");
        }
        assertThat(runs.get(10).at("/deductibleForYear/amountInRupees").decimalValue()).isEqualByComparingTo("148200");
        assertThat(runs.get(10).at("/deduction/amountInRupees").decimalValue()).isEqualByComparingTo("25350");
        assertThat(runs.get(11).at("/deduction/amountInRupees").decimalValue()).isEqualByComparingTo("25350");
        assertThat(body.at("/proofsDueBy").asString()).isEqualTo("2027-01-31");
        assertThat(body.at("/unproved/amount/amountInRupees").decimalValue()).isEqualByComparingTo("100000");
        JsonNode rises = body.at("/unproved/runs");
        assertThat(rises.size()).isEqualTo(2);
        assertThat(rises.get(0).at("/month").asString()).isEqualTo("2027-02");
        assertThat(rises.get(0).at("/ifProved/amountInRupees").decimalValue()).isEqualByComparingTo("9750");
        assertThat(rises.get(0).at("/ifNotProved/amountInRupees").decimalValue()).isEqualByComparingTo("25350");
    }

    @Test
    void tdsProjection_whenTheWholeClaimIsEvidenced_keepsTheRunsAndSaysNothingIsUnproved() {
        // Given — the same, 1,50,000 evidenced: 9,750 every run
        String draftId = draftWith(facts(Optional.of("2027-01-31")), evidence("150000"));

        // When
        JsonNode body = projectionOk(draftId);

        // Then
        body.at("/runs").forEach(run -> assertThat(run.at("/deduction/amountInRupees").decimalValue())
                .isEqualByComparingTo("9750"));
        assertThat(body.at("/unproved").isNull() || body.at("/unproved").isMissingNode()).isTrue();
    }

    @Test
    void tdsProjection_whenNoCutOffIsEntered_takesTheClaimAsDeclaredAllYear() {
        // Given — the same, 50,000 evidenced, no cut-off: the declaration stands, 9,750 every run
        String draftId = draftWith(facts(Optional.empty()), evidence("50000"));

        // When
        JsonNode body = projectionOk(draftId);

        // Then
        body.at("/runs").forEach(run -> assertThat(run.at("/deduction/amountInRupees").decimalValue())
                .isEqualByComparingTo("9750"));
        assertThat(body.at("/unproved").isNull() || body.at("/unproved").isMissingNode()).isTrue();
    }

    @Test
    void draftPatch_whenTheCutOffIsAfterTheTaxYear_answers400() {
        // Given
        String draftId = draftWith(facts(Optional.empty()), "");

        // When
        ResponseEntity<String> refused = exchange(HttpMethod.PATCH, "/drafts/" + draftId, "[{\"op\": \"add\", \"path\":"
                + " \"/employerYears/0/proofsDueBy\", \"value\": \"2027-04-15\"}]", "\"rev-1\"");

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(JSON.readTree(refused.getBody()).at("/detail").asString()).contains("/employerYears/0/proofsDueBy");
    }

    /** BASIC 12,00,000, tuition 1,50,000, and the employer deducting under the old regime with {@code proofsDueBy}. */
    private static String facts(Optional<String> proofsDueBy) {
        String cutOff = proofsDueBy.map(day -> ", \"proofsDueBy\": \"" + day + "\"").orElse("");
        return "{\"op\": \"add\", \"path\": \"/entered/employments/-\", \"value\": {\"components\": [{\"code\":"
                + " {\"value\": \"BASIC\"}, \"annualAmount\": " + money("1200000") + "}], \"termsIncludeDearnessAllowance\":"
                + " false, \"employerKind\": \"OTHER\", \"dearnessAllowanceCountsForRetirement\": false,"
                + " \"companyEmployer\": null}}, {\"op\": \"add\", \"path\": \"/entered/qualifyingPayments/-\", \"value\":"
                + " {\"code\": {\"value\": \"TUITION_FEES\"}, \"amount\": " + money("150000") + "}}, {\"op\": \"add\","
                + " \"path\": \"/employerYears\", \"value\": [{\"employment\": 0, \"employerRegime\": {\"value\":"
                + " \"FIRST_SCHEDULE_RATES\"}" + cutOff + "}]}";
    }

    private static String evidence(String tuition) {
        return "{\"op\": \"add\", \"path\": \"/evidence\", \"value\": {\"qualifyingPayments\": {\"TUITION_FEES\": "
                + money(tuition) + "}}}";
    }

    private static String money(String rupees) {
        return "{\"amountInRupees\": " + rupees + "}";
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

    private JsonNode projectionOk(String draftId) {
        ResponseEntity<String> projection = call("/drafts/" + draftId + "/tds-projection?employment=0");
        assertThat(projection.getStatusCode()).as(projection.getBody()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(projection.getBody());
    }

    private String estimateOn(String draftId, String day) {
        ResponseEntity<String> estimate = call("/drafts/" + draftId + "/employer-estimate?employment=0&asOf=" + day);
        assertThat(estimate.getStatusCode()).as(estimate.getBody()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(estimate.getBody()).at("/deductibleForYear/amountInRupees").decimalValue().toPlainString();
    }

    /** A TY 2026-27 draft for a profile born 1-6-1985, with {@code facts} then {@code more} patched in. */
    private String draftWith(String facts, String more) {
        String draftId = draftWith("[" + facts + "]");
        if (!more.isEmpty()) {
            ResponseEntity<String> saved = exchange(HttpMethod.PATCH, "/drafts/" + draftId, "[" + more + "]", "\"rev-1\"");
            assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        }
        return draftId;
    }

    private String draftWith(String patch) {
        exchange(HttpMethod.POST, "/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT", "holdsPortfolio": false}""", null);
        String profileId = taxpayerProfileRepository.findAll().getFirst().getId();
        exchange(HttpMethod.POST, "/profiles/" + profileId + "/workspaces/2026/drafts", "{\"label\": \"Mine\"}", null);
        String draftId = filingDraftRepository.findAll().getFirst().getId();
        ResponseEntity<String> saved = exchange(HttpMethod.PATCH, "/drafts/" + draftId, patch, "\"rev-0\"");
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        return draftId;
    }
}
