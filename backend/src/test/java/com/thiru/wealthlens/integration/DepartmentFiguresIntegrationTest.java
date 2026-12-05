package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxplanning.documents.ingest.ExtractedField;
import com.thiru.wealthlens.taxplanning.documents.ingest.ExtractedValue;
import com.thiru.wealthlens.taxplanning.documents.ingest.ParseAttempt;
import com.thiru.wealthlens.taxplanning.documents.ingest.ParseOutcome;
import com.thiru.wealthlens.taxplanning.documents.ingest.ParserRun;
import com.thiru.wealthlens.taxplanning.documents.store.StoredDocument;
import com.thiru.wealthlens.taxplanning.documents.store.StoredDocumentRepository;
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
 * W-455c1: the confirmed Annual Information Statement (Form No. 168) read beside a draft on the real endpoint through upload,
 * confirm, and read.
 */
class DepartmentFiguresIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "owner@example.com";
    private static final String STRANGER = "stranger@example.com";
    private static final String PAN = "ABCDE1234F";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private TaxpayerProfileRepository taxpayerProfileRepository;

    @Autowired
    private FilingDraftRepository filingDraftRepository;

    @Autowired
    private StoredDocumentRepository storedDocumentRepository;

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

    private ResponseEntity<String> call(HttpMethod method, String caller, String path, String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(caller));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return client().exchange(URI.create("http://localhost:" + RestAssured.port + "/api/v1/me/tax" + path), method,
                new HttpEntity<>(body, headers), String.class);
    }

    private ResponseEntity<String> uploadAis(String caller, int taxYear) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(caller));
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(TestPdfs.pages(2)) {
            @Override
            public String getFilename() {
                return "ais-2026-27.pdf";
            }
        });
        form.add("profileId", profileId);
        form.add("taxYear", String.valueOf(taxYear));
        form.add("documentType", "FORM_168");
        return client().exchange(URI.create("http://localhost:" + RestAssured.port + "/api/v1/me/tax/documents"), HttpMethod.POST,
                new HttpEntity<>(form, headers), String.class);
    }

    @BeforeEach
    void aDraft() {
        call(HttpMethod.POST, OWNER, "/profiles", """
                {"name": "Self", "pan": "%s", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT", "holdsPortfolio": false}""".formatted(PAN));
        profileId = taxpayerProfileRepository.findAll().getFirst().getId();
        call(HttpMethod.POST, OWNER, "/profiles/" + profileId + "/workspaces/2026/drafts", "{\"label\": \"Mine\"}");
        draftId = filingDraftRepository.findAll().getFirst().getId();
    }

    @Test
    void departmentFigures_whenNoAisConfirmed_returnsEmptyItemsAndNoStatement() {
        // When
        ResponseEntity<String> response = call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/department-figures", null);

        // Then
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode body = JSON.readTree(response.getBody());
        assertThat(body.get("draftId").asString()).isEqualTo(draftId);
        assertThat(body.get("taxYear").asString()).isEqualTo("2026-27");
        assertThat(body.get("statement").isNull()).isTrue();
        assertThat(body.get("items")).isEmpty();
    }

    private static Map<String, ExtractedValue> twoItemsReading() {
        Map<String, ExtractedValue> values = new LinkedHashMap<>();
        values.put("partA.pan", new ExtractedValue.TextRead(PAN));
        values.put("partB1.item1.category", new ExtractedValue.TextRead("Salary"));
        values.put("partB1.item1.row1.informationCode", new ExtractedValue.TextRead("TDS-392"));
        values.put("partB1.item1.row1.informationDescription", new ExtractedValue.TextRead("Salary received (Section 392)"));
        values.put("partB1.item1.row1.informationSource", new ExtractedValue.TextRead("ACME LIMITED (MUMA12345B)"));
        values.put("partB1.item1.row1.count", new ExtractedValue.TextRead("2"));
        values.put("partB1.item1.row1.amount", new ExtractedValue.MoneyRead(Money.of("2400000")));
        values.put("partB1.item1.detail.row1.status", new ExtractedValue.TextRead("Active"));
        values.put("partB1.item1.detail.row2.status", new ExtractedValue.TextRead("Inactive"));
        values.put("partB2.item1.row1.informationCode", new ExtractedValue.TextRead("SFT-2518(Pur)"));
        values.put("partB2.item1.row1.informationDescription", new ExtractedValue.TextRead("Purchase of mutual funds (SFT - 2518)"));
        values.put("partB2.item1.row1.informationSource", new ExtractedValue.TextRead("FUND HOUSE (PNEA12345C)"));
        values.put("partB2.item1.row1.count", new ExtractedValue.TextRead("1"));
        values.put("partB2.item1.row1.amount", new ExtractedValue.MoneyRead(Money.of("50000")));
        return values;
    }

    @Test
    void departmentFigures_afterUploadAndConfirm_returnsItemsInactiveRowsAndAccessRecord() {
        // Given — upload Form No. 168 for TY 2026-27, store a parse attempt, confirm it via the endpoint
        ResponseEntity<String> uploaded = uploadAis(OWNER, 2026);
        assertThat(uploaded.getStatusCode()).as(uploaded.getBody()).isEqualTo(HttpStatus.OK);
        String documentId = JSON.readTree(uploaded.getBody()).get("documentId").asString();
        StoredDocument stored = storedDocumentRepository.findById(documentId).orElseThrow();
        stored.setUploadedAt(LocalDateTime.parse("2026-12-05T10:00:00"));
        storedDocumentRepository.save(stored);

        Map<String, ExtractedValue> values = twoItemsReading();
        List<ExtractedField> fields = new ArrayList<>();
        values.forEach((path, value) -> fields.add(new ExtractedField(path, Optional.of("printed"), Optional.of(value), 0.9,
                Optional.empty(), Optional.empty())));
        String attemptId = "attempt-ais-1";
        LocalDateTime started = LocalDateTime.parse("2026-12-05T10:01:00");
        storedParseAttemptRepository.save(StoredParseAttempt.of(new ParseAttempt(attemptId, documentId,
                new ParserRun("form-168", "1", started, started.plusMinutes(1)), ParseOutcome.SUCCESS, fields, List.of(),
                List.of())));

        ResponseEntity<String> confirmed = call(HttpMethod.POST, OWNER, "/documents/" + documentId + "/confirm",
                JSON.writeValueAsString(Map.of("attemptId", attemptId, "accepted", List.copyOf(values.keySet()),
                        "corrected", Map.of(), "rejected", List.of())));
        assertThat(confirmed.getStatusCode()).as(confirmed.getBody()).isEqualTo(HttpStatus.OK);

        // When
        ResponseEntity<String> response = call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/department-figures", null);

        // Then
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode body = JSON.readTree(response.getBody());
        assertThat(body.get("statement").get("documentId").asString()).isEqualTo(documentId);
        assertThat(body.get("statement").get("uploadedOn").asString()).isEqualTo("2026-12-05");
        assertThat(body.get("statement").get("uploadedBeforeYearEnded").asBoolean()).isTrue();
        assertThat(body.get("statement").get("note").asString()).contains("rule 245(1)").contains("ninety days");

        JsonNode items = body.get("items");
        assertThat(items).hasSize(2);
        assertThat(items.get(0).get("part").asString()).isEqualTo("partB1");
        assertThat(items.get(0).get("category").asString()).isEqualTo("Salary");
        assertThat(items.get(0).get("informationCode").asString()).isEqualTo("TDS-392");
        assertThat(items.get(0).get("amount").get("amountInRupees").decimalValue()).isEqualByComparingTo(new BigDecimal("2400000"));
        assertThat(items.get(0).get("inactiveRows").asInt()).isEqualTo(1);
        assertThat(items.get(1).get("part").asString()).isEqualTo("partB2");
        assertThat(items.get(1).get("informationCode").asString()).isEqualTo("SFT-2518(Pur)");
        assertThat(items.get(1).get("amount").get("amountInRupees").decimalValue()).isEqualByComparingTo(new BigDecimal("50000"));
        assertThat(items.get(1).get("inactiveRows").asInt()).isEqualTo(0);

        List<AccessRecord> reads = StreamSupport.stream(accessRecordRepository.findAll().spliterator(), false)
                .filter(record -> record.getSubject() == ReadSubject.DOCUMENT && documentId.equals(record.getSubjectId()))
                .toList();
        assertThat(reads).isNotEmpty();
    }

    @Test
    void departmentFigures_whenCalledByStranger_refuses() {
        // When
        ResponseEntity<String> response = call(HttpMethod.GET, STRANGER, "/drafts/" + draftId + "/department-figures", null);

        // Then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
