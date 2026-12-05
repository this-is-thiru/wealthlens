package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxplanning.documents.ingest.ExtractedField;
import com.thiru.wealthlens.taxplanning.documents.ingest.ExtractedValue;
import com.thiru.wealthlens.taxplanning.documents.ingest.ParseAttempt;
import com.thiru.wealthlens.taxplanning.documents.ingest.ParseOutcome;
import com.thiru.wealthlens.taxplanning.documents.ingest.ParserRun;
import com.thiru.wealthlens.taxplanning.documents.store.StoredParseAttempt;
import com.thiru.wealthlens.taxplanning.documents.store.StoredParseAttemptRepository;
import com.thiru.wealthlens.taxplanning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.taxplanning.protection.AccessRecord;
import com.thiru.wealthlens.taxplanning.protection.AccessRecordRepository;
import com.thiru.wealthlens.taxplanning.protection.ReadSubject;
import com.thiru.wealthlens.taxplanning.workspace.FilingDraftRepository;
import com.thiru.wealthlens.testsupport.TestPdfs;
import io.restassured.RestAssured;
import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W-324 (F33.2): omitted income from a confirmed AIS surfaces as {@code RAISES} items in completeness and on onboarding step 5,
 * measured by a second engine run and ranked beside {@code REDUCES} rooms.
 */
class DraftCompletenessOmittedIncomeIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "owner@example.com";
    private static final String PAN = "ABCDE1234F";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private TaxpayerProfileRepository taxpayerProfileRepository;

    @Autowired
    private FilingDraftRepository filingDraftRepository;

    @Autowired
    private StoredParseAttemptRepository storedParseAttemptRepository;

    @Autowired
    private AccessRecordRepository accessRecordRepository;

    private String profileId;
    private String draftId;

    private static RestTemplate client() {
        RestTemplate client = new RestTemplate(new JdkClientHttpRequestFactory());
        client.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        return client;
    }

    private ResponseEntity<String> call(HttpMethod method, String path, String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(OWNER));
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (method == HttpMethod.PATCH) {
            headers.set(HttpHeaders.IF_MATCH, "\"rev-0\"");
        }
        return client().exchange(URI.create("http://localhost:" + RestAssured.port + "/api/v1/me/tax" + path), method,
                new HttpEntity<>(body, headers), String.class);
    }

    private String uploadAndConfirmAis() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(OWNER));
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(TestPdfs.pages(2)) {
            @Override
            public String getFilename() {
                return "ais-2026-27.pdf";
            }
        });
        form.add("profileId", profileId);
        form.add("taxYear", "2026");
        form.add("documentType", "FORM_168");
        ResponseEntity<String> uploaded = client().exchange(
                URI.create("http://localhost:" + RestAssured.port + "/api/v1/me/tax/documents"), HttpMethod.POST,
                new HttpEntity<>(form, headers), String.class);
        assertThat(uploaded.getStatusCode()).as(uploaded.getBody()).isEqualTo(HttpStatus.OK);
        String documentId = JSON.readTree(uploaded.getBody()).get("documentId").asString();

        Map<String, ExtractedValue> values = new LinkedHashMap<>();
        values.put("partA.pan", new ExtractedValue.TextRead(PAN));
        values.put("partB1.item1.category", new ExtractedValue.TextRead("Dividend"));
        values.put("partB1.item1.row1.informationCode", new ExtractedValue.TextRead("TDS-393(1)[Table: S.No. 7]"));
        values.put("partB1.item1.row1.amount", new ExtractedValue.MoneyRead(Money.of("10000")));
        values.put("partB2.item1.category", new ExtractedValue.TextRead("Interest from savings bank"));
        values.put("partB2.item1.row1.informationCode", new ExtractedValue.TextRead("SFT-SAVINGS"));
        values.put("partB2.item1.row1.amount", new ExtractedValue.MoneyRead(Money.of("20000")));
        List<ExtractedField> fields = new ArrayList<>();
        values.forEach((path, value) -> fields.add(new ExtractedField(path, Optional.of("printed"), Optional.of(value), 0.9,
                Optional.empty(), Optional.empty())));
        LocalDateTime started = LocalDateTime.parse("2026-12-05T10:01:00");
        storedParseAttemptRepository.save(StoredParseAttempt.of(new ParseAttempt("attempt-ais-w324", documentId,
                new ParserRun("form-168", "1", started, started.plusMinutes(1)), ParseOutcome.SUCCESS, fields, List.of(),
                List.of())));
        ResponseEntity<String> confirmed = call(HttpMethod.POST, "/documents/" + documentId + "/confirm",
                JSON.writeValueAsString(Map.of("attemptId", "attempt-ais-w324", "accepted", List.copyOf(values.keySet()),
                        "corrected", Map.of(), "rejected", List.of())));
        assertThat(confirmed.getStatusCode()).as(confirmed.getBody()).isEqualTo(HttpStatus.OK);
        return documentId;
    }

    @BeforeEach
    void oldRegimeDraft() {
        call(HttpMethod.POST, "/profiles", """
                {"name": "Self", "pan": "%s", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT", "holdsPortfolio": false}""".formatted(PAN));
        profileId = taxpayerProfileRepository.findAll().getFirst().getId();
        call(HttpMethod.POST, "/profiles/" + profileId + "/workspaces/2026/drafts", "{\"label\": \"Mine\"}");
        draftId = filingDraftRepository.findAll().getFirst().getId();
        ResponseEntity<String> patched = call(HttpMethod.PATCH, "/drafts/" + draftId, """
                [{"op": "add", "path": "/entered/employments/-", "value": {
                   "components": [
                     {"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 1000000}},
                     {"code": {"value": "HRA"}, "annualAmount": {"amountInRupees": 400000}}
                   ],
                   "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
                   "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}},
                 {"op": "replace", "path": "/filing/dueDate", "value": "2027-07-31"}]""");
        assertThat(patched.getStatusCode()).as(patched.getBody()).isEqualTo(HttpStatus.OK);
        call(HttpMethod.POST, "/drafts/" + draftId + "/status", "{\"status\": \"READY\"}");
        call(HttpMethod.POST, "/drafts/" + draftId + "/status",
                "{\"status\": \"ACTED_ON\", \"regimeCode\": \"FIRST_SCHEDULE_RATES\"}");
    }

    @Test
    void completenessAndOnboarding_whenAisConfirmsOmittedIncome_surfacesRaisesItemsRankedByWorth() {
        // Given
        String documentId = uploadAndConfirmAis();

        // When
        ResponseEntity<String> compResponse = call(HttpMethod.GET, "/drafts/" + draftId + "/completeness", null);
        ResponseEntity<String> onbResponse = call(HttpMethod.GET, "/drafts/" + draftId + "/onboarding", null);

        // Then — 4 REDUCES rooms (1,19,600; 46,800; 15,600; 7,800) + 2 RAISES items (3,120 each): top 5 + 1 in others
        assertThat(compResponse.getStatusCode()).as(compResponse.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode comp = JSON.readTree(compResponse.getBody());
        assertThat(comp.get("top")).hasSize(5);
        assertThat(comp.at("/top/4/direction").asString()).isEqualTo("RAISES");
        assertThat(comp.at("/top/4/rule").asString()).isEqualTo("OS-DIVIDEND");
        assertThat(comp.at("/top/4/worth/amountInRupees").decimalValue()).isEqualByComparingTo(new BigDecimal("3120"));
        assertThat(comp.get("others")).hasSize(1);
        assertThat(comp.at("/others/0/direction").asString()).isEqualTo("RAISES");
        assertThat(comp.at("/others/0/rule").asString()).isEqualTo("OS-INTEREST");
        assertThat(comp.at("/others/0/worth/amountInRupees").decimalValue()).isEqualByComparingTo(new BigDecimal("3120"));

        assertThat(onbResponse.getStatusCode()).as(onbResponse.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode step5 = JSON.readTree(onbResponse.getBody()).at("/steps/4");
        assertThat(step5.get("step").asString()).isEqualTo("OTHER_INCOME_AND_PROPERTY");
        assertThat(step5.get("items")).hasSize(2);
        assertThat(step5.get("notMeasured").isNull()).isTrue();

        List<AccessRecord> reads = StreamSupport.stream(accessRecordRepository.findAll().spliterator(), false)
                .filter(record -> record.getSubject() == ReadSubject.DOCUMENT && documentId.equals(record.getSubjectId()))
                .toList();
        assertThat(reads).isNotEmpty();
    }
}
