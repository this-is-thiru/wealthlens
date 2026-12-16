package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.taxplanning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.taxplanning.workspace.FilingDraftRepository;
import io.restassured.RestAssured;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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
 * The employer's year entered in a draft over HTTP (W-454a, D-1221): a PATCH stores it, the draft reads it back, and a
 * payslip that does not fit the draft is refused naming where. An employment is named by the id the draft gave it
 * (W-504b), so removing one moves nothing and a link it still names is refused by id.
 */
class EmployerYearDraftIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "payroll@example.com";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String EMPLOYMENT = """
            [{"op": "add", "path": "/entered/employments/-", "value": {"id": "e1",
              "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 700000}}],
              "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
              "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}}]""";
    private static final String SECOND_EMPLOYMENT = """
            [{"op": "add", "path": "/entered/employments/-", "value": {"id": "e2",
              "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 800000}}],
              "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
              "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}}]""";
    private static final String EMPLOYER_YEAR = """
            [{"op": "add", "path": "/employerYears", "value": [{"employmentId": "e1", "joinedOn": "2026-09-01",
              "payslips": [{"paidOn": "2026-09-30", "taxDeducted": {"amountInRupees": 18000}},
                           {"paidOn": "2026-10-31", "taxDeducted": {"amountInRupees": 18000}}%s],
              "changes": [{"knownOn": "2026-11-01", "code": {"value": "BASIC"},
                           "annualAmountBefore": {"amountInRupees": 600000}}]}]}]""";

    private static final String GIFT = """
            [{"op": "add", "path": "/entered/gifts/-", "value": {"employmentId": "%s", "amount": {"amountInRupees": 9000}}}]""";
    private static final String REMOVE_FIRST_EMPLOYMENT = """
            [{"op": "remove", "path": "/entered/employments/0"}]""";

    @Autowired
    private TaxpayerProfileRepository taxpayerProfileRepository;

    @Autowired
    private FilingDraftRepository filingDraftRepository;

    @Test
    void patch_whenAnEmployersYearIsEntered_readsItBack() {
        // Given
        String draftId = draftWithAnEmployment();

        // When
        ResponseEntity<String> saved = call(HttpMethod.PATCH, "/drafts/" + draftId, EMPLOYER_YEAR.formatted(""), "\"rev-1\"");

        // Then
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode year = JSON.readTree(call(HttpMethod.GET, "/drafts/" + draftId, null, null).getBody())
                .at("/inputs/employerYears/0");
        assertThat(year.at("/employmentId").asString()).isEqualTo("e1");
        assertThat(year.at("/joinedOn").asString()).isEqualTo("2026-09-01");
        assertThat(year.at("/payslips/1/paidOn").asString()).isEqualTo("2026-10-31");
        assertThat(year.at("/payslips/1/taxDeducted/amountInRupees").decimalValue()).isEqualByComparingTo("18000");
        assertThat(year.at("/changes/0/annualAmountBefore/amountInRupees").decimalValue()).isEqualByComparingTo("600000");
    }

    @Test
    void patch_whenEmploymentsAreAddedWithoutIdsAndAGiftLinksOne_latestRevisionEqualsTheDraft() {
        // Given — an employment added with no id, then a gift linked to the id the draft gave it (W-578)
        String draftId = blankDraft();
        String withoutId = EMPLOYMENT.replace("\"id\": \"e1\", ", "");
        ResponseEntity<String> first = call(HttpMethod.PATCH, "/drafts/" + draftId, withoutId, "\"rev-0\"");
        assertThat(first.getStatusCode()).as(first.getBody()).isEqualTo(HttpStatus.OK);
        String employmentId = JSON.readTree(call(HttpMethod.GET, "/drafts/" + draftId, null, null).getBody())
                .at("/inputs/entered/employments/0/id").asString();
        assertThat(employmentId).isNotBlank();

        // When
        ResponseEntity<String> second = call(HttpMethod.PATCH, "/drafts/" + draftId, GIFT.formatted(employmentId), "\"rev-1\"");

        // Then — the latest revision reads as the draft
        assertThat(second.getStatusCode()).as(second.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode inputs = JSON.readTree(call(HttpMethod.GET, "/drafts/" + draftId, null, null).getBody()).at("/inputs");
        assertThat(JSON.readTree(call(HttpMethod.GET, "/drafts/" + draftId + "/revisions/2", null, null).getBody()))
                .isEqualTo(inputs);
    }

    @Test
    void patch_whenTwoPayslipsFallInOneMonth_answers400NamingThePayslip() {
        // Given
        String draftId = draftWithAnEmployment();
        String third = ", {\"paidOn\": \"2026-10-15\", \"taxDeducted\": {\"amountInRupees\": 18000}}";

        // When
        ResponseEntity<String> refused = call(HttpMethod.PATCH, "/drafts/" + draftId, EMPLOYER_YEAR.formatted(third),
                "\"rev-1\"");

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(JSON.readTree(refused.getBody()).at("/detail").asString())
                .startsWith("/employerYears/0/payslips/2 must fall in a later month than /employerYears/0/payslips/1");
    }

    @Test
    void patch_whenNoEmploymentIsEntered_answers400NamingTheId() {
        // Given
        String draftId = blankDraft();

        // When
        ResponseEntity<String> refused = call(HttpMethod.PATCH, "/drafts/" + draftId, EMPLOYER_YEAR.formatted(""),
                "\"rev-0\"");

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(JSON.readTree(refused.getBody()).at("/detail").asString())
                .isEqualTo("/employerYears/0/employmentId e1 is not one of /entered/employments");
    }

    @Test
    void read_whenADraftHasNoEmployerYear_answersNone() {
        // Given
        String draftId = blankDraft();

        // When
        JsonNode draft = JSON.readTree(call(HttpMethod.GET, "/drafts/" + draftId, null, null).getBody());

        // Then
        assertThat(draft.at("/inputs/employerYears").isEmpty()).isTrue();
    }

    @Test
    void patch_whenAnEarlierEmploymentIsRemoved_keepsTheLaterEmploymentsYearAndGiftOnIt() {
        // Given — employments A (e1) and B (e2); B's year and a ₹9,000 gift from B
        String draftId = draftWithAnEmployment();
        call(HttpMethod.PATCH, "/drafts/" + draftId, SECOND_EMPLOYMENT, "\"rev-1\"");
        call(HttpMethod.PATCH, "/drafts/" + draftId, EMPLOYER_YEAR.formatted("").replace("\"employmentId\": \"e1\"",
                "\"employmentId\": \"e2\""), "\"rev-2\"");
        call(HttpMethod.PATCH, "/drafts/" + draftId, GIFT.formatted("e2"), "\"rev-3\"");

        // When — A is removed
        ResponseEntity<String> removed = call(HttpMethod.PATCH, "/drafts/" + draftId, REMOVE_FIRST_EMPLOYMENT, "\"rev-4\"");

        // Then — B's year and gift still name B by its id, as read and as replayed
        assertThat(removed.getStatusCode()).as(removed.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode inputs = JSON.readTree(call(HttpMethod.GET, "/drafts/" + draftId, null, null).getBody()).at("/inputs");
        assertThat(inputs.at("/employerYears/0/employmentId").asString()).isEqualTo("e2");
        assertThat(inputs.at("/entered/gifts/0/employmentId").asString()).isEqualTo("e2");
        assertThat(JSON.readTree(call(HttpMethod.GET, "/drafts/" + draftId + "/revisions/5", null, null).getBody()))
                .isEqualTo(inputs);
    }

    @Test
    void patch_whenARemovedEmploymentIsStillNamed_answers400NamingTheLink() {
        // Given — employments A (e1) and B (e2); a gift from A
        String draftId = draftWithAnEmployment();
        call(HttpMethod.PATCH, "/drafts/" + draftId, SECOND_EMPLOYMENT, "\"rev-1\"");
        call(HttpMethod.PATCH, "/drafts/" + draftId, GIFT.formatted("e1"), "\"rev-2\"");

        // When
        ResponseEntity<String> refused = call(HttpMethod.PATCH, "/drafts/" + draftId, REMOVE_FIRST_EMPLOYMENT, "\"rev-3\"");

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(JSON.readTree(refused.getBody()).at("/detail").asString())
                .isEqualTo("/entered/gifts/0/employmentId e1 is not one of /entered/employments");
    }

    private ResponseEntity<String> call(HttpMethod method, String path, String body, String ifMatch) {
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

    /** A profile and its empty draft for TY 2026-27; the draft's id. */
    private String blankDraft() {
        call(HttpMethod.POST, "/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT"}""", null);
        String profileId = taxpayerProfileRepository.findAll().getFirst().getId();
        call(HttpMethod.POST, "/profiles/" + profileId + "/workspaces/2026/drafts", "{\"label\": \"Mine\"}", null);
        return filingDraftRepository.findAll().getFirst().getId();
    }

    private String draftWithAnEmployment() {
        String draftId = blankDraft();
        ResponseEntity<String> saved = call(HttpMethod.PATCH, "/drafts/" + draftId, EMPLOYMENT, "\"rev-0\"");
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        return draftId;
    }
}
