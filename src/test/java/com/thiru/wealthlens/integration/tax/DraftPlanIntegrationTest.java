package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.tax.planning.compute.DraftComputationRepository;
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
 * A draft's plan over HTTP (W-940, W-941; D-1902, D-1903), on 31-12-2026 unless a test moves the day. Worked by hand for TY 2026-27 on pay
 * of 16,00,000 with 8,00,000 of house rent allowance and rent of 9,60,000 in Mumbai. New regime 2,92,500 and old regime 2,88,600, as
 * {@code DraftWhatIfIntegrationTest} works them; with 1,50,000 invested and 50,000 of own pension, the old regime's 15,50,000 becomes
 * 13,50,000: 1,12,500 + 1,05,000 = 2,17,500, with cess 2,26,200.
 */
class DraftPlanIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "planner@example.com";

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

    @Autowired
    private DraftComputationRepository draftComputationRepository;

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

    private String draft(String rent) {
        call(HttpMethod.POST, OWNER, "/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT"}""", null);
        String profileId = taxpayerProfileRepository.findAll().getFirst().getId();
        call(HttpMethod.POST, OWNER, "/profiles/" + profileId + "/workspaces/2026/drafts", "{\"label\": \"Mine\"}", null);
        String draftId = filingDraftRepository.findAll().getFirst().getId();
        ResponseEntity<String> saved = call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId, """
                [{"op": "add", "path": "/entered/employments/-", "value": {"id": "e1",
                  "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 1600000}},
                                 {"code": {"value": "HRA"}, "annualAmount": {"amountInRupees": 800000}}],
                  "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
                  "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}},
                 {"op": "add", "path": "/entered/tenancies/-", "value": {
                  "occupied": {"from": "2026-04-01", "to": "2027-03-31"}, "location": "MUMBAI",
                  "ownedByAssessee": false, "rentPaid": {"amountInRupees": %s}}},
                 {"op": "replace", "path": "/filing/dueDate", "value": "2027-07-31"}]""".formatted(rent), "\"rev-0\"");
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        return draftId;
    }

    private static JsonNode read(ResponseEntity<String> answered) {
        assertThat(answered.getStatusCode()).as(answered.getBody()).isEqualTo(HttpStatus.OK);
        return JsonMapper.builder().build().readTree(answered.getBody());
    }

    private JsonNode plan(String draftId) {
        return read(call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/plan", null, null));
    }

    private static BigDecimal rupees(JsonNode view, String pointer) {
        return view.at(pointer + "/amountInRupees").decimalValue();
    }

    @Test
    void plan_whenMoneyPutAsideSavesMore_answersBothSetsAndSavesNothing() {
        // Given
        String draftId = draft("960000");

        // When
        JsonNode plan = plan(draftId);

        // Then
        assertThat(plan.get("asOf").asString()).isEqualTo("2026-12-31");
        assertThat(plan.at("/today/regime").asString()).isEqualTo("NEW_TAX_REGIME");
        assertThat(rupees(plan, "/today/bill")).isEqualByComparingTo("292500");
        assertThat(plan.at("/steps/0/kind").asString()).isEqualTo("REGIME");
        assertThat(plan.at("/steps/0/by").asString()).isEqualTo("2027-07-31");
        assertThat(plan.at("/steps/1/rule").asString()).isEqualTo("DED-SCHEDULE-XV");
        assertThat(plan.at("/steps/1/moneyUse").asString()).isEqualTo("PUT_ASIDE");
        assertThat(plan.at("/steps/1/by").asString()).isEqualTo("2027-03-31");
        assertThat(rupees(plan, "/withoutMoney/bill")).isEqualByComparingTo("288600");
        assertThat(rupees(plan, "/withoutMoney/taxSaved")).isEqualByComparingTo("3900");
        assertThat(rupees(plan, "/withoutMoney/putAside")).isEqualByComparingTo("0");
        assertThat(plan.at("/withMoney/regime").asString()).isEqualTo("FIRST_SCHEDULE_RATES");
        assertThat(plan.at("/withMoney/movesRegime").asBoolean()).isTrue();
        assertThat(rupees(plan, "/withMoney/putAside")).isEqualByComparingTo("200000");
        assertThat(rupees(plan, "/withMoney/bill")).isEqualByComparingTo("226200");
        assertThat(rupees(plan, "/withMoney/taxSaved")).isEqualByComparingTo("66300");
        assertThat(plan.get("instalments").size()).isEqualTo(1);
        assertThat(plan.at("/instalments/0/on").asString()).isEqualTo("2027-03-15");
        assertThat(plan.get("checkFirst").size()).isZero();
        assertThat(plan.get("closed").isNull()).isTrue();
        assertThat(plan.get("coarse").asBoolean()).isTrue();
        assertThat(filingDraftRepository.findById(draftId).orElseThrow().getCurrentRevision()).isEqualTo(1);
        assertThat(draftComputationRepository.findAll()).isEmpty();
    }

    @Test
    void plan_whenItsSetIsTriedAsAChange_costsWhatThePlanSaid() {
        // Given
        String draftId = draft("960000");
        JsonNode plan = plan(draftId);

        // When — the set's two payments, as a change to the draft
        JsonNode tried = read(call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/what-if", """
                [{"op": "add", "path": "/entered/qualifyingPayments/-",
                  "value": {"code": {"value": "TUITION_FEES"}, "amount": {"amountInRupees": 150000}}},
                 {"op": "add", "path": "/entered/employments/0/components/-",
                  "value": {"code": {"value": "EMPLOYEE_NPS"}, "annualAmount": {"amountInRupees": 50000}}}]""", "\"rev-1\""));

        // Then
        assertThat(tried.at("/after/cheapest/regime")).isEqualTo(plan.at("/withMoney/regime"));
        assertThat(rupees(tried, "/after/cheapest/bill")).isEqualByComparingTo(rupees(plan, "/withMoney/bill"));
    }

    @Test
    void plan_whenTheRentIsNotEntered_asksForItFirst() {
        // Given / When — standing in the new regime, which counts no rent, so its worth is measured in the old
        JsonNode plan = plan(draft("0"));

        // Then
        assertThat(plan.get("checkFirst").size()).isEqualTo(1);
        assertThat(plan.at("/checkFirst/0/regime").asString()).isEqualTo("FIRST_SCHEDULE_RATES");
        assertThat(plan.at("/checkFirst/0/item/rule").asString()).isEqualTo("SAL-HOUSE-RENT-ALLOWANCE");
    }

    @Test
    void plan_whenTheYearIsOver_offersNoPaymentAndNoInstalment() {
        // Given
        String draftId = draft("960000");
        clock.set("2027-04-02T06:30:00Z");

        // When
        JsonNode plan = plan(draftId);

        // Then — the regime can still be chosen, in the return
        assertThat(plan.get("steps").size()).isEqualTo(1);
        assertThat(plan.at("/steps/0/kind").asString()).isEqualTo("REGIME");
        assertThat(plan.get("withMoney").isNull()).isTrue();
        assertThat(plan.get("instalments").size()).isZero();
    }

    @Test
    void plan_whenTheDraftWasFiled_offersNoStepAndSaysWhy() {
        // Given
        String draftId = draft("960000");
        call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/status", "{\"status\": \"READY\"}", null);
        call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/status",
                "{\"status\": \"ACTED_ON\", \"regimeCode\": \"FIRST_SCHEDULE_RATES\"}", null);

        // When
        JsonNode plan = plan(draftId);

        // Then
        assertThat(rupees(plan, "/today/bill")).isEqualByComparingTo("288600");
        assertThat(plan.get("steps").size()).isZero();
        assertThat(plan.get("withoutMoney").isNull()).isTrue();
        assertThat(plan.get("withMoney").isNull()).isTrue();
        assertThat(plan.get("closed").asString()).contains("can no longer change");
    }

    @Test
    void plan_whenTheDraftIsAnotherAccounts_expected400() {
        // Given
        String draftId = draft("960000");

        // When / Then
        assertThat(call(HttpMethod.GET, "stranger@example.com", "/drafts/" + draftId + "/plan", null, null).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
