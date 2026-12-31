package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraftRepository;
import com.thiru.wealthlens.testsupport.SettableClock;
import java.math.BigDecimal;
import java.net.URI;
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
import tools.jackson.databind.json.JsonMapper;

/**
 * The one missing fact that could change a draft's plan most, over HTTP (W-942), and what the plan takes as nil (W-943), on 31-12-2026 and
 * on the pay {@code DraftPlanIntegrationTest} works by hand: 2,92,500 today; were 9,60,000 of rent paid, 2,88,600 with no money put
 * aside and 2,26,200 with 2,00,000.
 */
class DraftPlanQuestionIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "asked@example.com";

    private static final String PAY = """
            {"op": "add", "path": "/entered/employments/-", "value": {"id": "e1",
              "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 1600000}},
                             {"code": {"value": "HRA"}, "annualAmount": {"amountInRupees": 800000}}],
              "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
              "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}},""";

    @TestConfiguration
    static class SetDay {

        @Bean
        @Primary
        SettableClock settableClock() {
            return new SettableClock();
        }
    }

    @Autowired
    private SettableClock clock;

    @Autowired
    private TaxpayerProfileRepository taxpayerProfileRepository;

    @Autowired
    private FilingDraftRepository filingDraftRepository;

    @BeforeEach
    void theLastDayOfTheCalendarYear() {
        clock.set("2026-12-31T06:30:00Z");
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

    private String draft(String entries) {
        call(HttpMethod.POST, OWNER, "/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT"}""", null);
        String profileId = taxpayerProfileRepository.findAll().getFirst().getId();
        call(HttpMethod.POST, OWNER, "/profiles/" + profileId + "/workspaces/2026/drafts", "{\"label\": \"Mine\"}", null);
        String draftId = filingDraftRepository.findAll().getFirst().getId();
        ResponseEntity<String> saved = call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId, "[" + entries + """
                {"op": "replace", "path": "/filing/dueDate", "value": "2027-07-31"}]""", "\"rev-0\"");
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        return draftId;
    }

    private static JsonNode read(ResponseEntity<String> answered) {
        assertThat(answered.getStatusCode()).as(answered.getBody()).isEqualTo(HttpStatus.OK);
        return JsonMapper.builder().build().readTree(answered.getBody());
    }

    private JsonNode question(String draftId) {
        return read(call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/plan/question", null, null));
    }

    private JsonNode plan(String draftId) {
        return read(call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/plan", null, null));
    }

    private void answered(String draftId, String steps) {
        assertThat(call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId,
                "[{\"op\": \"replace\", \"path\": \"/onboarding/answered\", \"value\": [" + steps + "]}]", "\"rev-1\"").getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    private static BigDecimal rupees(JsonNode view, String pointer) {
        return view.at(pointer + "/amountInRupees").decimalValue();
    }

    @Test
    void planQuestion_whenRentCouldMoveTheRegime_asksForTheRentAndSavesNothing() {
        // Given
        String draftId = draft(PAY);

        // When
        JsonNode question = question(draftId);

        // Then
        assertThat(question.get("asOf").asString()).isEqualTo("2026-12-31");
        assertThat(question.at("/ask/kind").asString()).isEqualTo("RENT");
        assertThat(question.at("/ask/asks").asString()).startsWith("Did you pay rent this year");
        assertThat(question.at("/ask/plainName").asString()).isEqualTo("House rent allowance");
        assertThat(question.at("/ask/step").asString()).isEqualTo("PAY_STRUCTURE_AND_RENT");
        assertThat(question.at("/ask/location").isNull()).isFalse();
        assertThat(rupees(question, "/ask/supposed")).isEqualByComparingTo("960000");
        assertThat(rupees(question, "/ask/taxAtStake")).isEqualByComparingTo("66300");
        assertThat(rupees(question, "/ask/putAsideForNothing")).isEqualByComparingTo("0");
        assertThat(rupees(question, "/ask/withoutMoney/bill")).isEqualByComparingTo("288600");
        assertThat(question.at("/ask/withMoney/regime").asString()).isEqualTo("FIRST_SCHEDULE_RATES");
        assertThat(rupees(question, "/ask/withMoney/followingToday")).isEqualByComparingTo("292500");
        assertThat(rupees(question, "/ask/withMoney/bill")).isEqualByComparingTo("226200");
        assertThat(rupees(question, "/ask/withMoney/putAside")).isEqualByComparingTo("200000");
        assertThat(question.get("next").isNull()).isTrue();
        assertThat(question.get("says").isNull()).isTrue();
        assertThat(filingDraftRepository.findById(draftId).orElseThrow().getCurrentRevision()).isEqualTo(1);
    }

    @Test
    void planQuestion_whenTheRentPartIsAnswered_asksNothingAndNamesTheNextPart() {
        // Given — no other fact would change the plan
        String draftId = draft(PAY);
        answered(draftId, "\"PAY\", \"PAY_STRUCTURE_AND_RENT\"");

        // When
        JsonNode question = question(draftId);

        // Then
        assertThat(question.get("ask").isNull()).isTrue();
        assertThat(question.get("next").asString()).isEqualTo("EMPLOYER_FUNDS");
        assertThat(question.get("says").asString()).contains("No missing fact that can be measured");
    }

    @Test
    void planQuestion_whenNoPayIsEntered_asksForThePayFirst() {
        // Given / When
        JsonNode question = question(draft(""));

        // Then
        assertThat(question.get("ask").isNull()).isTrue();
        assertThat(question.get("next").asString()).isEqualTo("PAY");
        assertThat(question.get("says").asString()).contains("Your pay comes first");
    }

    @Test
    void planQuestion_whenTheDraftWasFiled_asksNothingAndSaysWhy() {
        // Given
        String draftId = draft(PAY);
        call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/status", "{\"status\": \"READY\"}", null);
        call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/status",
                "{\"status\": \"ACTED_ON\", \"regimeCode\": \"NEW_TAX_REGIME\"}", null);

        // When
        JsonNode question = question(draftId);

        // Then
        assertThat(question.get("ask").isNull()).isTrue();
        assertThat(question.get("next").isNull()).isTrue();
        assertThat(question.get("says").asString()).contains("can no longer change");
        assertThat(plan(draftId).get("assumed").size()).isZero();
    }

    @Test
    void planQuestion_whenTheDraftIsAnotherAccounts_expected400() {
        // Given
        String draftId = draft(PAY);

        // When / Then
        assertThat(call(HttpMethod.GET, "stranger@example.com", "/drafts/" + draftId + "/plan/question", null, null).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void plan_whenPartsAreUnanswered_saysWhatItTookAsNilUntilTheyAre() {
        // Given
        String draftId = draft(PAY);

        // When
        JsonNode before = plan(draftId).get("assumed");
        answered(draftId, "\"PAY_STRUCTURE_AND_RENT\", \"INVESTMENTS_AND_INSURANCE\", \"EMPLOYER_FUNDS\"");
        JsonNode after = plan(draftId).get("assumed");

        // Then — pay is entered, so it is no guess
        assertThat(before.valueStream().map(assumed -> assumed.get("step").asString())).containsExactly("PAY_STRUCTURE_AND_RENT",
                "EMPLOYER_FUNDS", "INVESTMENTS_AND_INSURANCE", "INVESTMENTS_AND_INSURANCE", "OTHER_INCOME_AND_PROPERTY",
                "OTHER_INCOME_AND_PROPERTY");
        assertThat(before.at("/0/says").asString()).isEqualTo("Rent: taken as none");
        assertThat(after.valueStream().map(assumed -> assumed.get("step").asString()).distinct()).containsExactly("OTHER_INCOME_AND_PROPERTY");
    }
}
