package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.taxplanning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.taxplanning.workspace.FilingDraftRepository;
import io.restassured.RestAssured;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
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
 * One employer's runs projected over HTTP, by the shipped pipeline (W-454c, D-1227): each run still to come is the year's
 * deductible on its day less what was deducted before it, spread over the runs left. TY 2026-27, the new regime (the
 * year's default), a resident under sixty; the year's figures are W-454b1's and W-454b2's, worked again below.
 */
class TdsProjectionIntegrationTest extends AbstractIntegrationTest {

    /** The clock the estimate falls back to; every run here is dated, so it is never read. */
    @TestConfiguration
    static class FixedDay {

        @Bean
        @Primary
        Clock fixedDay() {
            return Clock.fixed(Instant.parse("2026-12-04T06:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    private static final String OWNER = "projection@example.com";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private TaxpayerProfileRepository taxpayerProfileRepository;

    @Autowired
    private FilingDraftRepository filingDraftRepository;

    @Test
    void tdsProjection_whenOtherIncomeIsToldMidYear_spreadsTheRaisedYearOverTheRunsLeft() {
        // Given — BASIC 24,00,000; Apr – Sep deducted 24,375 each (6 × 24,375 = 1,46,250); deposit interest 1,00,000 told
        // on 15-10-2026. 24,25,000 taxable: 20,000 + 40,000 + 60,000 + 80,000 + 1,00,000 + 25,000 at 30 % (7,500) =
        // 3,07,500, cess 12,300 → 3,19,800; (3,19,800 − 1,46,250) ÷ 6 = 28,925
        String draftId = draftWith(employment("2400000", "{\"employmentId\": \"e1\"}"), payslips("4", "9", "24375") + ", "
                + INTEREST + ", " + OTHER_INCOME_TOLD);

        // When
        JsonNode body = projectionOk(draftId);

        // Then
        JsonNode runs = body.at("/runs");
        assertThat(runs.size()).isEqualTo(12);
        assertThat(runs.get(5).at("/source").asString()).isEqualTo("PAYSLIP");
        for (int run = 6; run < 12; run++) {
            assertThat(runs.get(run).at("/source").asString()).isEqualTo("PROJECTED");
            assertThat(runs.get(run).at("/deduction/amountInRupees").decimalValue()).isEqualByComparingTo("28925");
        }
        assertThat(runs.get(6).at("/month").asString()).isEqualTo("2026-10");
        assertThat(runs.get(6).at("/deductedBefore/amountInRupees").decimalValue()).isEqualByComparingTo("146250");
        assertThat(runs.get(6).at("/particularsSince/0/furnishedOn").asString()).isEqualTo("2026-10-15");
        assertThat(body.at("/deducted/amountInRupees").decimalValue()).isEqualByComparingTo("146250");
        assertThat(body.at("/projected/amountInRupees").decimalValue()).isEqualByComparingTo("173550");
        assertThat(body.at("/deductibleForYear/amountInRupees").decimalValue()).isEqualByComparingTo("319800");
    }

    @Test
    void tdsProjection_whenARaiseBecomesKnown_spreadsTheRaisedYearFromThatRun() {
        // Given — reckoned at 18,00,000 until 1-11-2026, then 24,00,000 (2,92,500; worked in EmployerEstimateIntegrationTest);
        // Apr – Oct deducted 12,000 each = 84,000; (2,92,500 − 84,000) ÷ 5 = 41,700
        String draftId = draftWith(employment("2400000", RAISE), payslips("4", "10", "12000"));

        // When
        JsonNode body = projectionOk(draftId);

        // Then
        JsonNode runs = body.at("/runs");
        assertThat(runs.get(6).at("/deductibleForYear/amountInRupees").decimalValue()).isEqualByComparingTo("150800");
        assertThat(runs.get(7).at("/changesKnownSince/0/knownOn").asString()).isEqualTo("2026-11-01");
        for (int run = 7; run < 12; run++) {
            assertThat(runs.get(run).at("/deduction/amountInRupees").decimalValue()).isEqualByComparingTo("41700");
        }
        assertThat(runs.get(7).at("/deductibleForYear/amountInRupees").decimalValue())
                .isEqualByComparingTo(estimateOn(draftId, runs.get(7).at("/on").asString()));
    }

    @Test
    void tdsProjection_whenMoreWasDeductedThanTheYearsFigure_projectsNilUntilTheYearCatchesUp() {
        // Given — the same raise; Apr – Sep deducted 30,000 each = 1,80,000. On 31-10-2026 the year is 1,50,800, below what
        // was deducted: nil. From November: (2,92,500 − 1,80,000) ÷ 5 = 22,500
        String draftId = draftWith(employment("2400000", RAISE), payslips("4", "9", "30000"));

        // When
        JsonNode runs = projectionOk(draftId).at("/runs");

        // Then
        assertThat(runs.get(6).at("/deduction/amountInRupees").decimalValue()).isEqualByComparingTo("0");
        for (int run = 7; run < 12; run++) {
            assertThat(runs.get(run).at("/deduction/amountInRupees").decimalValue()).isEqualByComparingTo("22500");
        }
    }

    @Test
    void tdsProjection_whenThePersonJoinsMidYear_spreadsOverTheMonthsWithTheEmployer() {
        // Given — BASIC 16,87,500, joined 1-9-2026. 16,12,500 taxable: 20,000 + 40,000 + 60,000 + 12,500 at 20 % (2,500) =
        // 1,22,500, cess 4,900 → 1,27,400; Sep – Mar is 7 runs: 18,200 each
        String draftId = draftWith(employment("1687500", "{\"employmentId\": \"e1\", \"joinedOn\": \"2026-09-01\"}"), "");

        // When
        JsonNode body = projectionOk(draftId);

        // Then
        JsonNode runs = body.at("/runs");
        assertThat(runs.size()).isEqualTo(7);
        assertThat(runs.get(0).at("/month").asString()).isEqualTo("2026-09");
        assertThat(runs.get(0).at("/runsLeft").asInt()).isEqualTo(7);
        for (int run = 0; run < 7; run++) {
            assertThat(runs.get(run).at("/deduction/amountInRupees").decimalValue()).isEqualByComparingTo("18200");
        }
        assertThat(body.at("/deductibleForYear/amountInRupees").decimalValue()).isEqualByComparingTo("127400");
    }

    @Test
    void tdsProjection_whenTheEmployerCoversMoreThanTheHolidayItPaid_bearsTheTaxOnTheHolidayOnly() {
        // Given — BASIC 24,00,000 and a holiday paid for, 1,00,000 (Table IV Sl. 2: the expenditure less nil recovered):
        // 25,00,000 less the 75,000 standard deduction = 24,25,000, taxed 3,19,800 as in the first case. The employer covers
        // 1,50,000, cut to the 1,00,000 valued. Rate 3,19,800 ÷ 24,25,000 = 0.131876288660; × 1,00,000 = 13,187.6288660 →
        // 13,187.63 borne. April: (3,19,800 − 13,187.63) ÷ 12 = 3,06,612.37 ÷ 12 = 25,551.03. Borne by run (W-463): 13,187.63 ÷ 12 =
        // 1,098.969… → 1,098.97, the same quotient each run to February; March 13,187.63 − 11 × 1,098.97 = 1,098.96
        String draftId = draftWith(employment("2400000", "{\"employmentId\": \"e1\", \"perquisiteValueCovered\": " + money("150000")
                + "}"), HOLIDAY);

        // When
        JsonNode body = projectionOk(draftId);

        // Then
        assertThat(body.at("/borneByEmployer/amountInRupees").decimalValue()).isEqualByComparingTo("13187.63");
        assertThat(body.at("/runs/0/deduction/amountInRupees").decimalValue()).isEqualByComparingTo("25551.03");
        assertThat(body.at("/runs/0/borneByEmployer/amountInRupees").decimalValue()).isEqualByComparingTo("1098.97");
        assertThat(body.at("/runs/10/borneByEmployer/amountInRupees").decimalValue()).isEqualByComparingTo("1098.97");
        assertThat(body.at("/runs/11/borneByEmployer/amountInRupees").decimalValue()).isEqualByComparingTo("1098.96");
        assertThat(body.at("/projected/amountInRupees").decimalValue()).isEqualByComparingTo("306612.37");
        assertThat(body.at("/deductibleForYear/amountInRupees").decimalValue()).isEqualByComparingTo("319800");
    }

    @Test
    void tdsProjection_whenAnEligibleStartUpAllotsShares_defersTheTaxTheyAdd() {
        // Given — BASIC 24,00,000 and 1,000 shares allotted 1-9-2026 at a merchant banker's 100 each, nothing paid:
        // 1,00,000 (s.17(1)(d), (4)). With them 24,25,000 taxable, 3,19,800 as in the first case; without them 23,25,000:
        // 20,000 + 40,000 + 60,000 + 80,000 + 3,25,000 at 25 % (81,250) = 2,81,250, cess 11,250 → 2,92,500. Deferred
        // 3,19,800 − 2,92,500 = 27,300; April: (3,19,800 − 27,300) ÷ 12 = 24,375
        String draftId = draftWith(employment("2400000", "{\"employmentId\": \"e1\", \"eligibleStartUp\": true}"), SHARES);

        // When
        JsonNode body = projectionOk(draftId);

        // Then
        assertThat(body.at("/startUpTaxDeferred/amountInRupees").decimalValue()).isEqualByComparingTo("27300");
        assertThat(body.at("/runs/0/deduction/amountInRupees").decimalValue()).isEqualByComparingTo("24375");
        assertThat(body.at("/projected/amountInRupees").decimalValue()).isEqualByComparingTo("292500");
        assertThat(body.at("/deferral/taxYearEnds").asString()).isEqualTo("2027-03-31");
        assertThat(body.at("/deferral/dueBy").asString()).isEqualTo("2032-04-14");
        assertThat(body.at("/deferral/dueBecause").asString()).isEqualTo("PERIOD_ENDS");
        assertThat(body.at("/deductibleForYear/amountInRupees").decimalValue()).isEqualByComparingTo("319800");
    }

    @Test
    void tdsProjection_whenTheEmploymentIsNotInTheDraft_answers400() {
        // Given
        String draftId = draftWith(employment("2400000", "{\"employmentId\": \"e1\"}"), "");

        // When
        ResponseEntity<String> refused = call("/drafts/" + draftId + "/tds-projection?employmentId=gone");

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(JSON.readTree(refused.getBody()).at("/detail").asString())
                .isEqualTo("The draft has no employment gone");
    }

    /**
     * W-465: the forecast takes the projection. BASIC 24,00,000, no payslips: 2,92,500 for the year in 12 runs of 24,375
     * (the start-up case's figures without the shares). The draft states 3,00,000 at source, 2,80,000 of it the employer's:
     * the projection replaces that part, so the engine reads 3,00,000 − 2,80,000 + 2,92,500 = 3,12,500; the return's tax is
     * the employer's 2,92,500, so 2,92,500 − 2,92,500 − 20,000 = −20,000, a refund, nothing rounded. No advance tax is
     * owed: tax at source exceeds the tax
     */
    @Test
    void forecast_whenEveryEmploymentHasItsYearAndThePartIsStated_takesTheProjectedPart() {
        // Given
        String draftId = draftWith(employment("2400000", "{\"employmentId\": \"e1\"}"), filing(true));

        // When
        JsonNode forecast = forecastOk(draftId);

        // Then
        assertThat(forecast.at("/byEmployer/amountInRupees").decimalValue()).isEqualByComparingTo("292500");
        assertThat(forecast.at("/byEmployerBasis").asString()).isEqualTo("PROJECTED");
        assertThat(forecast.at("/byEmployment/0/employmentId").asString()).isEqualTo("e1");
        assertThat(forecast.at("/byEmployment/0/amount/amountInRupees").decimalValue()).isEqualByComparingTo("292500");
        assertThat(forecast.at("/otherCredits/amountInRupees").decimalValue()).isEqualByComparingTo("20000");
        assertThat(forecast.at("/rounding/amountInRupees").decimalValue()).isEqualByComparingTo("0");
        assertThat(forecast.at("/net/amountInRupees").decimalValue()).isEqualByComparingTo("-20000");
        assertThat(forecast.at("/settlement").asString()).isEqualTo("REFUND_AFTER_FILING");
        assertThat(forecast.at("/notIncluded").toString()).contains("runs still to come are projected");
    }

    /** The same draft without the employer's part stated: 2,92,500 − 3,00,000 = −7,500, all of it other credits. */
    @Test
    void forecast_whenThePartIsNotStated_keepsTheTaxAtSourceAsEntered() {
        // Given
        String draftId = draftWith(employment("2400000", "{\"employmentId\": \"e1\"}"), filing(false));

        // When
        JsonNode forecast = forecastOk(draftId);

        // Then
        assertThat(forecast.at("/byEmployer").isMissingNode() || forecast.at("/byEmployer").isNull()).isTrue();
        assertThat(forecast.at("/byEmployment").size()).isZero();
        assertThat(forecast.at("/otherCredits/amountInRupees").decimalValue()).isEqualByComparingTo("300000");
        assertThat(forecast.at("/net/amountInRupees").decimalValue()).isEqualByComparingTo("-7500");
        assertThat(forecast.at("/notIncluded").toString()).contains("/filing/ofWhichByEmployer");
    }

    private static String filing(boolean employersPartStated) {
        return "{\"op\": \"replace\", \"path\": \"/filing/dueDate\", \"value\": \"2027-07-31\"}, {\"op\": \"replace\","
                + " \"path\": \"/filing/taxAtSource\", \"value\": " + money("300000") + "}"
                + (employersPartStated ? ", {\"op\": \"replace\", \"path\": \"/filing/ofWhichByEmployer\", \"value\": "
                + money("280000") + "}" : "");
    }

    private JsonNode forecastOk(String draftId) {
        ResponseEntity<String> forecast = call("/drafts/" + draftId + "/forecast");
        assertThat(forecast.getStatusCode()).as(forecast.getBody()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(forecast.getBody());
    }

    private static final String RAISE = "{\"employmentId\": \"e1\", \"changes\": [{\"knownOn\": \"2026-11-01\", \"code\":"
            + " {\"value\": \"BASIC\"}, \"annualAmountBefore\": {\"amountInRupees\": 1800000}}]}";

    private static final String INTEREST = "{\"op\": \"add\", \"path\": \"/entered/otherSourceItems/-\", \"value\":"
            + " {\"kind\": \"DEPOSIT_INTEREST\", \"received\": " + money("100000") + ", \"bankerCommission\": " + money("0")
            + ", \"interestExpense\": " + money("0") + ", \"otherExpenditure\": " + money("0")
            + ", \"payableOutsideIndiaUntaxed\": false}}";

    private static final String HOLIDAY = "{\"op\": \"add\", \"path\": \"/entered/expenseBenefits/-\", \"value\":"
            + " {\"employmentId\": \"e1\", \"kind\": \"HOLIDAY\", \"amount\": " + money("100000") + ", \"recovered\": " + money("0")
            + ", \"officialUse\": {\"journeysAndCertificateKept\": false, \"higherOfficialUse\": null},"
            + " \"whollyForWork\": false, \"healthClubUniformForAll\": false}}";

    private static final String SHARES = "{\"op\": \"add\", \"path\": \"/entered/shareAllotments/-\", \"value\":"
            + " {\"employmentId\": \"e1\", \"allottedOn\": \"2026-09-01\", \"exercisedOn\": \"2026-09-01\", \"units\": 1000,"
            + " \"pricePaidPerUnit\": " + money("0") + ", \"basis\": {\"@type\": \"MerchantBankerValue\", \"valuePerUnit\": "
            + money("100") + ", \"specifiedDate\": \"2026-09-01\"}}}";

    private static final String OTHER_INCOME_TOLD = "{\"op\": \"add\", \"path\": \"/employerYears/0/particulars\","
            + " \"value\": [{\"furnishedOn\": \"2026-10-15\", \"kinds\": [\"OTHER_HEAD_INCOME\"], \"taxDeducted\": "
            + money("0") + ", \"taxCollected\": " + money("0") + "}]}";

    /** One employment paying BASIC {@code basic} for the year, with its employer's year. */
    private static String employment(String basic, String employerYear) {
        return "{\"op\": \"add\", \"path\": \"/entered/employments/-\", \"value\": {\"id\": \"e1\", \"components\": [{\"code\":"
                + " {\"value\": \"BASIC\"}, \"annualAmount\": " + money(basic) + "}], \"termsIncludeDearnessAllowance\":"
                + " false, \"employerKind\": \"OTHER\", \"dearnessAllowanceCountsForRetirement\": false,"
                + " \"companyEmployer\": null}}, {\"op\": \"add\", \"path\": \"/employerYears\", \"value\": ["
                + employerYear + "]}";
    }

    /** A payslip at each month's end from month {@code from} to {@code to} of 2026, each deducting {@code each}. */
    private static String payslips(String from, String to, String each) {
        StringBuilder slips = new StringBuilder();
        for (int month = Integer.parseInt(from); month <= Integer.parseInt(to); month++) {
            slips.append(slips.isEmpty() ? "" : ", ").append("{\"paidOn\": \"")
                    .append(YearMonth.of(2026, month).atEndOfMonth()).append("\", \"taxDeducted\": ")
                    .append(money(each)).append('}');
        }
        return "{\"op\": \"add\", \"path\": \"/employerYears/0/payslips\", \"value\": [" + slips + "]}";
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

    private String estimateOn(String draftId, String day) {
        ResponseEntity<String> estimate = call("/drafts/" + draftId + "/employer-estimate?employmentId=e1&asOf=" + day);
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
                 "residentialStatus": "RESIDENT"}""", null);
        String profileId = taxpayerProfileRepository.findAll().getFirst().getId();
        exchange(HttpMethod.POST, "/profiles/" + profileId + "/workspaces/2026/drafts", "{\"label\": \"Mine\"}", null);
        String draftId = filingDraftRepository.findAll().getFirst().getId();
        ResponseEntity<String> saved = exchange(HttpMethod.PATCH, "/drafts/" + draftId, patch, "\"rev-0\"");
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        return draftId;
    }
}
