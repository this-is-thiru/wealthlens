package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.documents.ingest.ExtractedField;
import com.thiru.wealthlens.tax.planning.documents.ingest.ExtractedValue;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParseAttempt;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParseOutcome;
import com.thiru.wealthlens.tax.planning.documents.ingest.ParserRun;
import com.thiru.wealthlens.tax.planning.documents.store.StoredConfirmation;
import com.thiru.wealthlens.tax.planning.documents.store.StoredConfirmationRepository;
import com.thiru.wealthlens.tax.planning.documents.store.StoredDocumentRepository;
import com.thiru.wealthlens.tax.planning.documents.store.StoredParseAttempt;
import com.thiru.wealthlens.tax.planning.documents.store.StoredParseAttemptRepository;
import com.thiru.wealthlens.tax.planning.documents.store.TaxDocumentBytesRepository;
import com.thiru.wealthlens.tax.planning.jobs.ParseDocuments;
import com.thiru.wealthlens.tax.planning.jobs.ProfileRemoval;
import com.thiru.wealthlens.tax.planning.jobs.TaxJobRunner;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.tax.planning.protection.AccessRecord;
import com.thiru.wealthlens.tax.planning.protection.AccessRecordRepository;
import com.thiru.wealthlens.tax.planning.protection.ReadSubject;
import com.thiru.wealthlens.testsupport.FakeClamd;
import com.thiru.wealthlens.testsupport.TestPdfs;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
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

/** W-131d1 (D-765): upload a certificate, see what was read, confirm it — with the switch on (the integration-test yaml). */
class DocumentIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "owner@example.com";
    private static final String STRANGER = "stranger@example.com";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private TaxJobRunner runner;

    @Autowired
    private ParseDocuments parseDocuments;

    @Autowired
    private StoredDocumentRepository documents;

    @Autowired
    private StoredParseAttemptRepository attempts;

    @Autowired
    private StoredConfirmationRepository confirmations;

    @Autowired
    private TaxDocumentBytesRepository documentBytesRows;

    @Autowired
    private AccessRecordRepository accessRecords;

    @Autowired
    private TaxpayerProfileRepository profiles;

    @Autowired
    private ProfileRemoval profileRemoval;

    private String profileId;

    private ResponseEntity<String> call(HttpMethod method, String caller, String path, String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(caller));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return exchange(URI.create(serverUrl + "/api/v1/me/tax" + path), method,
                new HttpEntity<>(body, headers), String.class);
    }

    private ResponseEntity<String> upload(String caller, String profile, int taxYear, String type, byte[] file) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(caller));
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(file) {
            @Override
            public String getFilename() {
                return "form-130.pdf";
            }
        });
        form.add("profileId", profile);
        form.add("taxYear", String.valueOf(taxYear));
        form.add("documentType", type);
        return exchange(URI.create(serverUrl + "/api/v1/me/tax/documents"), HttpMethod.POST,
                new HttpEntity<>(form, headers), String.class);
    }

    private String storedDocumentId() {
        return documents.findAll().getFirst().getId();
    }

    /** A reading of Part A's PAN and row 12, as the parser would store it. */
    private String readingOf(String documentId, String pan) {
        String attemptId = "attempt-of-" + documentId;
        attempts.save(StoredParseAttempt.of(new ParseAttempt(attemptId, documentId, new ParserRun("FORM_130", "1",
                LocalDateTime.parse("2027-06-01T09:01:00"), LocalDateTime.parse("2027-06-01T09:02:00")), ParseOutcome.PARTIAL,
                List.of(new ExtractedField("partA.employee.pan", Optional.of(pan), Optional.of(new ExtractedValue.TextRead(pan)), 1,
                                Optional.empty(), Optional.empty()),
                        new ExtractedField("partC.annexureI.row12", Optional.of("10,00,000"),
                                Optional.of(new ExtractedValue.MoneyRead(Money.of("1000000"))), 0.9, Optional.empty(), Optional.empty())),
                List.of("an unread line"), List.of())));
        return attemptId;
    }

    /** A reading of the AIS's PAN and one item's amount, as Form168Parser would store it (W-455b). */
    private String aisReadingOf(String documentId, List<ExtractedField> pan) {
        String attemptId = "ais-attempt-of-" + documentId;
        List<ExtractedField> fields = new ArrayList<>(pan);
        fields.add(new ExtractedField("partB1.item1.row1.amount", Optional.of("1,20,000"),
                Optional.of(new ExtractedValue.MoneyRead(Money.of("120000"))), 0.9, Optional.empty(), Optional.empty()));
        attempts.save(StoredParseAttempt.of(new ParseAttempt(attemptId, documentId, new ParserRun("form-168", "1",
                LocalDateTime.parse("2027-06-01T09:01:00"), LocalDateTime.parse("2027-06-01T09:02:00")), ParseOutcome.SUCCESS, fields,
                List.of(), List.of())));
        return attemptId;
    }

    private static ExtractedField assesseePan(String pan) {
        return new ExtractedField("partA.pan", Optional.of(pan), Optional.of(new ExtractedValue.TextRead(pan)), 0.9, Optional.empty(),
                Optional.empty());
    }

    @BeforeEach
    void aProfile() {
        call(HttpMethod.POST, OWNER, "/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT"}""");
        profileId = profiles.findAll().getFirst().getId();
    }

    @Test
    void upload_whenAFormNo130ForTaxYear2026_27_storesItOnceAndReturnsItAgainForTheSameBytes() {
        // Given
        byte[] pdf = TestPdfs.pages(2);

        // When
        ResponseEntity<String> first = upload(OWNER, profileId, 2026, "FORM_130", pdf);
        ResponseEntity<String> again = upload(OWNER, profileId, 2026, "FORM_130", pdf);

        // Then
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(first.getBody()).contains("\"pages\":2", "\"newlyStored\":true", "\"taxYear\":\"2026-27\"");
        assertThat(again.getBody()).contains("\"newlyStored\":false", "\"documentId\":\"" + storedDocumentId() + "\"");
        assertThat(documents.findAll()).singleElement().satisfies(document -> assertThat(document.isScanned()).isTrue());
        assertThat(documentBytesRows.count()).isOne();
    }

    @Test
    void upload_whenTheYearHasNoLayoutOrTheFormNoParser_refusesAndStoresNothing() {
        // When — TY 2025-26's pack has no Form No. 130 layout (D-748); no parser reads Form No. 122
        ResponseEntity<String> oldYear = upload(OWNER, profileId, 2025, "FORM_130", TestPdfs.pages(1));
        ResponseEntity<String> noParser = upload(OWNER, profileId, 2026, "FORM_122", TestPdfs.pages(1));

        // Then
        assertThat(oldYear.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(oldYear.getBody()).contains("FORM_130 has no layout for tax year 2025-26");
        assertThat(noParser.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(noParser.getBody()).contains("No parser reads FORM_122").doesNotContain("yet");
        assertThat(refusal(oldYear)).isEqualTo("YEAR_NOT_READ");
        assertThat(refusal(noParser)).isEqualTo("TYPE_NOT_READ");
        assertThat(documents.findAll()).isEmpty();
    }

    @Test
    void upload_whenTheFileIsEmptyOrNoPdf_answersTheReason() {
        // When
        ResponseEntity<String> empty = upload(OWNER, profileId, 2026, "FORM_130", new byte[0]);
        ResponseEntity<String> noPdf = upload(OWNER, profileId, 2026, "FORM_130", "PK zip".getBytes(StandardCharsets.US_ASCII));

        // Then
        assertThat(empty.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refusal(empty)).isEqualTo("EMPTY");
        assertThat(noPdf.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refusal(noPdf)).isEqualTo("NOT_A_PDF");
        assertThat(documents.findAll()).isEmpty();
    }

    private static String refusal(ResponseEntity<String> refused) {
        return JsonMapper.builder().build().readTree(refused.getBody()).at("/refusal/reason").asString();
    }

    private static String refusedLine(ResponseEntity<String> refused) {
        return JsonMapper.builder().build().readTree(refused.getBody()).at("/refusal/line").asString();
    }

    @Test
    void upload_whenAnAis_acceptsTaxYear2026_27AndRefuses2025_26() {
        // When — r.245 prescribes Form No. 168 from TY 2026-27; TY 2025-26's pack holds no layout of it (W-455b C1a)
        ResponseEntity<String> current = upload(OWNER, profileId, 2026, "FORM_168", TestPdfs.pages(2));
        ResponseEntity<String> oldYear = upload(OWNER, profileId, 2025, "FORM_168", TestPdfs.pages(1));

        // Then
        assertThat(current.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(current.getBody()).contains("\"taxYear\":\"2026-27\"");
        assertThat(oldYear.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(oldYear.getBody()).contains("FORM_168 has no layout for tax year 2025-26");
        assertThat(documents.findAll()).singleElement().satisfies(document -> assertThat(document.getDocumentType().name()).isEqualTo("FORM_168"));
    }

    @Test
    void confirm_whenAnAisCarriesTheProfilesPan_storesItAndRefusesOneWhosePanIsNotRead() {
        // Given — the AIS's PAN is Part A's ASSESSEE_PAN line, partA.pan (W-455b C3a)
        upload(OWNER, profileId, 2026, "FORM_168", TestPdfs.pages(1));
        String documentId = storedDocumentId();
        String attemptId = aisReadingOf(documentId, List.of(assesseePan("ABCDE1234F")));

        // When
        ResponseEntity<String> confirmed = call(HttpMethod.POST, OWNER, "/documents/" + documentId + "/confirm", """
                {"attemptId": "%s", "accepted": ["partA.pan", "partB1.item1.row1.amount"], "corrected": {}, "rejected": []}"""
                .formatted(attemptId));

        // Then
        assertThat(confirmed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(confirmations.findById(attemptId).orElseThrow().toRecord().acceptedFields())
                .containsEntry("partB1.item1.row1.amount", new ExtractedValue.MoneyRead(Money.of("120000")));
    }

    @Test
    void confirm_whenAnAisPanIsNotRead_refusesNamingThePanLine() {
        // Given
        upload(OWNER, profileId, 2026, "FORM_168", TestPdfs.pages(1));
        String documentId = storedDocumentId();
        String attemptId = aisReadingOf(documentId, List.of());

        // When
        ResponseEntity<String> refused = call(HttpMethod.POST, OWNER, "/documents/" + documentId + "/confirm", """
                {"attemptId": "%s", "accepted": ["partB1.item1.row1.amount"], "corrected": {}, "rejected": []}""".formatted(attemptId));

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("The document's PAN (Permanent Account Number (PAN)) is not read: correct it to confirm");
        assertThat(refusal(refused)).isEqualTo("PAN_NOT_READ");
        assertThat(refusedLine(refused)).isEqualTo("partA.pan");
        assertThat(confirmations.findById(attemptId)).isEmpty();
    }

    @Test
    void upload_whenTheScanFindsMalware_refusesAndStoresNothing() {
        // Given — a Form No. 130 carrying the fake scanner's marker after its end, which PDF readers ignore
        byte[] pdf = TestPdfs.pages(1);
        byte[] infected = Arrays.copyOf(pdf, pdf.length + FakeClamd.MALWARE_MARKER.length);
        System.arraycopy(FakeClamd.MALWARE_MARKER, 0, infected, pdf.length, FakeClamd.MALWARE_MARKER.length);

        // When
        ResponseEntity<String> response = upload(OWNER, profileId, 2026, "FORM_130", infected);

        // Then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("This file failed the malware scan and was not stored");
        assertThat(refusal(response)).isEqualTo("MALWARE_FOUND");
        assertThat(documents.findAll()).isEmpty();
        assertThat(documentBytesRows.count()).isZero();
    }

    @Test
    void upload_whenTheScannerClosesWithoutAnswering_isUnavailableAndStoresNothing() {
        // Given
        CLAMD.answerWith(stream -> Optional.empty());

        // When
        ResponseEntity<String> response;
        try {
            response = upload(OWNER, profileId, 2026, "FORM_130", TestPdfs.pages(1));
        } finally {
            CLAMD.answerAsClamd();
        }

        // Then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).contains("The malware scan could not be completed; nothing was stored");
        assertThat(documents.findAll()).isEmpty();
        assertThat(documentBytesRows.count()).isZero();
    }

    @Test
    void upload_whenTheProfileIsAnotherAccounts_refuses() {
        // When
        ResponseEntity<String> response = upload(STRANGER, profileId, 2026, "FORM_130", TestPdfs.pages(1));

        // Then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("This account holds no such profile");
    }

    @Test
    void parse_whenNotYetReadThenRead_saysWaitingThenShowsTheReadingAndRecordsTheRead() {
        // Given
        upload(OWNER, profileId, 2026, "FORM_130", TestPdfs.pages(1));
        String documentId = storedDocumentId();

        // When / Then — before any attempt
        assertThat(call(HttpMethod.GET, OWNER, "/documents/" + documentId + "/parse", null).getBody()).contains("\"state\":\"WAITING\"");

        // When — the job reads it with the real Form No. 130 parser
        runner.run(parseDocuments);
        ResponseEntity<String> read = call(HttpMethod.GET, OWNER, "/documents/" + documentId + "/parse", null);

        // Then
        assertThat(read.getBody()).contains("\"state\":\"READ\"", "\"employeePan\":\"NOT_READ\"", "\"confirmed\":false");
        assertThat(accessRecords.findAll()).anySatisfy(record -> assertThat(record.getSubjectId()).isEqualTo(documentId));
    }

    @Test
    void parse_whenTheDocumentIsAnotherAccounts_refusesInTheSameWordsAsAnAbsentOne() {
        // Given
        upload(OWNER, profileId, 2026, "FORM_130", TestPdfs.pages(1));

        // When
        ResponseEntity<String> stranger = call(HttpMethod.GET, STRANGER, "/documents/" + storedDocumentId() + "/parse", null);
        ResponseEntity<String> absent = call(HttpMethod.GET, OWNER, "/documents/no-such-document/parse", null);

        // Then
        assertThat(stranger.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(stranger.getBody()).contains("This account holds no such document");
        assertThat(absent.getBody()).contains("This account holds no such document");
        assertThat(List.of(stranger.getBody(), absent.getBody())).allMatch(body -> body.contains("\"reason\":\"NO_SUCH_DOCUMENT\""));
    }

    @Test
    void list_whenDocumentsAreHeld_answersTheLatestFirstWithHowFarEachHasCome() {
        // Given — one read and confirmed, then one still waiting
        upload(OWNER, profileId, 2026, "FORM_130", TestPdfs.pages(1));
        String read = storedDocumentId();
        String attemptId = readingOf(read, "ABCDE1234F");
        call(HttpMethod.POST, OWNER, "/documents/" + read + "/confirm",
                "{\"attemptId\": \"%s\", \"accepted\": [\"partA.employee.pan\"], \"rejected\": []}".formatted(attemptId));
        upload(OWNER, profileId, 2026, "FORM_168", TestPdfs.pages(2));

        // When
        JsonNode listed = JSON.readTree(call(HttpMethod.GET, OWNER, "/documents?profileId=" + profileId, null).getBody()).get("content");
        JsonNode anotherYear = JSON.readTree(
                call(HttpMethod.GET, OWNER, "/documents?taxYear=2027&profileId=" + profileId, null).getBody()).get("content");
        ResponseEntity<String> stranger = call(HttpMethod.GET, STRANGER, "/documents?profileId=" + profileId, null);

        // Then
        assertThat(listed.size()).isEqualTo(2);
        assertThat(listed.at("/0/documentType").asString()).isEqualTo("FORM_168");
        assertThat(listed.at("/0/pages").asInt()).isEqualTo(2);
        assertThat(listed.at("/0/outcome").isNull()).isTrue();
        assertThat(listed.at("/0/confirmed").asBoolean()).isFalse();
        assertThat(listed.at("/1/documentId").asString()).isEqualTo(read);
        assertThat(listed.at("/1/taxYear").asString()).isEqualTo("2026-27");
        assertThat(listed.at("/1/outcome").asString()).isEqualTo("PARTIAL");
        assertThat(listed.at("/1/confirmed").asBoolean()).isTrue();
        assertThat(anotherYear.size()).isZero();
        assertThat(stranger.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void remove_whenTheOwnerAsks_deletesTheFileItsReadingAndConfirmationAndNoOtherDocument() {
        // Given
        upload(OWNER, profileId, 2026, "FORM_130", TestPdfs.pages(1));
        String documentId = storedDocumentId();
        String attemptId = readingOf(documentId, "ABCDE1234F");
        call(HttpMethod.POST, OWNER, "/documents/" + documentId + "/confirm",
                "{\"attemptId\": \"%s\", \"accepted\": [\"partA.employee.pan\"], \"rejected\": []}".formatted(attemptId));
        upload(OWNER, profileId, 2026, "FORM_168", TestPdfs.pages(2));

        // When / Then — another account's call is refused and changes nothing
        ResponseEntity<String> stranger = call(HttpMethod.DELETE, STRANGER, "/documents/" + documentId, null);
        assertThat(stranger.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(stranger.getBody()).contains("This account holds no such document");
        assertThat(confirmations.count()).isOne();

        // When
        ResponseEntity<String> removed = call(HttpMethod.DELETE, OWNER, "/documents/" + documentId, null);
        ResponseEntity<String> again = call(HttpMethod.DELETE, OWNER, "/documents/" + documentId, null);

        // Then
        assertThat(removed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(documents.findAll()).singleElement()
                .satisfies(kept -> assertThat(kept.getDocumentType().name()).isEqualTo("FORM_168"));
        assertThat(documentBytesRows.count()).isOne();
        assertThat(attempts.count()).isZero();
        assertThat(confirmations.count()).isZero();
    }

    @Test
    void confirm_whenTheAttemptIdIsMissing_expected400NamingIt() {
        // Given — W-397b: a missing id was answered as if it named an older reading
        upload(OWNER, profileId, 2026, "FORM_130", TestPdfs.pages(1));
        String documentId = storedDocumentId();
        readingOf(documentId, "ABCDE1234F");

        // When
        ResponseEntity<String> refused = call(HttpMethod.POST, OWNER, "/documents/" + documentId + "/confirm", "{\"accepted\": []}");

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("A confirmation needs the attemptId of the reading it confirms");
        assertThat(confirmations.findAll()).isEmpty();
    }

    @Test
    void confirm_whenThePanIsTheProfilesAndARowIsCorrected_storesTheConfirmationOnce() {
        // Given — row 12 read as ₹10,00,000, corrected to ₹9,50,000
        upload(OWNER, profileId, 2026, "FORM_130", TestPdfs.pages(1));
        String documentId = storedDocumentId();
        String attemptId = readingOf(documentId, "ABCDE1234F");
        String body = """
                {"attemptId": "%s", "accepted": ["partA.employee.pan"], "corrected": {"partC.annexureI.row12": "950000"},
                 "rejected": []}""".formatted(attemptId);

        // When
        ResponseEntity<String> confirmed = call(HttpMethod.POST, OWNER, "/documents/" + documentId + "/confirm", body);
        ResponseEntity<String> again = call(HttpMethod.POST, OWNER, "/documents/" + documentId + "/confirm", body);

        // Then
        assertThat(confirmed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(confirmed.getBody()).contains("\"confirmed\":true", "\"employeePan\":\"MATCHES\"");
        StoredConfirmation stored = confirmations.findById(attemptId).orElseThrow();
        assertThat(stored.toRecord().acceptedFields()).containsEntry("partC.annexureI.row12",
                new ExtractedValue.MoneyRead(Money.of("950000")));
        assertThat(stored.toRecord().confirmedBy()).isEqualTo(OWNER);
        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(again.getBody()).contains("This reading is already confirmed");
        assertThat(refusal(again)).isEqualTo("ALREADY_CONFIRMED");
    }

    @Test
    void confirm_whenTheReadingIsAnOlderOneOrFailed_answersTheReason() {
        // Given — the document's one reading failed
        upload(OWNER, profileId, 2026, "FORM_130", TestPdfs.pages(1));
        String documentId = storedDocumentId();
        attempts.save(StoredParseAttempt.of(new ParseAttempt("failed-attempt", documentId, new ParserRun("FORM_130", "1",
                LocalDateTime.parse("2027-06-01T09:01:00"), LocalDateTime.parse("2027-06-01T09:02:00")), ParseOutcome.FAILED,
                List.of(), List.of(), List.of("The PDF could not be read"))));

        // When
        ResponseEntity<String> failed = call(HttpMethod.POST, OWNER, "/documents/" + documentId + "/confirm", "{\"attemptId\": \"failed-attempt\"}");
        ResponseEntity<String> older = call(HttpMethod.POST, OWNER, "/documents/" + documentId + "/confirm", "{\"attemptId\": \"an-older-one\"}");

        // Then
        assertThat(refusal(failed)).isEqualTo("READING_FAILED");
        assertThat(refusal(older)).isEqualTo("NOT_THE_LATEST_READING");
        assertThat(confirmations.findAll()).isEmpty();
    }

    @Test
    void confirm_whenThePanIsTheProfiles_recordsTheRead() {
        // Given — the reading stored as the job would; no parse view asked, so no read yet
        upload(OWNER, profileId, 2026, "FORM_130", TestPdfs.pages(1));
        String documentId = storedDocumentId();
        String attemptId = readingOf(documentId, "ABCDE1234F");

        // When
        ResponseEntity<String> confirmed = call(HttpMethod.POST, OWNER, "/documents/" + documentId + "/confirm",
                "{\"attemptId\": \"%s\", \"accepted\": [\"partA.employee.pan\"], \"rejected\": []}".formatted(attemptId));

        // Then — the answer carries every field read (DR 14 O1.1, W-480)
        assertThat(confirmed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(accessRecords.findAll()).extracting(AccessRecord::getSubject, AccessRecord::getSubjectId)
                .containsExactly(tuple(ReadSubject.DOCUMENT, documentId));
    }

    @Test
    void confirm_whenThePanIsAnotherPersons_refuses() {
        // Given
        upload(OWNER, profileId, 2026, "FORM_130", TestPdfs.pages(1));
        String documentId = storedDocumentId();
        String attemptId = readingOf(documentId, "PQRSX5678K");

        // When
        ResponseEntity<String> response = call(HttpMethod.POST, OWNER, "/documents/" + documentId + "/confirm", """
                {"attemptId": "%s", "accepted": ["partA.employee.pan", "partC.annexureI.row12"], "corrected": {}, "rejected": []}"""
                .formatted(attemptId));

        // Then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("This document is for another PAN than the profile's");
        assertThat(refusal(response)).isEqualTo("PAN_OF_ANOTHER");
        assertThat(confirmations.findById(attemptId)).isEmpty();
    }

    @Test
    void confirm_whenACorrectionDoesNotRead_refusesNamingTheRow() {
        // Given
        upload(OWNER, profileId, 2026, "FORM_130", TestPdfs.pages(1));
        String documentId = storedDocumentId();
        String attemptId = readingOf(documentId, "ABCDE1234F");

        // When
        ResponseEntity<String> response = call(HttpMethod.POST, OWNER, "/documents/" + documentId + "/confirm", """
                {"attemptId": "%s", "accepted": ["partA.employee.pan"], "corrected": {"partC.annexureI.row12": "nine lakh"},
                 "rejected": []}""".formatted(attemptId));

        // Then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("partC.annexureI.row12");
        assertThat(refusal(response)).isEqualTo("NOT_AN_AMOUNT");
        assertThat(refusedLine(response)).isEqualTo("partC.annexureI.row12");
    }

    @Test
    void erase_whenTheProfileIsErased_removesTheRecordsOfItsDocumentsBeingRead() {
        // Given
        upload(OWNER, profileId, 2026, "FORM_130", TestPdfs.pages(1));
        String documentId = storedDocumentId();
        call(HttpMethod.GET, OWNER, "/documents/" + documentId + "/parse", null);

        // When — ProfileRemoval.remove is itself @Transactional; no outer wrapping needed
        profileRemoval.remove(profiles.findById(profileId).orElseThrow());

        // Then
        assertThat(accessRecords.findAll()).noneSatisfy(record -> assertThat(record.getSubjectId()).isEqualTo(documentId));
    }

    @Test
    void tracesStatement_whenValidTextUploadedAndParsed_confirmsAgainstProfilePan_andRefusesPdfOr2025() {
        // Given — a synthetic TY 2026-27 TRACES Text file matching the profile's PAN
        byte[] text = ("""
                ^Annual Tax Statement^
                File Creation Date^Permanent Account Number (PAN)^Current Status of PAN^Tax Year^Name of Assessee^Address of Assessee^
                05-Dec-2026^ABCDE1234F^Active^2026-27^ASHA RAO^PUNE^
                ^PART I - Details of Tax Deducted at Source^
                S.No.^Name of Deductor^TAN of Deductor^PAN of Deductor(If Available)^Total Amount Paid / Credited(₹)^Total Tax Deducted(₹)^Total TDS Deposited(₹)
                1^ACME LIMITED^MUMA12345B^-^2,00,000.00^20,000.00^20,000.00^
                """).getBytes(StandardCharsets.UTF_8);

        // When — upload, run parse job, confirm
        ResponseEntity<String> uploaded = upload(OWNER, profileId, 2026, "TRACES_STATEMENT", text);
        assertThat(uploaded.getStatusCode()).as(uploaded.getBody()).isEqualTo(HttpStatus.OK);
        String documentId = storedDocumentId();
        runner.run(parseDocuments);
        StoredParseAttempt attempt = attempts.findAll().getFirst();
        assertThat(attempt.getOutcome()).isEqualTo(ParseOutcome.SUCCESS);

        ResponseEntity<String> confirmed = call(HttpMethod.POST, OWNER, "/documents/" + documentId + "/confirm", """
                {"attemptId": "%s", "accepted": ["partA.pan", "partI.deductor1.totalTaxDeducted"], "corrected": {}, "rejected": []}"""
                .formatted(attempt.getId()));
        assertThat(confirmed.getStatusCode()).as(confirmed.getBody()).isEqualTo(HttpStatus.OK);

        // And — TY 2025-26 and a PDF sent as TRACES_STATEMENT are both refused
        ResponseEntity<String> year2025 = upload(OWNER, profileId, 2025, "TRACES_STATEMENT", text);
        ResponseEntity<String> pdfAsTraces = upload(OWNER, profileId, 2026, "TRACES_STATEMENT", TestPdfs.pages(1));
        assertThat(year2025.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(pdfAsTraces.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
