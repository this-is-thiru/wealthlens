package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.taxplanning.profile.LandlordRepository;
import com.thiru.wealthlens.taxplanning.profile.LenderRepository;
import com.thiru.wealthlens.taxplanning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.taxplanning.workspace.FilingDraft;
import com.thiru.wealthlens.taxplanning.workspace.FilingDraftRepository;
import io.restassured.RestAssured;
import java.math.BigDecimal;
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

    @Autowired
    private LandlordRepository landlordRepository;

    @Autowired
    private LenderRepository lenderRepository;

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

    /**
     * W-456, the rulebook's SAL-HRA-001 example: BASIC 12,00,000, DA 12,00,000 × 10 % = 1,20,000 within the terms, HRA
     * 6,00,000, rent 3,60,000 in Bengaluru all year; proofs due by 31-1-2027. Exempt: least of 6,00,000, 3,60,000 −
     * 1,32,000 = 2,28,000 and 50 % × 13,20,000 = 6,60,000 → 2,28,000. 19,20,000 − 2,28,000 − 50,000 = 16,42,000: 12,500 +
     * 1,00,000 + 1,92,600 = 3,05,100, cess 12,204 → 3,17,304. Without it: 18,70,000: 12,500 + 1,00,000 + 2,61,000 =
     * 3,73,500, cess 14,940 → 3,88,440. Rent 3,60,000 > 1,00,000 (SAL-HOUSE-RENT-LANDLORD-PAN), so the landlord is asked.
     */
    @Test
    void employerEstimate_whenRentIsOverTheThresholdAndNoLandlordIsLinked_dropsTheExemptionAfterTheCutOff() {
        // Given
        String draftId = draftWith(renting("1200000", "120000", "600000", "360000"), "");

        // When / Then
        assertThat(estimateOn(draftId, "2027-01-31")).isEqualByComparingTo("317304");
        assertThat(estimateOn(draftId, "2027-02-15")).isEqualByComparingTo("388440");
        assertThat(projectionOk(draftId).at("/unproved/amount/amountInRupees").decimalValue()).isEqualByComparingTo("360000");
    }

    @Test
    void employerEstimate_whenTheLinkedLandlordsParticularsAreOnFile_keepsTheExemptionAfterTheCutOff() {
        // Given — the same, the tenancy linked to a landlord with name, address and PAN
        String draftId = draftWith(renting("1200000", "120000", "600000", "360000"), "");
        linkLandlord(draftId, "{\"name\": \"Ravi\", \"address\": \"1 Main Road\", \"pan\": \"PQRST5678K\"}");

        // When / Then
        assertThat(estimateOn(draftId, "2027-02-15")).isEqualByComparingTo("317304");
        JsonNode unproved = projectionOk(draftId).at("/unproved");
        assertThat(unproved.isNull() || unproved.isMissingNode()).isTrue();
    }

    @Test
    void employerEstimate_whenTheLinkedLandlordHasNoPan_dropsTheExemptionAfterTheCutOff() {
        // Given — the same, the landlord's PAN not on file
        String draftId = draftWith(renting("1200000", "120000", "600000", "360000"), "");
        linkLandlord(draftId, "{\"name\": \"Ravi\", \"address\": \"1 Main Road\"}");

        // When / Then
        assertThat(estimateOn(draftId, "2027-02-15")).isEqualByComparingTo("388440");
    }

    /**
     * BASIC 6,00,000, HRA 2,40,000, Bengaluru, no landlord: rent 96,000 — least of 2,40,000, 96,000 − 60,000 = 36,000,
     * 3,00,000 → 36,000; 7,54,000: 12,500 + 50,800 = 63,300, cess 2,532 → 65,832. Rent 1,00,000 exactly — 40,000;
     * 7,50,000: 62,500, cess 2,500 → 65,000. Neither exceeds 1,00,000, so nothing is asked and nothing drops.
     */
    @Test
    void employerEstimate_whenRentIsUnderTheThreshold_keepsTheExemptionWithNoLandlord() {
        // Given
        String draftId = draftWith(renting("600000", "0", "240000", "96000"), "");

        // When / Then
        assertThat(estimateOn(draftId, "2027-02-15")).isEqualByComparingTo("65832");
    }

    @Test
    void employerEstimate_whenRentIsExactlyTheThreshold_keepsTheExemptionWithNoLandlord() {
        // Given
        String draftId = draftWith(renting("600000", "0", "240000", "100000"), "");

        // When / Then
        assertThat(estimateOn(draftId, "2027-02-15")).isEqualByComparingTo("65000");
    }

    /**
     * BASIC 12,00,000; a house let for 1,20,000, its loan's interest 1,50,000, the loss told on 1-8-2026. Annual value
     * 1,20,000 − 30 % (36,000) − 1,50,000 = −66,000; 11,50,000 − 66,000 = 10,84,000: 12,500 + 1,00,000 + 25,200 =
     * 1,37,700, cess 5,508 → 1,43,208. Without the interest +84,000: 12,34,000: 1,12,500 + 70,200 = 1,82,700, cess 7,308
     * → 1,90,008.
     */
    @Test
    void employerEstimate_whenALoanNamesNoLender_dropsItsInterestAfterTheCutOff() {
        // Given
        String draftId = draftWith(letting(), "");

        // When / Then
        assertThat(estimateOn(draftId, "2027-01-31")).isEqualByComparingTo("143208");
        assertThat(estimateOn(draftId, "2027-02-15")).isEqualByComparingTo("190008");
        assertThat(projectionOk(draftId).at("/unproved/amount/amountInRupees").decimalValue()).isEqualByComparingTo("150000");
        String profileId = taxpayerProfileRepository.findAll().getFirst().getId();
        exchange(HttpMethod.POST, "/profiles/" + profileId + "/lenders",
                "{\"name\": \"SBI\", \"address\": \"Mumbai\", \"pan\": \"AAACS1234K\", \"kind\": \"BANK\"}", null);
        String lenderId = lenderRepository.findByProfileId(profileId).getFirst().getId();
        ResponseEntity<String> linked = exchange(HttpMethod.PATCH, "/drafts/" + draftId, "[{\"op\": \"add\", \"path\":"
                + " \"/thirdParties/lenderIds/-\", \"value\": \"" + lenderId + "\"}, {\"op\": \"add\", \"path\":"
                + " \"/thirdParties/loanLenders/-\", \"value\": {\"houseId\": \"" + houseId(draftId, 0) + "\", \"loanId\": \""
                + loanId(draftId, 0, 0) + "\", \"lenderId\": \"" + lenderId + "\"}}]", "\"rev-1\"");
        assertThat(linked.getStatusCode()).as(linked.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(estimateOn(draftId, "2027-02-15")).isEqualByComparingTo("143208");
    }

    @Test
    void draftPatch_whenALinkNamesNoSuchTenancyOrALandlordTheDraftDoesNotName_answers400() {
        // Given
        String draftId = draftWith(renting("1200000", "120000", "600000", "360000"), "");
        String profileId = taxpayerProfileRepository.findAll().getFirst().getId();
        exchange(HttpMethod.POST, "/profiles/" + profileId + "/landlords", "{\"name\": \"Ravi\"}", null);
        String landlordId = landlordRepository.findByProfileId(profileId).getFirst().getId();

        // When
        ResponseEntity<String> noSuchTenancy = exchange(HttpMethod.PATCH, "/drafts/" + draftId, "[" + named(landlordId)
                + ", " + link("no-such-tenancy", landlordId) + "]", "\"rev-1\"");
        ResponseEntity<String> notNamed = exchange(HttpMethod.PATCH, "/drafts/" + draftId,
                "[" + link(tenancyId(draftId, 0), landlordId) + "]", "\"rev-1\"");

        // Then
        assertThat(noSuchTenancy.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(JSON.readTree(noSuchTenancy.getBody()).at("/detail").asString())
                .isEqualTo("/thirdParties/tenancyLandlords/0/tenancyId no-such-tenancy is not one of /entered/tenancies");
        assertThat(notNamed.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(JSON.readTree(notNamed.getBody()).at("/detail").asString()).isEqualTo("/thirdParties/tenancyLandlords/0"
                + "/landlordId " + landlordId + " is not one of /thirdParties/landlordIds");
    }

    /**
     * W-113a: the forecast's drivers. Both sides under the old regime (the draft's election), 1,48,200 at source, due
     * 31-7-2027. The employer's year-end view (31-3-2027, after the cut-off) counts 50,000 of the tuition; the return
     * 1,50,000 — tax 1,17,000 against 1,48,200 at source, so no interest, and the salary and the standard deduction equal.
     */
    @Test
    void forecast_whenAClaimIsUnprovedWithTheEmployer_namesItAsTheOnlyDriver() {
        // Given
        String draftId = draftWith(facts(Optional.of("2027-01-31")), evidence("50000") + ", " + filing());
        electOldRegime(draftId);

        // When
        JsonNode drivers = forecastOk(draftId).at("/drivers");

        // Then
        assertThat(drivers.size()).isEqualTo(1);
        assertThat(drivers.at("/0/employment").asInt()).isZero();
        assertThat(drivers.at("/0/employerRegime").asString()).isEqualTo("FIRST_SCHEDULE_RATES");
        assertThat(drivers.at("/0/returnRegime").asString()).isEqualTo("FIRST_SCHEDULE_RATES");
        JsonNode rules = drivers.at("/0/rules");
        assertThat(rules.size()).as(rules.toString()).isEqualTo(1);
        assertThat(rules.at("/0/rule").asString()).isEqualTo("DED-SCHEDULE-XV");
        assertThat(rules.at("/0/kind").asString()).isEqualTo("DEDUCTION");
        assertThat(rules.at("/0/onReturn/amountInRupees").decimalValue()).isEqualByComparingTo("150000");
        assertThat(rules.at("/0/inEmployersView/amountInRupees").decimalValue()).isEqualByComparingTo("50000");
    }

    /**
     * The same with deposit interest of 1,00,000 the employer was not told: the return's total income 11,00,000 → 1,48,200,
     * all at source, no interest. OS-INTEREST 1,00,000 / nil and DED-SCHEDULE-XV 1,50,000 / 50,000 both differ by
     * 1,00,000: the tie goes by rule id.
     */
    @Test
    void forecast_whenIncomeIsUntoldAndAClaimUnproved_ranksTheTieByRuleId() {
        // Given
        String draftId = draftWith(facts(Optional.of("2027-01-31")), evidence("50000") + ", " + filing()
                + ", {\"op\": \"add\", \"path\": \"/entered/otherSourceItems/-\", \"value\": {\"kind\": \"DEPOSIT_INTEREST\","
                + " \"received\": " + money("100000") + ", \"bankerCommission\": " + money("0") + ", \"interestExpense\": "
                + money("0") + ", \"otherExpenditure\": " + money("0") + ", \"payableOutsideIndiaUntaxed\": false}}");
        electOldRegime(draftId);

        // When
        JsonNode rules = forecastOk(draftId).at("/drivers/0/rules");

        // Then
        assertThat(rules.size()).isEqualTo(2);
        assertThat(rules.at("/0/rule").asString()).isEqualTo("DED-SCHEDULE-XV");
        assertThat(rules.at("/1/rule").asString()).isEqualTo("OS-INTEREST");
        assertThat(rules.at("/1/onReturn/amountInRupees").decimalValue()).isEqualByComparingTo("100000");
        assertThat(rules.at("/1/inEmployersView/amountInRupees").decimalValue()).isEqualByComparingTo("0");
    }

    private static String filing() {
        return "{\"op\": \"replace\", \"path\": \"/filing/dueDate\", \"value\": \"2027-07-31\"}, {\"op\": \"replace\","
                + " \"path\": \"/filing/taxAtSource\", \"value\": " + money("148200") + "}";
    }

    /** The election a draft records when acted on; set directly, since acting on a draft is not what is tested here. */
    private void electOldRegime(String draftId) {
        FilingDraft draft = filingDraftRepository.findById(draftId).orElseThrow();
        draft.setRegimeElection("FIRST_SCHEDULE_RATES");
        filingDraftRepository.save(draft);
    }

    private JsonNode forecastOk(String draftId) {
        ResponseEntity<String> forecast = call("/drafts/" + draftId + "/forecast");
        assertThat(forecast.getStatusCode()).as(forecast.getBody()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(forecast.getBody());
    }

    /** A landlord made with {@code body}, named by the draft and linked to its tenancy 0. */
    private void linkLandlord(String draftId, String body) {
        String profileId = taxpayerProfileRepository.findAll().getFirst().getId();
        exchange(HttpMethod.POST, "/profiles/" + profileId + "/landlords", body, null);
        String landlordId = landlordRepository.findByProfileId(profileId).getFirst().getId();
        ResponseEntity<String> linked = exchange(HttpMethod.PATCH, "/drafts/" + draftId, "[" + named(landlordId) + ", "
                + link(tenancyId(draftId, 0), landlordId) + "]", "\"rev-1\"");
        assertThat(linked.getStatusCode()).as(linked.getBody()).isEqualTo(HttpStatus.OK);
    }

    private static String named(String landlordId) {
        return "{\"op\": \"add\", \"path\": \"/thirdParties/landlordIds/-\", \"value\": \"" + landlordId + "\"}";
    }

    private static String link(String tenancyId, String landlordId) {
        return "{\"op\": \"add\", \"path\": \"/thirdParties/tenancyLandlords/-\", \"value\": {\"tenancyId\": \"" + tenancyId
                + "\", \"landlordId\": \"" + landlordId + "\"}}";
    }

    /** The id the draft gave the tenancy at {@code tenancy}, read from the stored document (W-504a). */
    private String tenancyId(String draftId, int tenancy) {
        return stored(draftId).at("/entered/tenancies/" + tenancy + "/id").asString();
    }

    /** The id the draft gave the house property at {@code house} (W-504a). */
    private String houseId(String draftId, int house) {
        return stored(draftId).at("/entered/houseProperties/" + house + "/id").asString();
    }

    /** The id the draft gave the loan at {@code loan} of the house property at {@code house} (W-504a). */
    private String loanId(String draftId, int house, int loan) {
        return stored(draftId).at("/entered/houseProperties/" + house + "/loans/" + loan + "/id").asString();
    }

    private JsonNode stored(String draftId) {
        FilingDraft draft = filingDraftRepository.findById(draftId).orElseThrow();
        return JSON.readTree(draft.getInputsJson());
    }

    /** BASIC, DA within the terms, HRA, a Bengaluru tenancy all year; old regime, proofs due by 31-1-2027. */
    private static String renting(String basic, String dearness, String houseRent, String rent) {
        return "{\"op\": \"add\", \"path\": \"/entered/employments/-\", \"value\": {\"id\": \"e1\", \"components\": [{\"code\":"
                + " {\"value\": \"BASIC\"}, \"annualAmount\": " + money(basic) + "}, {\"code\": {\"value\":"
                + " \"DEARNESS_ALLOWANCE\"}, \"annualAmount\": " + money(dearness) + "}, {\"code\": {\"value\": \"HRA\"},"
                + " \"annualAmount\": " + money(houseRent) + "}], \"termsIncludeDearnessAllowance\": true, \"employerKind\":"
                + " \"OTHER\", \"dearnessAllowanceCountsForRetirement\": false, \"companyEmployer\": null}}, {\"op\":"
                + " \"add\", \"path\": \"/entered/tenancies/-\", \"value\": {\"occupied\": {\"from\": \"2026-04-01\","
                + " \"to\": \"2027-03-31\"}, \"location\": \"BENGALURU\", \"ownedByAssessee\": false, \"rentPaid\": "
                + money(rent) + "}}, " + oldRegimeDueBy("");
    }

    /** BASIC 12,00,000 and a house let for 1,20,000 with a loan's interest of 1,50,000, the loss told on 1-8-2026. */
    private static String letting() {
        return "{\"op\": \"add\", \"path\": \"/entered/employments/-\", \"value\": {\"id\": \"e1\", \"components\": [{\"code\":"
                + " {\"value\": \"BASIC\"}, \"annualAmount\": " + money("1200000") + "}], \"termsIncludeDearnessAllowance\":"
                + " false, \"employerKind\": \"OTHER\", \"dearnessAllowanceCountsForRetirement\": false,"
                + " \"companyEmployer\": null}}, {\"op\": \"add\", \"path\": \"/entered/houseProperties/-\", \"value\":"
                + " {\"occupancy\": \"LET\", \"expectedLettingValue\": " + money("120000") + ", \"rentReceivable\": "
                + money("120000") + ", \"unrealisedRent\": " + money("0") + ", \"vacantPartOfYear\": false,"
                + " \"localTaxesPaid\": " + money("0") + ", \"ownershipShare\": {\"fraction\": 1}, \"arrearsReceived\": "
                + money("0") + ", \"acquiredOrConstructedOn\": \"2020-04-01\", \"loans\": [{\"use\":"
                + " \"ACQUISITION_OR_CONSTRUCTION\", \"borrowedOn\": \"2020-01-15\", \"interestPayable\": " + money("150000")
                + ", \"preConstructionInterest\": " + money("0") + ", \"interestDeductedUnderChapterEight\": " + money("0")
                + ", \"lenderCertificateHeld\": true, \"payableOutsideIndiaUntaxed\": false}]}}, "
                + oldRegimeDueBy(", \"particulars\": [{\"furnishedOn\": \"2026-08-01\", \"kinds\": [\"HOUSE_PROPERTY_LOSS\"],"
                + " \"taxDeducted\": " + money("0") + ", \"taxCollected\": " + money("0") + "}]");
    }

    private static String oldRegimeDueBy(String more) {
        return "{\"op\": \"add\", \"path\": \"/employerYears\", \"value\": [{\"employmentId\": \"e1\", \"employerRegime\":"
                + " {\"value\": \"FIRST_SCHEDULE_RATES\"}, \"proofsDueBy\": \"2027-01-31\"" + more + "}]}";
    }

    /** BASIC 12,00,000, tuition 1,50,000, and the employer deducting under the old regime with {@code proofsDueBy}. */
    private static String facts(Optional<String> proofsDueBy) {
        String cutOff = proofsDueBy.map(day -> ", \"proofsDueBy\": \"" + day + "\"").orElse("");
        return "{\"op\": \"add\", \"path\": \"/entered/employments/-\", \"value\": {\"id\": \"e1\", \"components\": [{\"code\":"
                + " {\"value\": \"BASIC\"}, \"annualAmount\": " + money("1200000") + "}], \"termsIncludeDearnessAllowance\":"
                + " false, \"employerKind\": \"OTHER\", \"dearnessAllowanceCountsForRetirement\": false,"
                + " \"companyEmployer\": null}}, {\"op\": \"add\", \"path\": \"/entered/qualifyingPayments/-\", \"value\":"
                + " {\"code\": {\"value\": \"TUITION_FEES\"}, \"amount\": " + money("150000") + "}}, {\"op\": \"add\","
                + " \"path\": \"/employerYears\", \"value\": [{\"employmentId\": \"e1\", \"employerRegime\": {\"value\":"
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
        ResponseEntity<String> projection = call("/drafts/" + draftId + "/tds-projection?employmentId=e1");
        assertThat(projection.getStatusCode()).as(projection.getBody()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(projection.getBody());
    }

    private BigDecimal estimateOn(String draftId, String day) {
        ResponseEntity<String> estimate = call("/drafts/" + draftId + "/employer-estimate?employmentId=e1&asOf=" + day);
        assertThat(estimate.getStatusCode()).as(estimate.getBody()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(estimate.getBody()).at("/deductibleForYear/amountInRupees").decimalValue();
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
                 "residentialStatus": "RESIDENT"}""", null);
        String profileId = taxpayerProfileRepository.findAll().getFirst().getId();
        exchange(HttpMethod.POST, "/profiles/" + profileId + "/workspaces/2026/drafts", "{\"label\": \"Mine\"}", null);
        String draftId = filingDraftRepository.findAll().getFirst().getId();
        ResponseEntity<String> saved = exchange(HttpMethod.PATCH, "/drafts/" + draftId, patch, "\"rev-0\"");
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        return draftId;
    }
}
