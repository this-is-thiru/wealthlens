package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.taxplanning.profile.FamilyMemberRepository;
import com.thiru.wealthlens.taxplanning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.taxplanning.workspace.FilingDraft;
import com.thiru.wealthlens.taxplanning.workspace.FilingDraftRepository;
import io.restassured.RestAssured;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * A draft names a family member by the member's id (W-503, D-1282): a position in the family list re-points silently once a
 * member leaves it. A draft stored with positions reads them as the ids of the members at those positions, in the order the
 * members were added (W-501); a request naming a position, or an id not in the profile's family, is refused.
 */
class DraftFamilyLinksIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "family-links@example.com";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private TaxpayerProfileRepository taxpayerProfileRepository;

    @Autowired
    private FilingDraftRepository filingDraftRepository;

    @Autowired
    private FamilyMemberRepository familyMemberRepository;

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

    /** A profile with its spouse added first and a parent second, and its empty draft for TY 2026-27; the draft's id. */
    private String draftWithSpouseThenParent() {
        call(HttpMethod.POST, "/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT"}""", null);
        String profileId = taxpayerProfileRepository.findAll().getFirst().getId();
        call(HttpMethod.POST, "/profiles/" + profileId + "/family-members", """
                {"name": "Asha", "relationship": "SPOUSE", "dateOfBirth": "1987-02-01", "residentInIndia": true}""", null);
        call(HttpMethod.POST, "/profiles/" + profileId + "/family-members", """
                {"name": "Bala", "relationship": "PARENT", "dateOfBirth": "1950-03-01", "residentInIndia": true}""", null);
        call(HttpMethod.POST, "/profiles/" + profileId + "/workspaces/2026/drafts", "{\"label\": \"Mine\"}", null);
        return filingDraftRepository.findAll().getFirst().getId();
    }

    private String memberId(String name) {
        return familyMemberRepository.findAll().stream().filter(member -> name.equals(member.getName())).findFirst()
                .orElseThrow().getId();
    }

    private static String premiumFor(String member) {
        return """
                [{"op": "add", "path": "/entered/healthPayments/-", "value": {"kind": "INSURANCE_PREMIUM",
                  "coversAssessee": false, "familyMembers": [%s], "amount": {"amountInRupees": 30000}, "paidInCash": false,
                  "relevantTaxYears": 1}}]""".formatted(member);
    }

    private JsonNode coveredBy(String draftId) {
        ResponseEntity<String> read = call(HttpMethod.GET, "/drafts/" + draftId, null, null);
        assertThat(read.getStatusCode().value()).as(read.getBody()).isEqualTo(200);
        return JSON.readTree(read.getBody()).get("inputs").get("entered").get("healthPayments").get(0).get("familyMembers");
    }

    @Test
    void patch_whenAHealthPaymentNamesAMemberById_storesThatId() {
        // Given
        String draftId = draftWithSpouseThenParent();
        String parent = memberId("Bala");

        // When
        ResponseEntity<String> saved = call(HttpMethod.PATCH, "/drafts/" + draftId, premiumFor("\"" + parent + "\""), "\"rev-0\"");

        // Then
        assertThat(saved.getStatusCode().value()).as(saved.getBody()).isEqualTo(200);
        assertThat(coveredBy(draftId).get(0).asString()).isEqualTo(parent);
    }

    @Test
    void draft_whenStoredWithAPosition_readsItAsTheIdOfTheMemberAddedAtThatPosition() {
        // Given — a draft stored before W-503: position 1 is the second member added, the parent
        String draftId = draftWithSpouseThenParent();
        FilingDraft draft = filingDraftRepository.findById(draftId).orElseThrow();
        ObjectNode inputs = (ObjectNode) JSON.readTree(draft.getInputsJson());
        ((ObjectNode) inputs.get("entered")).set("healthPayments", JSON.readTree("""
                [{"kind": "INSURANCE_PREMIUM", "coversAssessee": false, "familyMembers": [1],
                  "amount": {"amountInRupees": 30000}, "paidInCash": false, "relevantTaxYears": 1}]"""));
        draft.setInputsJson(JSON.writeValueAsString(inputs));
        filingDraftRepository.save(draft);

        // When / Then
        assertThat(coveredBy(draftId).get(0).asString()).isEqualTo(memberId("Bala"));
    }

    @Test
    void patch_whenAMemberIsNamedByPosition_answers400SayingToSendTheId() {
        // Given
        String draftId = draftWithSpouseThenParent();

        // When
        ResponseEntity<String> refused = call(HttpMethod.PATCH, "/drafts/" + draftId, premiumFor("1"), "\"rev-0\"");

        // Then
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains("/entered/healthPayments/0/familyMembers/0").contains("by position")
                .contains("family-members");
    }

    @Test
    void patch_whenTheIdIsNotInTheProfilesFamily_answers400NamingIt() {
        // Given
        String draftId = draftWithSpouseThenParent();

        // When
        ResponseEntity<String> refused = call(HttpMethod.PATCH, "/drafts/" + draftId, premiumFor("\"no-such-member\""),
                "\"rev-0\"");

        // Then
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains("no-such-member").contains("not in the profile's family");
    }
}
