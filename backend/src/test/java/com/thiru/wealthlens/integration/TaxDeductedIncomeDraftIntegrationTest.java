package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.taxplanning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.taxplanning.workspace.FilingDraftRepository;
import io.restassured.RestAssured;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
 * Income entered with the tax deducted from it, in a draft over HTTP and priced by the shipped pipeline (W-089d, D-1552).
 * {@code DraftComputationIntegrationTest} is at the file-length limit, so the case and the helpers it needs stand here.
 * Computed on the same fixed day, 6-11-2026.
 */
class TaxDeductedIncomeDraftIntegrationTest extends AbstractIntegrationTest {

    /** The day every computation here is made on. */
    @TestConfiguration
    static class FixedDay {

        @Bean
        @Primary
        Clock fixedDay() {
            return Clock.fixed(Instant.parse("2026-11-06T06:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    private static final String OWNER = "computer@example.com";
    private static final String REGIME = "{\"regime\": \"NEW_TAX_REGIME\"}";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ENTRIES = """
            [{"op": "add", "path": "/entered/employments/-", "value": {
              "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 175000}}],
              "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
              "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}},
             {"op": "replace", "path": "/filing/dueDate", "value": "2027-07-31"}]""";

    @Autowired
    private TaxpayerProfileRepository taxpayerProfileRepository;

    @Autowired
    private FilingDraftRepository filingDraftRepository;

    @ParameterizedTest(name = "{0} received, {1} of tax deducted: {2}")
    @CsvSource({"90000, 10000, 530400", "100000, 0, 530400", "90000, 0, 527280"})
    void compute_whenTaxWasDeductedFromInterest_chargesTheAmountBeforeTax(String received, String deducted, String bill) {
        // Given — salary leaving 1,00,000, other interest of 29,00,000 and this item (2025 s.396(a); W-089d). At 31,00,000 the
        // TY 2026-27 slabs give 20,000 + 40,000 + 60,000 + 80,000 + 1,00,000 + 30 % of 7,00,000 = 5,10,000, cess 20,400;
        // the 10,000 left out is 3,000 and 120 less
        String draftId = draft();
        String entries = "[" + interestItem("2900000", "0") + ", " + interestItem(received, deducted) + "]";

        // When
        ResponseEntity<String> saved = call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId, entries, "\"rev-1\"");

        // Then
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(rupees(compute(draftId), "bill")).isEqualByComparingTo(bill);
    }

    private static String interestItem(String received, String taxDeducted) {
        return "{\"op\": \"add\", \"path\": \"/entered/otherSourceItems/-\", \"value\": {\"kind\": \"OTHER_INTEREST\","
                + " \"received\": " + money(received) + ", \"bankerCommission\": " + money("0") + ", \"interestExpense\": "
                + money("0") + ", \"otherExpenditure\": " + money("0") + ", \"payableOutsideIndiaUntaxed\": false,"
                + " \"taxDeducted\": " + money(taxDeducted) + "}}";
    }

    private ResponseEntity<String> call(HttpMethod method, String caller, String path, String body, String ifMatch) {
        RestTemplate client = new RestTemplate(new JdkClientHttpRequestFactory());
        client.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(caller));
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (ifMatch != null) {
            headers.set(HttpHeaders.IF_MATCH, ifMatch);
        }
        return client.exchange(URI.create("http://localhost:" + RestAssured.port + "/api/v1/me/tax" + path), method,
                new HttpEntity<>(body, headers), String.class);
    }

    /** A profile and its empty draft for TY 2026-27; the draft's id. */
    private String blankDraft() {
        call(HttpMethod.POST, OWNER, "/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT", "accountHolderId": null}""", null);
        String profileId = taxpayerProfileRepository.findAll().getFirst().getId();
        call(HttpMethod.POST, OWNER, "/profiles/" + profileId + "/workspaces/2026/drafts", "{\"label\": \"Mine\"}", null);
        return filingDraftRepository.findAll().getFirst().getId();
    }

    private String draft() {
        String draftId = blankDraft();
        ResponseEntity<String> saved = call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId, ENTRIES,
                "\"rev-0\"");
        assertThat(saved.getStatusCode()).isEqualTo(HttpStatus.OK);
        return draftId;
    }

    private JsonNode compute(String draftId) {
        ResponseEntity<String> computed = call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/compute", REGIME, null);
        assertThat(computed.getStatusCode()).as(computed.getBody()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(computed.getBody());
    }

    private static String money(String rupees) {
        return "{\"amountInRupees\": " + rupees + "}";
    }

    private static BigDecimal rupees(JsonNode view, String figure) {
        return view.at("/tax/" + figure + "/amountInRupees").decimalValue();
    }
}
