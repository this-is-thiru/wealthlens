package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.tax.planning.compute.DraftComputationRepository;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraftRepository;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The elections compared on a draft over HTTP (W-394, D-1147): the regime, the houses and the set-off order priced together,
 * as advice — the draft is not changed and nothing is stored. The figures are {@code ElectionComparisonPipelineTest}'s.
 */
class ElectionComparisonIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "elector@example.com";

    @Autowired
    private TaxpayerProfileRepository taxpayerProfileRepository;

    @Autowired
    private FilingDraftRepository filingDraftRepository;

    @Autowired
    private DraftComputationRepository draftComputationRepository;

    private ResponseEntity<String> call(HttpMethod method, String caller, String path, String body, String ifMatch) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(caller));
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (ifMatch != null) {
            headers.set(HttpHeaders.IF_MATCH, ifMatch);
        }
        return exchange(URI.create(serverUrl + "/api/v1/me/tax" + path), method,
                new HttpEntity<>(body, headers), String.class);
    }

    /** A TY 2026-27 draft of a resident aged forty-one, stating its due date and nothing else. */
    private String draft() {
        call(HttpMethod.POST, OWNER, "/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT"}""", null);
        String profileId = taxpayerProfileRepository.findAll().getFirst().getId();
        call(HttpMethod.POST, OWNER, "/profiles/" + profileId + "/workspaces/2026/drafts", "{\"label\": \"Elections\"}", null);
        String draftId = filingDraftRepository.findAll().getFirst().getId();
        ResponseEntity<String> dated = call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId,
                "[{\"op\": \"replace\", \"path\": \"/filing/dueDate\", \"value\": \"2027-07-31\"}]", "\"rev-0\"");
        assertThat(dated.getStatusCode()).as(dated.getBody()).isEqualTo(HttpStatus.OK);
        return draftId;
    }

    @Test
    void compareElections_whenAsked_pricesTheThreeElectionsAndChangesNothing() {
        // Given
        String draftId = draft();
        int revision = filingDraftRepository.findAll().getFirst().getCurrentRevision();

        // When
        ResponseEntity<String> compared = call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/compare-elections", null, null);

        // Then — the regime, the houses, the set-off order; advice, so the draft and its computations are untouched
        assertThat(compared.getStatusCode()).as(compared.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode elections = JsonMapper.builder().build().readTree(compared.getBody()).get("elections");
        assertThat(elections.findValuesAsString("election")).containsExactly("REGIME", "HOUSES", "SET_OFF_ORDER");
        assertThat(elections.get(0).get("priced").size()).isEqualTo(2);
        assertThat(filingDraftRepository.findAll().getFirst().getCurrentRevision()).isEqualTo(revision);
        assertThat(draftComputationRepository.findAll()).isEmpty();
    }

    @Test
    void compareElections_whenHousesAreNamed_answersEachChoicesHousesByIdAndName() {
        // Given — two houses not let, one of them named; each may be an own residence
        String draftId = draft();
        String house = "{\"op\": \"add\", \"path\": \"/entered/houseProperties/-\", \"value\": {\"id\": \"%s\", %s\"occupancy\": \"OWN_RESIDENCE\","
                + " \"expectedLettingValue\": {\"amountInRupees\": 300000}, \"rentReceivable\": {\"amountInRupees\": 0},"
                + " \"unrealisedRent\": {\"amountInRupees\": 0}, \"vacantPartOfYear\": false, \"localTaxesPaid\": {\"amountInRupees\": 0},"
                + " \"ownershipShare\": {\"fraction\": 1}, \"arrearsReceived\": {\"amountInRupees\": 0},"
                + " \"acquiredOrConstructedOn\": null, \"loans\": []}}";
        ResponseEntity<String> entered = call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId, "["
                + house.formatted("h1", "\"name\": \"Pune flat\", ") + ", " + house.formatted("h2", "") + "]", "\"rev-1\"");
        assertThat(entered.getStatusCode()).as(entered.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(entered.getBody()).contains("Pune flat");

        // When
        ResponseEntity<String> compared = call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/compare-elections", null, null);

        // Then — as entered comes first: both houses, the second without a name
        assertThat(compared.getStatusCode()).as(compared.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode both = JsonMapper.builder().build().readTree(compared.getBody()).at("/elections/1/priced/0/ownResidences");
        assertThat(both.findValuesAsString("id")).containsExactly("h1", "h2");
        assertThat(both.at("/0/name").asString()).isEqualTo("Pune flat");
        assertThat(both.at("/1/name").isNull()).isTrue();
    }

    @Test
    void compareElections_whenAnotherAccountAsks_expected400() {
        // Given
        String draftId = draft();

        // When / Then — the draft is not that account's
        assertThat(call(HttpMethod.POST, "stranger@example.com", "/drafts/" + draftId + "/compare-elections", null, null)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
