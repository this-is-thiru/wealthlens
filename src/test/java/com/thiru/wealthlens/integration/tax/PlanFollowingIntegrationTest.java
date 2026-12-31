package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraftRepository;
import com.thiru.wealthlens.testsupport.SettableClock;
import java.math.BigDecimal;
import java.net.URI;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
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
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What a person decides about their plan's steps (W-944), and what changed the plan they follow (W-945), over HTTP on 31-12-2026. The pay is
 * the one {@code DraftPlanIntegrationTest} works by hand: 16,00,000 and an allowance of 8,00,000, taxed 2,92,500 in the regime it stands in.
 */
class PlanFollowingIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "follower@example.com";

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

    private JsonNode changes(String draftId) {
        return read(call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/plan/changes", null, null));
    }

    private ResponseEntity<String> decide(String caller, String draftId, String kind, String code, String decision) {
        return call(HttpMethod.PUT, caller, "/drafts/" + draftId + "/plan/decisions",
                "{\"kind\": \"%s\", \"code\": \"%s\", \"decision\": \"%s\"}".formatted(kind, code, decision), null);
    }

    private void follow(String draftId) {
        JsonNode kept = read(call(HttpMethod.PUT, OWNER, "/drafts/" + draftId + "/plan/followed", null, null));
        assertThat(kept.get("causes").size()).isZero();
        assertThat(kept.get("says").asString()).isEqualTo("Your plan is the same as when you kept it");
    }

    private void earnInterest(String draftId) {
        ResponseEntity<String> saved = call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId, """
                [{"op": "add", "path": "/entered/otherSourceItems/-", "value": {"kind": "OTHER_INTEREST",
                  "received": {"amountInRupees": 75000}, "bankerCommission": {"amountInRupees": 0},
                  "interestExpense": {"amountInRupees": 0}, "otherExpenditure": {"amountInRupees": 0},
                  "payableOutsideIndiaUntaxed": false, "taxDeducted": {"amountInRupees": 0}}}]""", "\"rev-1\"");
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
    }

    private int rows(String table) {
        return new JdbcTemplate(postgresDataSource).queryForObject("SELECT count(*) FROM tax." + table, Integer.class);
    }

    private static List<String> causes(JsonNode changes) {
        return changes.get("causes").valueStream().map(cause -> cause.get("kind").asString()).toList();
    }

    private static String reason(ResponseEntity<String> refused) {
        assertThat(refused.getStatusCode()).as(refused.getBody()).isEqualTo(HttpStatus.BAD_REQUEST);
        return JsonMapper.builder().build().readTree(refused.getBody()).at("/refusal/reason").asString();
    }

    @Test
    void decide_whenAPaymentIsTurnedDown_plansWithoutItAndSaysWhatItCostsUntilItIsUndone() {
        // Given — rent of 9,60,000: 2,26,200 with 2,00,000 put aside, 50,000 of it in the person's own pension
        String draftId = draft("960000");

        // When
        JsonNode plan = read(decide(OWNER, draftId, "PAYMENT", "DED-NPS-OWN", "TURNED_DOWN"));

        // Then — 14,00,000 → 2,32,500 → 2,41,800
        assertThat(rupees(plan, "/withMoney/bill")).isEqualByComparingTo("241800");
        assertThat(rupees(plan, "/withMoney/putAside")).isEqualByComparingTo("150000");
        assertThat(plan.at("/decisions/0/decision").asString()).isEqualTo("TURNED_DOWN");
        assertThat(plan.at("/decisions/0/decidedAt").asString()).isEqualTo("2026-12-31T06:30:00Z");
        assertThat(rupees(plan, "/decisions/0/takingItBackSaves")).isEqualByComparingTo("15600");

        // And — the plan before it was kept, so the change says why
        JsonNode changes = changes(draftId);
        assertThat(causes(changes)).containsExactly("DECISIONS");
        assertThat(rupees(changes, "/causes/0/withMoney")).isEqualByComparingTo("15600");
        assertThat(rupees(changes, "/causes/0/withoutMoney")).isEqualByComparingTo("0");
        assertThat(changes.at("/causes/0/stepsWithMoney/0/code").asString()).isEqualTo("DED-NPS-OWN");
        assertThat(changes.at("/causes/0/stepsWithMoney/0/how").asString()).isEqualTo("GONE");
        assertThat(rupees(changes, "/causes/0/stepsWithMoney/0/before")).isEqualByComparingTo("50000");

        // When — taken back
        JsonNode undone = read(call(HttpMethod.DELETE, OWNER, "/drafts/" + draftId + "/plan/decisions/"
                + plan.at("/decisions/0/id").asString(), null, null));

        // Then
        assertThat(undone.get("decisions").size()).isZero();
        assertThat(rupees(undone, "/withMoney/bill")).isEqualByComparingTo("226200");
        assertThat(changes(draftId).get("causes").size()).isZero();
    }

    @Test
    void decide_whenAStepIsDoneOrLeftForLater_keepsItInThePlanAndTheLastDecisionStands() {
        // Given
        String draftId = draft("960000");
        read(decide(OWNER, draftId, "PAYMENT", "DED-SCHEDULE-XV", "TURNED_DOWN"));

        // When
        read(decide(OWNER, draftId, "PAYMENT", "DED-SCHEDULE-XV", "DONE"));
        clock.set("2026-12-31T06:31:00Z");
        JsonNode plan = read(decide(OWNER, draftId, "REGIME", "FIRST_SCHEDULE_RATES", "LATER"));

        // Then — neither moves the plan; what was done says the draft does not show it
        assertThat(rupees(plan, "/withMoney/bill")).isEqualByComparingTo("226200");
        assertThat(plan.get("decisions").size()).isEqualTo(2);
        assertThat(plan.at("/decisions/0/decision").asString()).isEqualTo("DONE");
        assertThat(plan.at("/decisions/0/open").asBoolean()).isTrue();
        assertThat(plan.at("/decisions/0/says").asString()).startsWith("Marked done, but the draft does not show it yet");
        assertThat(plan.at("/decisions/0/takingItBackSaves").isNull()).isTrue();
        assertThat(plan.at("/decisions/1/decision").asString()).isEqualTo("LATER");
        assertThat(plan.at("/decisions/1/says").isNull()).isTrue();
    }

    @Test
    void planChanges_whenAnEntryAndADecisionMoveThePlan_saysWhatEachDidAndTheyAddUp() {
        // Given — rent of 9,55,000 exempts 7,95,000. Old: 15,55,000 → 2,79,000 → 2,90,160, and 13,55,000 → 2,19,000 → 2,27,760 with
        // 2,00,000 put aside
        String draftId = draft("955000");
        follow(draftId);

        // When
        earnInterest(draftId);
        read(decide(OWNER, draftId, "PAYMENT", "DED-NPS-OWN", "TURNED_DOWN"));
        JsonNode changes = changes(draftId);

        // Then — 75,000 more: new 24,00,000 → 3,00,000 → 3,12,000, below the old regime's 3,13,560; with money 14,30,000 → 2,41,500 →
        // 2,51,160
        assertThat(changes.at("/kept/revision").asInt()).isEqualTo(1);
        assertThat(changes.get("revision").asInt()).isEqualTo(2);
        assertThat(causes(changes)).containsExactly("ENTRIES", "DECISIONS");
        assertThat(changes.at("/causes/0/entries").valueStream().map(JsonNode::asString)).containsExactly("/entered/otherSourceItems");
        assertThat(rupees(changes, "/causes/0/asItStands")).isEqualByComparingTo("19500");
        assertThat(rupees(changes, "/causes/0/withoutMoney")).isEqualByComparingTo("21840");
        assertThat(rupees(changes, "/causes/0/withMoney")).isEqualByComparingTo("23400");
        assertThat(changes.at("/causes/0/steps/0/kind").asString()).isEqualTo("REGIME");
        assertThat(changes.at("/causes/0/steps/0/code").asString()).isEqualTo("NEW_TAX_REGIME");
        assertThat(changes.at("/causes/0/stepsWithMoney").size()).isZero();

        // And — without the pension 14,80,000 → 2,56,500 → 2,66,760, 15,600 more; 39,000 in all
        assertThat(rupees(changes, "/causes/1/withMoney")).isEqualByComparingTo("15600");
        assertThat(rupees(changes, "/withMoney/billThen")).isEqualByComparingTo("227760");
        assertThat(rupees(changes, "/withMoney/billNow")).isEqualByComparingTo("266760");
        assertThat(rupees(changes, "/withoutMoney/billThen")).isEqualByComparingTo("290160");
        assertThat(rupees(changes, "/withoutMoney/billNow")).isEqualByComparingTo("312000");
        assertThat(changes.get("says").isNull()).isTrue();
    }

    @Test
    void planChanges_whenTheYearEnds_saysThatDaysPassedAndThePaymentsAreGone() {
        // Given
        String draftId = draft("960000");
        follow(draftId);

        // When — nothing can be put aside for the year any more: 2,88,600 where it was 2,26,200
        clock.set("2027-04-01T06:30:00Z");
        JsonNode changes = changes(draftId);

        // Then
        assertThat(causes(changes)).containsExactly("DAYS_PASSED");
        assertThat(rupees(changes, "/causes/0/withMoney")).isEqualByComparingTo("62400");
        assertThat(rupees(changes, "/causes/0/withoutMoney")).isEqualByComparingTo("0");
        assertThat(changes.at("/causes/0/stepsWithMoney").valueStream().map(step -> step.get("code").asString() + " " + step.get("how").asString()))
                .containsExactly("DED-NPS-OWN GONE", "DED-SCHEDULE-XV GONE");
    }

    @Test
    void planChanges_whenTheRulesAndTheProfileMoveApart_tellsTheTwoCausesApart() {
        // Given — the plan kept as if the person had been born in 1955 and the rules had then come to the same tax. At 60 or more the old
        // regime taxes nothing up to 3,00,000, which is 2,500 less, and 2,600 with cess
        String draftId = draft("960000");
        follow(draftId);
        new JdbcTemplate(postgresDataSource).update("UPDATE tax.tax_followed_plans SET inputs_json = replace(inputs_json, '1985-06-01', '1955-06-01')");

        // When
        JsonNode changes = changes(draftId);

        // Then
        assertThat(causes(changes)).containsExactly("TAX_RULES", "PROFILE");
        assertThat(rupees(changes, "/causes/0/withMoney")).isEqualByComparingTo("-2600");
        assertThat(rupees(changes, "/causes/1/withMoney")).isEqualByComparingTo("2600");
        assertThat(rupees(changes, "/causes/1/asItStands")).isEqualByComparingTo("0");
    }

    @Test
    void planChanges_whenWhatWasKeptCanNoLongerBeRead_comparesThePlansAndNamesNoCause() {
        // Given
        String draftId = draft("955000");
        follow(draftId);
        earnInterest(draftId);
        new JdbcTemplate(postgresDataSource).update("UPDATE tax.tax_followed_plans SET inputs_json = '{\"partOfAnOlderShape\": 1}'");

        // When
        JsonNode changes = changes(draftId);

        // Then
        assertThat(rupees(changes, "/withoutMoney/billNow")).isEqualByComparingTo("312000");
        assertThat(changes.get("causes").size()).isZero();
        assertThat(changes.get("says").asString()).contains("no longer be compared cause by cause");
    }

    @Test
    void planChanges_whenNoPlanIsKept_saysSoAndKeepsNothing() {
        // Given
        String draftId = draft("960000");

        // When
        JsonNode changes = changes(draftId);
        plan(draftId);

        // Then
        assertThat(changes.get("kept").isNull()).isTrue();
        assertThat(changes.get("says").asString()).startsWith("No plan is kept yet");
        assertThat(rows("tax_followed_plans")).isZero();
        assertThat(rows("tax_plan_decisions")).isZero();
    }

    @Test
    void decide_whenTheDraftWasFiled_refusesAndStillShowsWhatWasDecided() {
        // Given
        String draftId = draft("960000");
        read(decide(OWNER, draftId, "PAYMENT", "DED-NPS-OWN", "TURNED_DOWN"));
        call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/status", "{\"status\": \"READY\"}", null);
        call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/status",
                "{\"status\": \"ACTED_ON\", \"regimeCode\": \"NEW_TAX_REGIME\"}", null);

        // When / Then
        assertThat(reason(decide(OWNER, draftId, "PAYMENT", "DED-NPS-OWN", "DONE"))).isEqualTo("PLAN_CLOSED");
        assertThat(reason(call(HttpMethod.PUT, OWNER, "/drafts/" + draftId + "/plan/followed", null, null))).isEqualTo("PLAN_CLOSED");
        assertThat(changes(draftId).get("says").asString()).contains("can no longer change");
        JsonNode plan = plan(draftId);
        assertThat(plan.at("/decisions/0/decision").asString()).isEqualTo("TURNED_DOWN");
        assertThat(plan.at("/decisions/0/open").asBoolean()).isFalse();
    }

    @Test
    void decide_whenTheStepOrTheDraftIsNotTheirs_refusesAndKeepsNothing() {
        // Given
        String draftId = draft("960000");

        // When / Then
        assertThat(reason(decide(OWNER, draftId, "PAYMENT", "NOT-A-STEP", "DONE"))).isEqualTo("STEP_NOT_IN_PLAN");
        assertThat(reason(decide("stranger@example.com", draftId, "PAYMENT", "DED-NPS-OWN", "DONE"))).isEqualTo("NO_SUCH_DRAFT");
        assertThat(reason(call(HttpMethod.GET, "stranger@example.com", "/drafts/" + draftId + "/plan/changes", null, null)))
                .isEqualTo("NO_SUCH_DRAFT");
        assertThat(reason(call(HttpMethod.DELETE, OWNER, "/drafts/" + draftId + "/plan/decisions/none", null, null)))
                .isEqualTo("NO_SUCH_DECISION");
        assertThat(rows("tax_followed_plans")).isZero();
        assertThat(rows("tax_plan_decisions")).isZero();
    }

    @Test
    void decide_whenTwoRequestsMarkOneStepAtOnce_takesBothAndKeepsOneDecision() {
        // Given
        String draftId = draft("960000");

        // When
        List<CompletableFuture<ResponseEntity<String>>> requests = IntStream.range(0, 4).mapToObj(request -> CompletableFuture
                .supplyAsync(() -> decide(OWNER, draftId, "PAYMENT", "DED-NPS-OWN", "LATER"))).toList();

        // Then
        assertThat(requests.stream().map(CompletableFuture::join).map(ResponseEntity::getStatusCode)).containsOnly(HttpStatus.OK);
        assertThat(rows("tax_followed_plans")).isEqualTo(1);
        assertThat(rows("tax_plan_decisions")).isEqualTo(1);
    }
}
