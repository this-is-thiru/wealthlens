package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.documents.ingest.DocumentType;
import com.thiru.wealthlens.tax.planning.documents.ingest.ExtractedField;
import com.thiru.wealthlens.tax.planning.documents.ingest.ExtractedValue;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParseAttempt;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParseOutcome;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParserRun;
import com.thiru.wealthlens.tax.planning.documents.store.StoredDocument;
import com.thiru.wealthlens.tax.planning.documents.store.StoredDocumentRepository;
import com.thiru.wealthlens.tax.planning.documents.store.StoredParseAttempt;
import com.thiru.wealthlens.tax.planning.documents.store.StoredParseAttemptRepository;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.tax.planning.protection.AccessRecord;
import com.thiru.wealthlens.tax.planning.protection.AccessRecordRepository;
import com.thiru.wealthlens.tax.planning.protection.ReadSubject;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraftRepository;
import com.thiru.wealthlens.testsupport.TestPdfs;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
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
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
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

    private ResponseEntity<String> call(HttpMethod method, String caller, String path, String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(caller));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return exchange(URI.create(serverUrl + "/api/v1/me/tax" + path), method,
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
        return exchange(URI.create(serverUrl + "/api/v1/me/tax/documents"), HttpMethod.POST,
                new HttpEntity<>(form, headers), String.class);
    }

    @BeforeEach
    void aDraft() {
        call(HttpMethod.POST, OWNER, "/profiles", """
                {"name": "Self", "pan": "%s", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT"}""".formatted(PAN));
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

    @Test
    void departmentFigures_whenTracesAndForm130Confirmed_reconcilesYearAndEmployerCredits() {
        // Given — draft with /filing/taxAtSource = 2,40,000
        HttpHeaders patchHeaders = new HttpHeaders();
        patchHeaders.setBearerAuth(generateToken(OWNER));
        patchHeaders.setContentType(MediaType.APPLICATION_JSON);
        patchHeaders.set(HttpHeaders.IF_MATCH, "\"rev-0\"");
        ResponseEntity<String> patched = exchange(
                URI.create(serverUrl + "/api/v1/me/tax/drafts/" + draftId), HttpMethod.PATCH,
                new HttpEntity<>("[{\"op\":\"replace\",\"path\":\"/filing/taxAtSource\",\"value\":{\"amountInRupees\":240000}}]",
                        patchHeaders), String.class);
        assertThat(patched.getStatusCode()).as(patched.getBody()).isEqualTo(HttpStatus.OK);

        // Confirm a TRACES statement (uploaded after year-end) with MUMA12345B s.392 = 2,40,000 (F)
        byte[] tracesText = "^Annual Tax Statement^\n".getBytes(StandardCharsets.UTF_8);
        String tracesId = uploadDoc(tracesText, "TRACES_STATEMENT", "traces.txt");
        StoredDocument tracesDoc = storedDocumentRepository.findById(tracesId).orElseThrow();
        tracesDoc.setUploadedAt(LocalDateTime.parse("2027-05-01T10:00:00"));
        storedDocumentRepository.save(tracesDoc);
        confirmFields(tracesId, "att-traces-1", "traces-statement", Map.of(
                "partA.pan", new ExtractedValue.TextRead(PAN),
                "partI.deductor1.tanOfDeductor", new ExtractedValue.TextRead("MUMA12345B"),
                "partI.deductor1.totalTaxDeducted", new ExtractedValue.MoneyRead(Money.of("240000")),
                "partI.deductor1.totalTdsDeposited", new ExtractedValue.MoneyRead(Money.of("240000")),
                "partI.deductor1.row1.sectionCode", new ExtractedValue.TextRead("1002"),
                "partI.deductor1.row1.statusOfBooking", new ExtractedValue.TextRead("F"),
                "partI.deductor1.row1.taxDeducted", new ExtractedValue.MoneyRead(Money.of("240000")),
                "partI.deductor1.row1.tdsDeposited", new ExtractedValue.MoneyRead(Money.of("240000"))));

        // Confirm a Form No. 130 for MUMA12345B with Part B tax deducted = 2,40,000
        String f130Id = uploadDoc(TestPdfs.pages(2), "FORM_130", "form130.pdf");
        confirmFields(f130Id, "att-f130-1", "form-130", Map.of(
                "partA.employee.pan", new ExtractedValue.TextRead(PAN),
                "partA.employer.tan", new ExtractedValue.TextRead("MUMA12345B"),
                "partB.summary.total.taxDeducted", new ExtractedValue.MoneyRead(Money.of("240000"))));

        // When
        ResponseEntity<String> response = call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/department-figures", null);

        // Then
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode credits = JSON.readTree(response.getBody()).get("credits");
        assertThat(credits.get("verdict").asString()).isEqualTo("MATCHED");
        assertThat(credits.get("lines")).hasSize(2);
        assertThat(credits.at("/lines/0/printed").asString()).isEqualTo("traces.year.credits");
        assertThat(credits.at("/lines/1/printed").asString()).isEqualTo("traces.employer.MUMA12345B");
    }

    @Test
    void documentsOfAYear_whenOthersAreHeld_areThatProfilesOfTheFormsAskedForFirstUploadedFirst() {
        // Given
        document("second", profileId, 2026, DocumentType.FORM_168, "2026-12-06T10:00:00");
        document("first", profileId, 2026, DocumentType.FORM_130, "2026-12-05T10:00:00");
        document("other-year", profileId, 2025, DocumentType.FORM_168, "2026-12-05T10:00:00");
        document("other-form", profileId, 2026, DocumentType.TRACES_STATEMENT, "2026-12-05T10:00:00");
        document("other-profile", "someone-elses", 2026, DocumentType.FORM_168, "2026-12-05T10:00:00");

        // When / Then
        assertThat(storedDocumentRepository.findByProfileIdAndTaxYearStartAndDocumentTypeInOrderByUploadedAtAscIdAsc(profileId, 2026,
                List.of(DocumentType.FORM_168, DocumentType.FORM_130))).extracting(StoredDocument::getId).containsExactly("first", "second");
    }

    private void document(String id, String ownerProfileId, int taxYearStart, DocumentType type, String uploadedAt) {
        StoredDocument document = new StoredDocument();
        document.setId(id);
        document.setProfileId(ownerProfileId);
        document.setTaxYearStart(taxYearStart);
        document.setDocumentType(type);
        document.setSha256(id);
        document.setUploadedAt(LocalDateTime.parse(uploadedAt));
        storedDocumentRepository.save(document);
    }

    private String uploadDoc(byte[] content, String type, String filename) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(OWNER));
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return filename;
            }
        });
        form.add("profileId", profileId);
        form.add("taxYear", "2026");
        form.add("documentType", type);
        ResponseEntity<String> uploaded = exchange(
                URI.create(serverUrl + "/api/v1/me/tax/documents"), HttpMethod.POST,
                new HttpEntity<>(form, headers), String.class);
        assertThat(uploaded.getStatusCode()).as(uploaded.getBody()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(uploaded.getBody()).get("documentId").asString();
    }

    private void confirmFields(String documentId, String attemptId, String parserId, Map<String, ExtractedValue> values) {
        List<ExtractedField> fields = new ArrayList<>();
        values.forEach((path, value) -> fields.add(new ExtractedField(path, Optional.of("printed"), Optional.of(value), 0.9,
                Optional.empty(), Optional.empty())));
        LocalDateTime started = LocalDateTime.parse("2027-05-01T10:01:00");
        storedParseAttemptRepository.save(StoredParseAttempt.of(new ParseAttempt(attemptId, documentId,
                new ParserRun(parserId, "1", started, started.plusMinutes(1)), ParseOutcome.SUCCESS, fields, List.of(),
                List.of())));
        ResponseEntity<String> confirmed = call(HttpMethod.POST, OWNER, "/documents/" + documentId + "/confirm",
                JSON.writeValueAsString(Map.of("attemptId", attemptId, "accepted", List.copyOf(values.keySet()),
                        "corrected", Map.of(), "rejected", List.of())));
        assertThat(confirmed.getStatusCode()).as(confirmed.getBody()).isEqualTo(HttpStatus.OK);
    }
}
