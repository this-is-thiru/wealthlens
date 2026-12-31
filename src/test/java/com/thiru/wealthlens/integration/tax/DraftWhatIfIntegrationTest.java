package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.tax.planning.compute.DraftComputationRepository;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.tax.planning.workspace.DraftRevisionRepository;
import com.thiru.wealthlens.tax.planning.workspace.DraftStatus;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraft;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraftRepository;
import com.thiru.wealthlens.tax.planning.workspace.OnboardingStep;
import java.math.BigDecimal;
import java.net.URI;
import java.util.Arrays;
import java.util.stream.Collectors;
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
 * A change tried on a draft over HTTP (W-939, D-1901): the tax before and after, and nothing saved. Worked by hand for TY 2026-27 on pay
 * of 24,00,000 and rent of 9,60,000 in Mumbai. New regime: less 75,000, total income 23,25,000; 20,000 + 40,000 + 60,000 + 80,000 on the
 * first 20,00,000 and 25 % of 3,25,000 make 2,81,250; with 4 % cess 2,92,500.
 */
class DraftWhatIfIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "trier@example.com";
    private static final String RAISE = """
            [{"op": "replace", "path": "/entered/employments/0/components/1/annualAmount", "value": {"amountInRupees": 900000}}]""";

    @Autowired
    private TaxpayerProfileRepository taxpayerProfileRepository;

    @Autowired
    private FilingDraftRepository filingDraftRepository;

    @Autowired
    private DraftRevisionRepository draftRevisionRepository;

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

    private ResponseEntity<String> whatIf(String caller, String draftId, String patch) {
        return call(HttpMethod.POST, caller, "/drafts/" + draftId + "/what-if", patch, "\"rev-1\"");
    }

    private String rentingDraft() {
        call(HttpMethod.POST, OWNER, "/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT"}""", null);
        String profileId = taxpayerProfileRepository.findAll().getFirst().getId();
        call(HttpMethod.POST, OWNER, "/profiles/" + profileId + "/workspaces/2026/drafts", "{\"label\": \"Mine\"}", null);
        String draftId = filingDraftRepository.findAll().getFirst().getId();
        ResponseEntity<String> saved = call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId, """
                [{"op": "add", "path": "/entered/employments/-", "value": {"id": "e1",
                  "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 1600000}},
                                 {"code": {"value": "SPECIAL_ALLOWANCE"}, "annualAmount": {"amountInRupees": 800000}}],
                  "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
                  "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}},
                 {"op": "add", "path": "/entered/tenancies/-", "value": {
                  "occupied": {"from": "2026-04-01", "to": "2027-03-31"}, "location": "MUMBAI",
                  "ownedByAssessee": false, "rentPaid": {"amountInRupees": 960000}}},
                 {"op": "replace", "path": "/filing/dueDate", "value": "2027-07-31"},
                 {"op": "replace", "path": "/filing/taxAtSource", "value": {"amountInRupees": 292500}}]""", "\"rev-0\"");
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        return draftId;
    }

    private static JsonNode read(ResponseEntity<String> answered) {
        assertThat(answered.getStatusCode()).as(answered.getBody()).isEqualTo(HttpStatus.OK);
        return JsonMapper.builder().build().readTree(answered.getBody());
    }

    private static BigDecimal rupees(JsonNode view, String pointer) {
        return view.at(pointer + "/amountInRupees").decimalValue();
    }

    @Test
    void whatIf_whenPayRises_answersTheTaxBeforeAndAfterAndSavesNothing() {
        // Given
        String draftId = rentingDraft();
        String stored = filingDraftRepository.findById(draftId).orElseThrow().getInputsJson();

        // When — 1,00,000 more pay: total income 24,25,000, so 3,00,000 on the first 24,00,000 and 30 % of 25,000, with cess 3,19,800
        JsonNode tried = read(whatIf(OWNER, draftId, RAISE));

        // Then
        assertThat(tried.get("revision").asInt()).isEqualTo(1);
        assertThat(tried.at("/before/asItStands/regime").asString()).isEqualTo("NEW_TAX_REGIME");
        assertThat(tried.at("/before/asItStands/regimeName").asString()).isNotBlank();
        assertThat(rupees(tried, "/before/asItStands/totalIncome")).isEqualByComparingTo("2325000");
        assertThat(rupees(tried, "/before/asItStands/bill")).isEqualByComparingTo("292500");
        assertThat(tried.at("/before/cheapest")).isEqualTo(tried.at("/before/asItStands"));
        assertThat(rupees(tried, "/after/asItStands/totalIncome")).isEqualByComparingTo("2425000");
        assertThat(rupees(tried, "/after/asItStands/bill")).isEqualByComparingTo("319800");
        assertThat(rupees(tried, "/change/asItStands")).isEqualByComparingTo("27300");
        assertThat(rupees(tried, "/change/cheapest")).isEqualByComparingTo("27300");
        assertThat(tried.at("/after/priced").size()).isEqualTo(2);
        assertThat(tried.get("coarse").asBoolean()).isTrue();
        assertThat(tried.get("notIncluded").toString()).contains("The tax your employer deducts stays as entered", "Interest for paying tax late");
        FilingDraft after = filingDraftRepository.findById(draftId).orElseThrow();
        assertThat(after.getInputsJson()).isEqualTo(stored);
        assertThat(after.getCurrentRevision()).isEqualTo(1);
        assertThat(draftRevisionRepository.findByDraftIdOrderByRevisionNumber(draftId)).hasSize(2);
        assertThat(draftComputationRepository.findAll()).isEmpty();
    }

    @Test
    void whatIf_whenTheChangeMakesTheOtherRegimeCheaper_keepsTheMovesSavingApart() {
        // Given
        String draftId = rentingDraft();

        // When — the special allowance paid as house rent allowance. Old regime: exempt is the least of 8,00,000 received, 9,60,000 less
        // 10 % of 16,00,000 (8,00,000) and half of basic (8,00,000); 16,00,000 less 50,000 is 15,50,000: 1,12,500 and 30 % of 5,50,000
        // make 2,77,500, with cess 2,88,600. The new regime exempts none of it: 2,92,500 still
        JsonNode tried = read(whatIf(OWNER, draftId,
                "[{\"op\": \"replace\", \"path\": \"/entered/employments/0/components/1/code/value\", \"value\": \"HRA\"}]"));

        // Then
        assertThat(tried.at("/before/cheapest/regime").asString()).isEqualTo("NEW_TAX_REGIME");
        assertThat(tried.at("/after/asItStands/regime").asString()).isEqualTo("NEW_TAX_REGIME");
        assertThat(rupees(tried, "/change/asItStands")).isEqualByComparingTo("0");
        assertThat(tried.at("/after/cheapest/regime").asString()).isEqualTo("FIRST_SCHEDULE_RATES");
        assertThat(rupees(tried, "/after/cheapest/totalIncome")).isEqualByComparingTo("1550000");
        assertThat(rupees(tried, "/after/cheapest/bill")).isEqualByComparingTo("288600");
        assertThat(rupees(tried, "/change/cheapest")).isEqualByComparingTo("-3900");
    }

    @Test
    void whatIf_whenTheDraftWasFiledUnderTheDearerRegime_standsOnThatRegimeAndStaysFiled() {
        // Given — filed under the old regime: 24,00,000 less 50,000 is 23,50,000; 1,12,500 and 30 % of 13,50,000 make 5,17,500, with cess
        // 5,38,200. With 1,00,000 more, 5,69,400
        String draftId = rentingDraft();
        call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/status", "{\"status\": \"READY\"}", null);
        ResponseEntity<String> filed = call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/status",
                "{\"status\": \"ACTED_ON\", \"regimeCode\": \"FIRST_SCHEDULE_RATES\"}", null);
        assertThat(filed.getStatusCode()).as(filed.getBody()).isEqualTo(HttpStatus.OK);

        // When
        JsonNode tried = read(whatIf(OWNER, draftId, RAISE));

        // Then
        assertThat(tried.at("/before/asItStands/regime").asString()).isEqualTo("FIRST_SCHEDULE_RATES");
        assertThat(rupees(tried, "/before/asItStands/bill")).isEqualByComparingTo("538200");
        assertThat(rupees(tried, "/after/asItStands/bill")).isEqualByComparingTo("569400");
        assertThat(rupees(tried, "/change/asItStands")).isEqualByComparingTo("31200");
        assertThat(rupees(tried, "/change/cheapest")).isEqualByComparingTo("27300");
        assertThat(filingDraftRepository.findById(draftId).orElseThrow().getStatus()).isEqualTo(DraftStatus.ACTED_ON);
    }

    @Test
    void whatIf_whenTheChangeAnswersEveryStep_isNoLongerCoarse() {
        // Given — the stored draft has answered no step
        String draftId = rentingDraft();
        String answered = Arrays.stream(OnboardingStep.values()).map(step -> "\"" + step + "\"").collect(Collectors.joining(", "));

        // When
        JsonNode tried = read(whatIf(OWNER, draftId,
                "[{\"op\": \"replace\", \"path\": \"/onboarding/answered\", \"value\": [" + answered + "]}]"));

        // Then
        assertThat(tried.get("coarse").asBoolean()).isFalse();
        assertThat(rupees(tried, "/change/asItStands")).isEqualByComparingTo("0");
    }

    @Test
    void whatIf_whenTheDraftHasMovedOnOrNoRevisionIsNamed_isNotTried() {
        // Given — a save the caller has not seen
        String draftId = rentingDraft();
        call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId, RAISE, "\"rev-1\"");

        // When
        ResponseEntity<String> stale = whatIf(OWNER, draftId, RAISE);
        ResponseEntity<String> unnamed = call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/what-if", RAISE, null);

        // Then
        assertThat(stale.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(stale.getHeaders().getETag()).isEqualTo("\"rev-2\"");
        assertThat(unnamed.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(unnamed.getBody()).contains("REVISION_MISSING");
    }

    @Test
    void whatIf_whenTheTriedChangeIsThenSaved_isWhatTheSavedDraftCosts() {
        // Given
        String draftId = rentingDraft();
        JsonNode tried = read(whatIf(OWNER, draftId, RAISE));

        // When
        call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId, RAISE, "\"rev-1\"");
        JsonNode computed = read(call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/compute",
                "{\"regime\": \"NEW_TAX_REGIME\"}", null));

        // Then
        assertThat(rupees(computed, "/tax/bill")).isEqualByComparingTo(rupees(tried, "/after/asItStands/bill"));
    }

    @Test
    void whatIf_whenASaveWouldRefuseTheChange_refusesItAlike() {
        // Given — a misspelt field
        String draftId = rentingDraft();
        String misspelt = "[{\"op\": \"add\", \"path\": \"/entered/employments/0/bonuss\", \"value\": 1}]";

        // When
        ResponseEntity<String> tried = whatIf(OWNER, draftId, misspelt);
        ResponseEntity<String> saved = call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId, misspelt, "\"rev-1\"");

        // Then
        JsonMapper json = JsonMapper.builder().build();
        assertThat(tried.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(saved.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(json.readTree(tried.getBody()).get("detail")).isEqualTo(json.readTree(saved.getBody()).get("detail"));
        assertThat(json.readTree(tried.getBody()).get("refusal")).isEqualTo(json.readTree(saved.getBody()).get("refusal"));
    }

    @Test
    void whatIf_whenTheChangeRemovesTheFilingFacts_expected400() {
        // Given
        String draftId = rentingDraft();

        // When / Then — no due date is left to compute with
        assertThat(whatIf(OWNER, draftId, "[{\"op\": \"remove\", \"path\": \"/filing\"}]").getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void whatIf_whenTheDraftIsAnotherAccounts_expected400() {
        // Given
        String draftId = rentingDraft();

        // When / Then
        assertThat(whatIf("stranger@example.com", draftId, RAISE).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
