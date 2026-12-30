package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.shared.exception.ControllerAdviser;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.compute.DraftComputationRepository;
import com.thiru.wealthlens.tax.planning.profile.LandlordRepository;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfile;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.tax.planning.protection.AccessRecord;
import com.thiru.wealthlens.tax.planning.protection.AccessRecordRepository;
import com.thiru.wealthlens.tax.planning.protection.ReadSubject;
import com.thiru.wealthlens.tax.planning.workspace.DraftRevision;
import com.thiru.wealthlens.tax.planning.workspace.DraftRevisionRepository;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraftRepository;
import com.thiru.wealthlens.tax.planning.workspace.RegimeElectionHistory;
import com.thiru.wealthlens.tax.planning.workspace.RegimeElectionHistoryRepository;
import com.thiru.wealthlens.tax.planning.workspace.TaxYearWorkspace;
import com.thiru.wealthlens.tax.planning.workspace.TaxYearWorkspaceRepository;
import com.thiru.wealthlens.testsupport.LogCapture;
import java.net.URI;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A draft over HTTP and into PostgreSQL: its revisions, its locking, its freeze and its election (W-099, W-100, W-108, W-110, W-082d; D-441). */
@ExtendWith(OutputCaptureExtension.class)
class DraftIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "drafter@example.com";
    private static final String OTHER = "other@example.com";
    private static final String ADD_EMPLOYMENT = """
            [{"op": "add", "path": "/entered/employments/-", "value": {
              "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": %s}}],
              "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
              "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}}]""";

    @Autowired
    private TaxpayerProfileRepository profiles;

    @Autowired
    private TaxYearWorkspaceRepository workspaces;

    @Autowired
    private FilingDraftRepository drafts;

    @Autowired
    private DraftRevisionRepository revisions;

    @Autowired
    private DraftComputationRepository computations;

    @Autowired
    private LandlordRepository landlords;

    @Autowired
    private RegimeElectionHistoryRepository elections;

    @Autowired
    private AccessRecordRepository accessRecords;

    @Autowired
    private DraftService draftService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private String profileId;
    private String draftId;

    private ResponseEntity<String> call(HttpMethod method, String caller, String path, String body, String ifMatch) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(caller));
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (ifMatch != null) {
            headers.set(HttpHeaders.IF_MATCH, ifMatch);
        }
        return exchange(URI.create(serverUrl + "/api/v1/me/tax" + path), method,
                new HttpEntity<>(body, headers), String.class);
    }

    private ResponseEntity<String> save(String body, String ifMatch) {
        return call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId, body, ifMatch);
    }

    private ResponseEntity<String> status(String body) {
        return call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/status", body, null);
    }

    @BeforeEach
    void aDraft() {
        call(HttpMethod.POST, OWNER, "/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT"}""", null);
        profileId = profiles.findAll().getFirst().getId();
        call(HttpMethod.POST, OWNER, "/profiles/" + profileId + "/workspaces/2026/drafts", "{\"label\": \"As per Form 16\"}", null);
        draftId = drafts.findAll().getFirst().getId();
    }

    @Test
    void createDraft_whenTheFirst_isPrimaryAtRevisionNil() {
        // When
        ResponseEntity<String> read = call(HttpMethod.GET, OWNER, "/drafts/" + draftId, null, null);

        // Then
        assertThat(read.getHeaders().getETag()).isEqualTo("\"rev-0\"");
        assertThat(workspaces.findAll().getFirst().getPrimaryDraftId()).isEqualTo(draftId);
        assertThat(revisions.findAll()).hasSize(1);
    }

    @Test
    void createDraft_whenItCopiesAnother_startsWithItsEntriesAndLeavesItAlone() {
        // Given
        save(ADD_EMPLOYMENT.formatted("175000"), "\"rev-0\"");

        // When
        ResponseEntity<String> copied = copyOf(OWNER, profileId, 2026);

        // Then
        assertThat(copied.getStatusCode()).as(copied.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(copied.getHeaders().getETag()).isEqualTo("\"rev-0\"");
        JsonNode copy = JsonMapper.builder().build().readTree(copied.getBody());
        JsonNode source = JsonMapper.builder().build().readTree(call(HttpMethod.GET, OWNER, "/drafts/" + draftId, null, null).getBody());
        assertThat(copy.get("inputs")).isEqualTo(source.get("inputs"));
        assertThat(copy.get("label").asString()).isEqualTo("What if");
        assertThat(workspaces.findAll().getFirst().getPrimaryDraftId()).isEqualTo(draftId);

        // And a change to the copy is the copy's alone
        String copyId = copy.get("id").asString();
        assertThat(call(HttpMethod.PATCH, OWNER, "/drafts/" + copyId, ADD_EMPLOYMENT.formatted("99"), "\"rev-0\"").getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(call(HttpMethod.GET, OWNER, "/drafts/" + draftId, null, null).getHeaders().getETag()).isEqualTo("\"rev-1\"");
    }

    @Test
    void createDraft_whenTheCopiedDraftIsAnotherYearsOrAnotherAccounts_isRefusedAndMakesNone() {
        // Given
        call(HttpMethod.POST, OTHER, "/profiles", """
                {"name": "Self", "pan": "FGHIJ5678K", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT"}""", null);
        String others = profiles.findAll().stream().filter(profile -> !profile.getId().equals(profileId)).findFirst().orElseThrow().getId();

        // When
        ResponseEntity<String> anotherYear = copyOf(OWNER, profileId, 2025);
        ResponseEntity<String> anotherAccount = copyOf(OTHER, others, 2026);

        // Then
        assertThat(anotherYear.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(anotherYear.getBody()).contains("only within its own profile and tax year");
        assertThat(refusal(anotherYear).get("reason").asString()).isEqualTo("COPY_FROM_ELSEWHERE");
        assertThat(anotherAccount.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(anotherAccount.getBody()).contains("This account holds no such profile");
        assertThat(refusal(anotherAccount).get("reason").asString()).isEqualTo("NO_SUCH_DRAFT");
        assertThat(drafts.findAll()).hasSize(1);
    }

    private static JsonNode refusal(ResponseEntity<String> refused) {
        return JsonMapper.builder().build().readTree(refused.getBody()).get("refusal");
    }

    private ResponseEntity<String> copyOf(String caller, String profile, int year) {
        return call(HttpMethod.POST, caller, "/profiles/" + profile + "/workspaces/" + year + "/drafts",
                "{\"label\": \"What if\", \"copyOf\": \"" + draftId + "\"}", null);
    }

    @Test
    void workspace_whenYearNeverStarted_refusesAndWritesNothing() {
        // When — the setup started 2026 only
        ResponseEntity<String> read = call(HttpMethod.GET, OWNER, "/profiles/" + profileId + "/workspaces/2027", null, null);

        // Then
        assertThat(read.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(read.getBody()).contains("This profile has no workspace for that year");
        assertThat(refusal(read).get("reason").asString()).isEqualTo("YEAR_NOT_STARTED");
        assertThat(workspaces.findAll()).extracting(TaxYearWorkspace::getTaxYearStart).containsExactly(2026);
    }

    @Test
    void drafts_whenYearNeverStarted_listsNoneAndWritesNothing() {
        // When
        ResponseEntity<String> read = call(HttpMethod.GET, OWNER, "/profiles/" + profileId + "/workspaces/2027/drafts", null, null);

        // Then
        assertThat(read.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(read.getBody()).isEqualTo("[]");
        assertThat(workspaces.findAll()).extracting(TaxYearWorkspace::getTaxYearStart).containsExactly(2026);
    }

    @Test
    void workspace_whenAskedTwice_isOne() {
        // When
        call(HttpMethod.GET, OWNER, "/profiles/" + profileId + "/workspaces/2026", null, null);

        // Then
        assertThat(workspaces.findAll()).hasSize(1);
    }

    @Test
    void patch_whenTheRevisionIsCurrent_savesAndMovesItOn() {
        // When
        ResponseEntity<String> saved = save(ADD_EMPLOYMENT.formatted("175000"), "\"rev-0\"");

        // Then
        assertThat(saved.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(saved.getHeaders().getETag()).isEqualTo("\"rev-1\"");
        assertThat(saved.getBody()).contains("175000");
        assertThat(revisions.findAll()).hasSize(2);
    }

    @Test
    void patch_whenTheRevisionIsStale_expected409WithTheCurrentDraft() {
        // Given
        save(ADD_EMPLOYMENT.formatted("175000"), "\"rev-0\"");

        // When
        ResponseEntity<String> stale = save(ADD_EMPLOYMENT.formatted("999"), "\"rev-0\"");

        // Then
        // The body is parsed: its raw text carries the draft's random ids, and one held "999" (W-252)
        assertThat(stale.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        JsonNode employments = JsonMapper.builder().build().readTree(stale.getBody()).at("/current/inputs/entered/employments");
        assertThat(employments).hasSize(1);
        assertThat(employments.at("/0/components/0/annualAmount/amountInRupees").decimalValue())
                .isEqualByComparingTo("175000");
        assertThat(revisions.findAll()).hasSize(2);
    }

    @Test
    void patch_whenTheRevisionIsStale_answers409AndRecordsTheRead() {
        // Given
        save(ADD_EMPLOYMENT.formatted("175000"), "\"rev-0\"");

        // When
        ResponseEntity<String> stale = save(ADD_EMPLOYMENT.formatted("999"), "\"rev-0\"");

        // Then — the 409 carries the draft as it stands, so it is a read as the save's answer is (DR 14 O1.1, W-480)
        assertThat(stale.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(accessRecords.findAll()).extracting(AccessRecord::getSubject, AccessRecord::getSubjectId)
                .containsExactly(tuple(ReadSubject.DRAFT, draftId), tuple(ReadSubject.DRAFT, draftId));
    }

    @Test
    void patch_whenNoRevisionIsSent_expected400() {
        // When / Then
        assertThat(save(ADD_EMPLOYMENT.formatted("1"), null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void patch_whenTheResultWouldNotBind_expected400NamingWhereAndStoresNothing() {
        // When
        ResponseEntity<String> refused = save("[{\"op\": \"add\", \"path\": \"/employmentz\", \"value\": 1}]", "\"rev-0\"");

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("employmentz");
        assertThat(revisions.findAll()).hasSize(1);
    }

    private static final String ANSWER = """
            [{"op": "add", "path": "/filing/declarations", "value": %s}]""";

    @Test
    void declarations_whenTy2026_listsR164sThirteenTheRatesQuestionAndTheBusinessQuestion() {
        // When
        ResponseEntity<String> read = call(HttpMethod.GET, OWNER, "/declarations/2026", null, null);

        // Then — r.164's thirteen, FA 2026 s.3(2)'s net agricultural income (W-258) and business or profession income (W-390b),
        // and r.164(12)'s audit question, first by code (W-090c3)
        JsonNode questions = JsonMapper.builder().build().readTree(read.getBody());
        assertThat(read.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(questions).hasSize(16);
        assertThat(questions.findValuesAsString("code")).contains("NET_AGRICULTURAL_INCOME", "BUSINESS_OR_PROFESSION_INCOME");
        assertThat(questions.get(0).get("code").asString()).isEqualTo("ACCOUNTS_AUDIT_REQUIRED");
        assertThat(questions.get(1).get("code").asString()).isEqualTo("AGRICULTURAL_INCOME");
        assertThat(questions.get(1).get("answerKind").asString()).isEqualTo("AMOUNT");
    }

    @Test
    void patch_whenDeclarationsAreAnswered_savesThemAndReadsThemBack() {
        // When
        ResponseEntity<String> saved = save(ANSWER.formatted("""
                {"DIRECTOR_IN_COMPANY": {"@type": "YesNo", "yes": true},
                 "AGRICULTURAL_INCOME": {"@type": "Amount", "amount": {"amountInRupees": 4000}}}"""), "\"rev-0\"");

        // Then
        assertThat(saved.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode read = JsonMapper.builder().build().readTree(
                call(HttpMethod.GET, OWNER, "/drafts/" + draftId, null, null).getBody()).at("/inputs/filing/declarations");
        assertThat(read.at("/DIRECTOR_IN_COMPANY/yes").asBoolean()).isTrue();
        assertThat(read.at("/AGRICULTURAL_INCOME/amount/amountInRupees").decimalValue()).isEqualByComparingTo("4000");
    }

    @Test
    void patch_whenAQuestionTheYearDoesNotAskIsAnswered_expected400NamingItAndStoresNothing() {
        // When
        ResponseEntity<String> refused = save(ANSWER.formatted("{\"NOT_ASKED\": {\"@type\": \"YesNo\", \"yes\": true}}"),
                "\"rev-0\"");

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("NOT_ASKED is not a question 2026-27 asks");
        assertThat(revisions.findAll()).hasSize(1);
    }

    @Test
    void patch_whenAnAmountAnswersAYesOrNoQuestion_expected400NamingTheKindNeverTheAmount() {
        // When
        ResponseEntity<String> refused = save(ANSWER.formatted(
                "{\"DIRECTOR_IN_COMPANY\": {\"@type\": \"Amount\", \"amount\": {\"amountInRupees\": 98765}}}"),
                "\"rev-0\"");

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("DIRECTOR_IN_COMPANY is answered as AMOUNT").doesNotContain("98765");
        assertThat(revisions.findAll()).hasSize(1);
    }

    private String landlordOf(String ownerProfileId) {
        call(HttpMethod.POST, OWNER, "/profiles/" + ownerProfileId + "/landlords", """
                {"name": "A landlord", "address": "1 Main Road", "pan": "ABCPL1234K"}""", null);
        return landlords.findByProfileId(ownerProfileId).getLast().getId();
    }

    private static String naming(String list, String id) {
        return "[{\"op\": \"add\", \"path\": \"/thirdParties/" + list + "/-\", \"value\": \"" + id + "\"}]";
    }

    @Test
    void patch_whenTheDraftNamesItsProfilesLandlord_savesTheName() {
        // Given
        String landlordId = landlordOf(profileId);

        // When
        ResponseEntity<String> saved = save(naming("landlordIds", landlordId), "\"rev-0\"");

        // Then
        assertThat(saved.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode read = JsonMapper.builder().build().readTree(call(HttpMethod.GET, OWNER, "/drafts/" + draftId, null, null).getBody());
        assertThat(read.at("/inputs/thirdParties/landlordIds/0").asString()).isEqualTo(landlordId);
    }

    @Test
    void patch_whenTheDraftNamesAnotherProfilesLandlord_expected400AndStoresNothing() {
        // Given — a second profile of the same account, holding the landlord
        call(HttpMethod.POST, OWNER, "/profiles", """
                {"name": "Spouse", "pan": "BCDEF2345G", "kind": "INDIVIDUAL", "dateOfBirth": "1987-02-01",
                 "residentialStatus": "RESIDENT"}""", null);
        String otherProfileId = profiles.findAll().stream().map(TaxpayerProfile::getId)
                .filter(id -> !id.equals(profileId)).findFirst().orElseThrow();
        String landlordId = landlordOf(otherProfileId);

        // When
        ResponseEntity<String> refused = save(naming("landlordIds", landlordId), "\"rev-0\"");

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("landlord " + landlordId + " is not one of this profile's landlords");
        assertThat(refusal(refused).get("reason").asString()).isEqualTo("LANDLORD_NOT_ON_FILE");
        assertThat(revisions.findAll()).hasSize(1);
    }

    @Test
    void patch_whenTheDraftNamesAnUnknownLender_expected400() {
        // When
        ResponseEntity<String> refused = save(naming("lenderIds", "no-such-lender"), "\"rev-0\"");

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("lender no-such-lender is not one of this profile's lenders");
        assertThat(refusal(refused).get("reason").asString()).isEqualTo("LENDER_NOT_ON_FILE");
    }

    @Test
    void patch_whenANamedRecordWasDeletedSince_savesAChangeElsewhere() {
        // Given — named, then removed as retention would
        String landlordId = landlordOf(profileId);
        save(naming("landlordIds", landlordId), "\"rev-0\"");
        landlords.deleteById(landlordId);

        // When
        ResponseEntity<String> saved = save(ADD_EMPLOYMENT.formatted("175000"), "\"rev-1\"");

        // Then
        assertThat(saved.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void inputsAt_whenThreeSavesAreReplayed_isTheStateAfterTheSecond() {
        // Given — 100, then 200, then 300 added
        save(ADD_EMPLOYMENT.formatted("100"), "\"rev-0\"");
        save(ADD_EMPLOYMENT.formatted("200"), "\"rev-1\"");
        save(ADD_EMPLOYMENT.formatted("300"), "\"rev-2\"");

        // When
        String second = call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/revisions/2", null, null).getBody();

        // Then
        assertThat(second).contains("\"amountInRupees\":100", "\"amountInRupees\":200")
                .doesNotContain("\"amountInRupees\":300");
        ResponseEntity<String> fourth = call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/revisions/4", null, null);
        assertThat(fourth.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refusal(fourth).get("reason").asString()).isEqualTo("REVISION_NOT_THERE");
        assertThat(refusal(fourth).get("revision").asInt()).isEqualTo(3);
    }

    @Test
    void patch_whenTheDraftIsReady_returnsItToDraftAndRecordsThat() {
        // Given
        status("{\"status\": \"READY\"}");

        // When
        ResponseEntity<String> saved = save(ADD_EMPLOYMENT.formatted("1"), "\"rev-0\"");

        // Then
        assertThat(saved.getBody()).contains("\"status\":\"DRAFT\"");
        assertThat(revisions.findAll().stream().filter(DraftRevision::isReopened)).hasSize(1);
    }

    @Test
    void patch_whenTheDraftIsActedOn_isFrozen() {
        // Given
        status("{\"status\": \"READY\"}");
        status("{\"status\": \"ACTED_ON\"}");

        // When
        ResponseEntity<String> frozen = save(ADD_EMPLOYMENT.formatted("1"), "\"rev-0\"");

        // Then — T11-6
        assertThat(frozen.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(frozen.getBody()).contains("\"reason\":\"NOT_EDITABLE\"");
        assertThat(revisions.findAll()).hasSize(1);
    }

    @Test
    void changeStatus_whenTheDraftIsMarkedReady_recordsTheRead() {
        // When
        ResponseEntity<String> ready = status("{\"status\": \"READY\"}");

        // Then — the answer carries the whole inputs (DR 14 O1.1, W-480)
        assertThat(ready.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(accessRecords.findAll()).extracting(AccessRecord::getSubject, AccessRecord::getSubjectId)
                .containsExactly(tuple(ReadSubject.DRAFT, draftId));
    }

    @Test
    void changeStatus_whenTheMoveIsNotInTheLifeCycle_expected400() {
        // When — straight from DRAFT to filed
        ResponseEntity<String> refused = status("{\"status\": \"ACTED_ON\"}");

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("\"reason\":\"STATUS_CANNOT_FOLLOW\"");
    }

    @Test
    void changeStatus_whenActedOnWithARegime_recordsOneElectionThatBindsLaterYears() {
        // Given
        status("{\"status\": \"READY\"}");

        // When
        status("{\"status\": \"ACTED_ON\", \"regimeCode\": \"FIRST_SCHEDULE_RATES\"}");

        // Then
        RegimeElectionHistory history = elections.findAll().getFirst();
        assertThat(history.getEvents()).hasSize(1);
        assertThat(history.isElectedBy(TaxYearId.of(2027))).isTrue();
        assertThat(history.isElectedBy(TaxYearId.of(2025))).isFalse();
    }

    private ResponseEntity<String> rename(String caller, String label) {
        return call(HttpMethod.PUT, caller, "/drafts/" + draftId + "/label", "{\"label\": \"" + label + "\"}", null);
    }

    @Test
    void rename_whenTheDraftHasEntries_changesOnlyItsLabel() {
        // Given
        save(ADD_EMPLOYMENT.formatted("175000"), "\"rev-0\"");
        String entries = drafts.findById(draftId).orElseThrow().getInputsJson();

        // When
        ResponseEntity<String> renamed = rename(OWNER, "With the bonus");

        // Then
        assertThat(renamed.getStatusCode()).as(renamed.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(JsonMapper.builder().build().readTree(renamed.getBody()).get("label").asString()).isEqualTo("With the bonus");
        assertThat(renamed.getHeaders().getETag()).isEqualTo("\"rev-1\"");
        assertThat(drafts.findById(draftId).orElseThrow().getInputsJson()).isEqualTo(entries);
        assertThat(revisions.findAll()).hasSize(2);
    }

    @Test
    void rename_whenTheLabelIsBlankOrTheDraftAnotherAccounts_expected400() {
        // When / Then
        assertThat(rename(OWNER, " ").getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rename(OTHER, "Mine now").getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(drafts.findById(draftId).orElseThrow().getLabel()).isEqualTo("As per Form 16");
    }

    private ResponseEntity<String> delete(String caller) {
        return call(HttpMethod.DELETE, caller, "/drafts/" + draftId, null, null);
    }

    @Test
    void delete_whenTheDraftWasNeverFiled_removesItsVersionsAndComputationsAndLeavesNoPrimary() {
        // Given
        renting();
        computed();

        // When
        ResponseEntity<String> deleted = delete(OWNER);

        // Then
        assertThat(deleted.getStatusCode()).as(deleted.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(drafts.findAll()).isEmpty();
        assertThat(revisions.findAll()).isEmpty();
        assertThat(computations.findAll()).isEmpty();
        assertThat(workspaces.findAll().getFirst().getPrimaryDraftId()).isNull();
    }

    @Test
    void delete_whenTheDraftWasFiledEvenIfArchivedSince_expected400AndKeepsIt() {
        // Given
        status("{\"status\": \"READY\"}");
        status("{\"status\": \"ACTED_ON\"}");

        // When
        ResponseEntity<String> whileFiled = delete(OWNER);
        assertThat(status("{\"status\": \"ARCHIVED\"}").getStatusCode()).isEqualTo(HttpStatus.OK);
        ResponseEntity<String> onceArchived = delete(OWNER);

        // Then
        assertThat(whileFiled.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(whileFiled.getBody()).contains("This draft was marked as filed, so it is kept").contains("\"reason\":\"FILED_IS_KEPT\"");
        assertThat(onceArchived.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(drafts.findAll()).hasSize(1);
        assertThat(revisions.findAll()).hasSize(1);
    }

    @Test
    void delete_whenAnotherAccountAsks_expected400AndKeepsIt() {
        // When / Then
        assertThat(delete(OTHER).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(drafts.findAll()).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({"2023, 2023-24", "2024, 2024-25"})
    void createDraft_whenOnlyTheYearsGainsAreWorkedOut_expected400AndMakesNoWorkspace(int year, String label) {
        // When
        ResponseEntity<String> refused = call(HttpMethod.POST, OWNER, "/profiles/" + profileId + "/workspaces/" + year + "/drafts",
                "{\"label\": \"Old\"}", null);

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("Only capital gains are worked out for " + label);
        assertThat(drafts.findAll()).hasSize(1);
        assertThat(workspaces.findAll()).hasSize(1);
    }

    @Test
    void createDraft_whenTheYearsRulesAreStillToCome_keepsIt() {
        // When
        ResponseEntity<String> early = call(HttpMethod.POST, OWNER, "/profiles/" + profileId + "/workspaces/2027/drafts",
                "{\"label\": \"Next year\"}", null);

        // Then
        assertThat(early.getStatusCode()).as(early.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(drafts.findAll()).hasSize(2);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "landlords | landlordIds | {\"name\": \"Ravi\", \"address\": \"Bengaluru\", \"pan\": \"PQRST5678K\"} | landlord",
            "lenders | lenderIds | {\"name\": \"HDFC\", \"kind\": \"BANK\"} | lender"})
    void deleteReference_whenADraftNamesIt_expected400NamingTheDraftUntilItNoLongerDoes(String route, String list, String body,
            String kind) {
        // Given
        String path = "/profiles/" + profileId + "/" + route;
        String id = JsonMapper.builder().build().readTree(call(HttpMethod.POST, OWNER, path, body, null).getBody()).get("id").asString();
        assertThat(save(naming(list, id), "\"rev-0\"").getStatusCode()).isEqualTo(HttpStatus.OK);

        // When
        ResponseEntity<String> refused = call(HttpMethod.DELETE, OWNER, path + "/" + id, null, null);
        save("[{\"op\": \"remove\", \"path\": \"/thirdParties/" + list + "/0\"}]", "\"rev-1\"");
        ResponseEntity<String> deleted = call(HttpMethod.DELETE, OWNER, path + "/" + id, null, null);

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("As per Form 16").contains("2026-27").contains("names this " + kind)
                .contains("\"reason\":\"NAMED_BY_A_RETURN\"", "\"draftId\":\"" + draftId + "\"", "\"label\":\"As per Form 16\"", "\"taxYearStart\":2026");
        assertThat(deleted.getStatusCode()).as(deleted.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(call(HttpMethod.GET, OWNER, path, null, null).getBody()).isEqualTo("[]");
    }

    @Test
    void changeStatus_whenTheRegimeIsNotOneTheYearOffers_expected400AndNothingStored() {
        // Given — W-395a: any text was stored as the election and written to the history
        status("{\"status\": \"READY\"}");

        // When
        ResponseEntity<String> refused = status("{\"status\": \"ACTED_ON\", \"regimeCode\": \"old regime\"}");

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("TY 2026-27 offers no regime old regime; it offers FIRST_SCHEDULE_RATES, NEW_TAX_REGIME");
        assertThat(refusal(refused).get("reason").asString()).isEqualTo("REGIME_NOT_OFFERED");
        assertThat(refusal(refused).get("regimesOffered").valueStream().map(JsonNode::asString))
                .containsExactly("FIRST_SCHEDULE_RATES", "NEW_TAX_REGIME");
        assertThat(elections.findAll()).isEmpty();
        assertThat(drafts.findById(draftId).orElseThrow().getStatus().name()).isEqualTo("READY");
    }

    @Test
    void changeStatus_whenARegimeComesWithoutActingOn_expected400() {
        // When
        ResponseEntity<String> refused = status("{\"status\": \"READY\", \"regimeCode\": \"FIRST_SCHEDULE_RATES\"}");

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("A regime is elected only when acting on a draft");
        assertThat(refusal(refused).get("reason").asString()).isEqualTo("REGIME_BEFORE_ACTING");
        assertThat(elections.findAll()).isEmpty();
    }

    @Test
    void changeStatus_whenTheStatusIsMissing_expected400NamingIt() {
        // When
        ResponseEntity<String> refused = status("{}");

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("A status change needs a status");
        assertThat(refusal(refused).get("reason").asString()).isEqualTo("STATUS_MISSING");
    }

    @Test
    void createDraft_whenTheLabelIsBlank_answersTheReason() {
        // When
        ResponseEntity<String> refused = call(HttpMethod.POST, OWNER, "/profiles/" + profileId + "/workspaces/2026/drafts", "{\"label\": \" \"}", null);

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refusal(refused).get("reason").asString()).isEqualTo("LABEL_MISSING");
        assertThat(drafts.findAll()).hasSize(1);
    }

    @Test
    void computeAndChooseForm_whenTheRegimeIsMissing_answerTheReason() {
        // When
        ResponseEntity<String> computed = call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/compute", "{}", null);
        ResponseEntity<String> chosen = call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/itr-form", "{\"returnKind\": \"S263_1\"}", null);

        // Then
        assertThat(computed.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refusal(computed).get("reason").asString()).isEqualTo("REGIME_MISSING");
        assertThat(chosen.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refusal(chosen).get("reason").asString()).isEqualTo("REGIME_MISSING");
    }

    @Test
    void createDraft_whenTheBodyNamesAFieldADraftDoesNotHave_expected400() {
        // When — W-395b: the body was read into a map, so an unknown field was dropped silently
        ResponseEntity<String> refused = call(HttpMethod.POST, OWNER, "/profiles/" + profileId + "/workspaces/2026/drafts",
                "{\"label\": \"Second\", \"regime\": \"NEW_TAX_REGIME\"}", null);

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(drafts.findAll()).hasSize(1);
    }

    @Test
    void compute_whenTheBodyNamesAFieldItDoesNotHave_expected400NamingIt() {
        // When — W-396a: the body was read into a map, so an unknown field was dropped and the draft computed
        ResponseEntity<String> refused = call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/compute",
                "{\"regime\": \"NEW_TAX_REGIME\", \"x\": 1}", null);

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("Field 'x' is not one this request accepts");
    }

    @Test
    void chooseForm_whenTheBodyNamesAFieldItDoesNotHave_expected400NamingIt() {
        // When
        ResponseEntity<String> refused = call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/itr-form",
                "{\"regime\": \"NEW_TAX_REGIME\", \"returnKind\": \"S263_1\", \"x\": 1}", null);

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("Field 'x' is not one this request accepts");
    }

    @Test
    void optimise_whenTheBodyLacksItsRequiredFields_expected400NamingEach() {
        // When — W-396a: refused while the body was read, so the caller was told only "could not be read"
        ResponseEntity<String> refused = call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/optimise", "{}", null);

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("'cashFloor' must not be null", "'movable' must not be null", "'residual' must not be null");
    }

    @Test
    void firstFigure_whenTheLabelIsMissing_expected400NamingIt() {
        // When
        ResponseEntity<String> refused = call(HttpMethod.POST, OWNER, "/profiles/" + profileId + "/workspaces/2026/first-figure",
                "{\"grossPay\": {\"amountInRupees\": 1000000}, \"dueDate\": \"2027-07-31\"}", null);

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("A first figure needs /label, the draft's label");
    }

    @Test
    void anyRoute_whenAnotherAccountNamesTheDraftUnderItsOwnPath_expected400() {
        // When / Then
        ResponseEntity<String> read = call(HttpMethod.GET, OTHER, "/drafts/" + draftId, null, null);
        assertThat(read.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refusal(read).get("reason").asString()).isEqualTo("NO_SUCH_DRAFT");
        ResponseEntity<String> absent = call(HttpMethod.GET, OWNER, "/drafts/no-such-draft", null, null);
        assertThat(absent.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refusal(absent).get("reason").asString()).isEqualTo("NO_SUCH_DRAFT");
        assertThat(call(HttpMethod.PATCH, OTHER, "/drafts/" + draftId, ADD_EMPLOYMENT.formatted("1"), "\"rev-0\"")
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void createDraft_whenFiveAreMadeForOneYear_keepsThemAll() {
        // Given — T11-1: the first made in aDraft
        for (int label = 2; label <= 5; label++) {
            call(HttpMethod.POST, OWNER, "/profiles/" + profileId + "/workspaces/2026/drafts", "{\"label\": \"Draft " + label + "\"}", null);
        }

        // When / Then
        assertThat(drafts.findAll()).hasSize(5);
        assertThat(workspaces.findAll()).hasSize(1);
    }

    @Test
    void patch_whenTwoSavesRaceOnOnePath_oneWinsAndTheOtherNamesThePath() throws Exception {
        // Given — T11-2
        ExecutorService threads = Executors.newFixedThreadPool(2);
        Callable<ResponseEntity<String>> save = () -> save(ADD_EMPLOYMENT.formatted("1"), "\"rev-0\"");

        // When
        List<ResponseEntity<String>> both = threads.invokeAll(List.of(save, save)).stream().map(DraftIntegrationTest::resultOf).toList();
        threads.shutdown();

        // Then
        assertThat(both).extracting(ResponseEntity::getStatusCode).containsExactlyInAnyOrder(HttpStatus.OK, HttpStatus.CONFLICT);
        String loser = both.stream().filter(r -> r.getStatusCode() == HttpStatus.CONFLICT).findFirst().orElseThrow().getBody();
        assertThat(loser).contains("\"conflictingPaths\":[\"/entered/employments/-\"]");
        assertThat(revisions.findAll()).hasSize(2);
    }

    private static ResponseEntity<String> resultOf(Future<ResponseEntity<String>> future) {
        try {
            return future.get();
        } catch (InterruptedException | ExecutionException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void patch_whenTheWinningSaveCommitsDuringTheRetry_namesTheConflictingPath() throws Exception {
        // Given — W-310: revision 1 written by another save whose transaction has not committed
        ExecutorService threads = Executors.newFixedThreadPool(2);
        CountDownLatch written = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<?> winner = threads.submit(() -> heldSave(written, release));
        assertThat(written.await(10, TimeUnit.SECONDS)).isTrue();

        // When — the winner commits 100 ms after the loser is sent, inside the loser's retries
        Future<ResponseEntity<String>> loser = threads.submit(() -> save(ADD_EMPLOYMENT.formatted("2"), "\"rev-0\""));
        Thread.sleep(100);
        release.countDown();
        ResponseEntity<String> answer = loser.get(10, TimeUnit.SECONDS);
        winner.get(10, TimeUnit.SECONDS);
        threads.shutdown();

        // Then
        assertThat(answer.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(answer.getBody()).contains("moved on to revision 1", "\"reason\":\"MOVED_ON\"", "\"conflictingPaths\":[\"/entered/employments/-\"]");
        assertThat(revisions.findAll()).hasSize(2);
    }

    @Test
    void patch_whenTheWinningSaveOutlastsEveryRetry_saysItHadNotFinished() throws Exception {
        // Given — W-310: revision 1 written by another save held open until the loser has its answer
        ExecutorService threads = Executors.newSingleThreadExecutor();
        CountDownLatch written = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<?> winner = threads.submit(() -> heldSave(written, release));
        assertThat(written.await(10, TimeUnit.SECONDS)).isTrue();

        // When
        ResponseEntity<String> answer = save(ADD_EMPLOYMENT.formatted("2"), "\"rev-0\"");
        release.countDown();
        winner.get(10, TimeUnit.SECONDS);
        threads.shutdown();

        // Then
        assertThat(answer.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(answer.getBody()).contains("Another save of this draft had not finished; read the draft and send again", "\"reason\":\"SAVE_NOT_FINISHED\"")
                .doesNotContain("moved on to revision");
        assertThat(revisions.findAll()).hasSize(2);
    }

    @Test
    void patch_whenItCollidesWithAnotherSave_logsTheFailureWithoutTheDraft(CapturedOutput output) throws Exception {
        // Given — W-890: the failed insert was logged with its values, so the whole draft was in the log
        ExecutorService threads = Executors.newSingleThreadExecutor();
        CountDownLatch written = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<?> winner = threads.submit(() -> heldSave(written, release));
        assertThat(written.await(10, TimeUnit.SECONDS)).isTrue();

        // When
        ResponseEntity<String> answer = save(ADD_EMPLOYMENT.formatted("7654321"), "\"rev-0\"");
        release.countDown();
        winner.get(10, TimeUnit.SECONDS);
        threads.shutdown();

        // Then — 55P03 is PostgreSQL's lock_not_available: the loser's wait on the winner's row timed out
        assertThat(answer.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(output.getAll()).contains("SQLState: 55P03").doesNotContain("7654321");
    }

    /** Writes revision 1 inside a transaction that stays open until released, so the race is the same on every run. */
    private void heldSave(CountDownLatch written, CountDownLatch release) {
        JsonNode patch = JsonMapper.builder().build().readTree(ADD_EMPLOYMENT.formatted("1"));
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            draftService.patch(OWNER, draftId, 0, patch);
            // JPA holds the insert until commit; written means written, as Mongo's insert was at once
            status.flush();
            written.countDown();
            try {
                assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        });
    }

    @Test
    void patch_whenSavesTouchDisjointPaths_theLoserResendsAndBothApply() {
        // Given — T11-3
        save("[{\"op\": \"replace\", \"path\": \"/filing/dueDate\", \"value\": \"2027-07-31\"}]", "\"rev-0\"");
        String other = ADD_EMPLOYMENT.formatted("500");

        // When
        ResponseEntity<String> stale = save(other, "\"rev-0\"");
        ResponseEntity<String> resent = save(other, "\"rev-1\"");

        // Then
        assertThat(stale.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(stale.getBody()).contains("\"conflictingPaths\":[]");
        assertThat(resent.getHeaders().getETag()).isEqualTo("\"rev-2\"");
        assertThat(resent.getBody()).contains("2027-07-31", "500");
    }

    @Test
    void inputsAt_whenEachSaveIsReplayed_isByteIdenticalToWhatWasRead() {
        // Given — T11-4
        String blank = drafts.findAll().getFirst().getInputsJson();
        save(ADD_EMPLOYMENT.formatted("100"), "\"rev-0\"");
        String first = drafts.findAll().getFirst().getInputsJson();
        save(ADD_EMPLOYMENT.formatted("200"), "\"rev-1\"");

        // When / Then
        assertThat(call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/revisions/0", null, null).getBody()).isEqualTo(blank);
        assertThat(call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/revisions/1", null, null).getBody()).isEqualTo(first);
    }

    @Test
    void patch_whenAFigureIsSaved_storesTheDraftAndItsRevisionsPlainAndRecordsTheirReads() {
        // Given
        save(ADD_EMPLOYMENT.formatted("175000"), "\"rev-0\"");

        // When
        call(HttpMethod.GET, OWNER, "/drafts/" + draftId, null, null);
        String atOne = call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/revisions/1", null, null).getBody();

        // Then — stored plain since W-428a (D-1036): the figure is in the stored draft and in revision 1 (revision 0 is the
        // blank draft); O4: the save's answer (W-480), the GET and the revision read recorded
        assertThat(atOne).contains("175000");
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        assertThat(jdbc.queryForObject("SELECT inputs_json FROM tax.tax_filing_drafts", String.class)).contains("175000", "BASIC")
                .doesNotContain("k1:");
        assertThat(jdbc.queryForMap("SELECT * FROM tax.tax_draft_revisions WHERE revision_number = 1").toString()).contains("175000", "BASIC");
        jdbc.queryForList("SELECT * FROM tax.tax_draft_revisions").forEach(stored -> assertThat(stored.toString()).doesNotContain("k1:"));
        assertThat(accessRecords.findAll())
                .extracting(AccessRecord::getSubject, AccessRecord::getSubjectId)
                .containsExactlyInAnyOrder(tuple(ReadSubject.DRAFT, draftId), tuple(ReadSubject.DRAFT, draftId),
                        tuple(ReadSubject.DRAFT_REVISION, draftId));
    }

    /** A salary, a tenancy for the whole of TY 2026-27 and a due date, saved as revision 1. */
    private void renting() {
        ResponseEntity<String> saved = save("""
                [{"op": "add", "path": "/entered/employments/-", "value": {
                  "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 1600000}}],
                  "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
                  "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}},
                 {"op": "add", "path": "/entered/tenancies/-", "value": {
                  "occupied": {"from": "2026-04-01", "to": "2027-03-31"}, "location": "MUMBAI",
                  "ownedByAssessee": false, "rentPaid": {"amountInRupees": 960000}}},
                 {"op": "replace", "path": "/filing/dueDate", "value": "2027-07-31"}]""", "\"rev-0\"");
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
    }

    private JsonNode computed() {
        ResponseEntity<String> computed = call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/compute",
                "{\"regime\": \"FIRST_SCHEDULE_RATES\"}", null);
        assertThat(computed.getStatusCode()).as(computed.getBody()).isEqualTo(HttpStatus.OK);
        return JsonMapper.builder().build().readTree(computed.getBody()).get("tax");
    }

    /** W-119 C6a: what a person can show is the product's record; recording it changes no figure and no fingerprint. */
    @Test
    void patch_whenEvidenceIsRecorded_keepsItInTheRevisionAndMovesNoFigureOrFingerprint() {
        // Given — computed before any evidence is recorded
        renting();
        JsonNode before = computed();

        // When — eight of the tenancy's twelve months receipted
        ResponseEntity<String> saved = save(
                "[{\"op\": \"add\", \"path\": \"/evidence\", \"value\": {\"receiptedMonths\": [8]}}]", "\"rev-1\"");
        JsonNode after = computed();

        // Then
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(JsonMapper.builder().build().readTree(saved.getBody()).at("/inputs/evidence/receiptedMonths/0").asInt())
                .isEqualTo(8);
        assertThat(call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/revisions/2", null, null).getBody())
                .contains("\"receiptedMonths\":[8]");
        assertThat(after.get("inputsFingerprint")).isEqualTo(before.get("inputsFingerprint"));
        assertThat(after.get("totalIncome")).isEqualTo(before.get("totalIncome"));
        assertThat(after.get("finalAmount")).isEqualTo(before.get("finalAmount"));
        assertThat(after.get("trace")).isEqualTo(before.get("trace"));
    }

    /** W-119b1: evidence for a donation is the product's record too; recording it moves no figure and no fingerprint. */
    @Test
    void patch_whenChapterViiiEvidenceIsRecorded_keepsItAndMovesNoFigureOrFingerprint() {
        // Given — a ₹10,000 donation to a named fund, computed before any evidence of it
        renting();
        ResponseEntity<String> donated = save("[{\"op\": \"add\", \"path\": \"/entered/donations/-\", \"value\":"
                + " {\"clause\": \"NAMED_FUND\", \"amount\": {\"amountInRupees\": 10000}, \"paidInCash\": false,"
                + " \"reportedByDonee\": false}}]", "\"rev-1\"");
        assertThat(donated.getStatusCode()).as(donated.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode before = computed();

        // When — a receipt for ₹4,000 of it
        ResponseEntity<String> saved = save("[{\"op\": \"add\", \"path\": \"/evidence/chapterViii\", \"value\":"
                + " {\"donations\": [{\"amountInRupees\": 4000}]}}]", "\"rev-2\"");
        JsonNode after = computed();
        ResponseEntity<String> beyond;
        List<String> logged;
        try (LogCapture logs = LogCapture.on(ControllerAdviser.class)) {
            beyond = save("[{\"op\": \"replace\", \"path\":"
                    + " \"/evidence/chapterViii/donations/0/amountInRupees\", \"value\": 12000}]", "\"rev-3\"");
            logged = logs.warnings();
        }

        // Then
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/revisions/3", null, null).getBody())
                .contains("\"chapterViii\":{\"donations\":[{\"amountInRupees\":4000}]}");
        assertThat(after.get("inputsFingerprint")).isEqualTo(before.get("inputsFingerprint"));
        assertThat(after.get("finalAmount")).isEqualTo(before.get("finalAmount"));
        assertThat(after.get("trace")).isEqualTo(before.get("trace"));
        assertThat(beyond.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(beyond.getBody()).contains("/evidence/chapterViii/donations/0 must be from nil to what entry 0 states");
        assertThat(refusal(beyond).get("reason").asString()).isEqualTo("PROOF_BEYOND_CLAIM");
        assertThat(refusal(beyond).at("/mostAmount/amountInRupees").decimalValue()).isEqualByComparingTo("10000");
        assertThat(logged).singleElement().asString().isEqualTo("WARN DraftEntryRefusal PROOF_BEYOND_CLAIM");
    }

    @Test
    void patch_whenEvidenceDoesNotFitTheEntries_expected400NamingIt() {
        // Given
        renting();

        // When — thirteen months of a twelve-month tenancy; months for two tenancies when one is entered
        ResponseEntity<String> beyond = save(
                "[{\"op\": \"add\", \"path\": \"/evidence\", \"value\": {\"receiptedMonths\": [13]}}]", "\"rev-1\"");
        ResponseEntity<String> unmatched = save(
                "[{\"op\": \"add\", \"path\": \"/evidence\", \"value\": {\"receiptedMonths\": [8, 8]}}]", "\"rev-1\"");

        // Then
        assertThat(beyond.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(beyond.getBody()).contains("/evidence/receiptedMonths/0", "12 months");
        assertThat(unmatched.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(unmatched.getBody()).contains("/evidence/receiptedMonths holds 2 but /entered/tenancies holds 1");
    }

    @Test
    void claimIntegrity_whenSixMonthsAreReceipted_showsTheGapAndMovesNothingStored() {
        // Given — basic 16,00,000, HRA 4,80,000, rent 9,60,000 in Mumbai, the old regime elected; computed once, so one
        // computation is stored. Rent for six of twelve months is 4,80,000, less a tenth of salary 1,60,000 is 3,20,000,
        // under Mumbai's half of salary 8,00,000 and the allowance 4,80,000: 4,80,000 allowed, 3,20,000 evidenced, 1,60,000
        renting();
        save("""
                [{"op": "add", "path": "/entered/employments/0/components/-",
                  "value": {"code": {"value": "HRA"}, "annualAmount": {"amountInRupees": 480000}}},
                 {"op": "add", "path": "/evidence", "value": {"receiptedMonths": [6]}}]""", "\"rev-1\"");
        status("{\"status\": \"READY\"}");
        status("{\"status\": \"ACTED_ON\", \"regimeCode\": \"FIRST_SCHEDULE_RATES\"}");
        String fingerprint = computed().get("inputsFingerprint").asString();
        long stored = computations.count();

        // When
        ResponseEntity<String> response = call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/claim-integrity", null, null);

        // Then
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode panel = JsonMapper.builder().build().readTree(response.getBody());
        assertThat(panel.get("rows").size()).isEqualTo(1);
        assertThat(panel.at("/rows/0/rule").asString()).isEqualTo("SAL-HOUSE-RENT-ALLOWANCE");
        assertThat(panel.at("/rows/0/allowed/amountInRupees").decimalValue()).isEqualByComparingTo("480000");
        assertThat(panel.at("/rows/0/evidenced/amountInRupees").decimalValue()).isEqualByComparingTo("320000");
        assertThat(panel.at("/rows/0/gap/amountInRupees").decimalValue()).isEqualByComparingTo("160000");
        assertThat(panel.at("/rows/0/says").toString()).contains("6 months not yet receipted", "No landlord is linked to the tenancy");
        assertThat(panel.at("/rows/0/standing").asString()).isEqualTo("NOT_YET_EVIDENCED");
        assertThat(panel.at("/rows/0/missing/0/kind").asString()).isEqualTo("RENT_RECEIPTS");
        assertThat(panel.at("/rows/0/missing/0/outstanding/months").asInt()).isEqualTo(6);
        assertThat(panel.at("/rows/0/unsupportedTenancies/0/gap").asString()).isEqualTo("NOT_LINKED");
        assertThat(panel.at("/rows/0/unsupportedTenancies/0/to").asString()).isEqualTo("2027-03-31");
        assertThat(panel.get("notIncluded").toString()).doesNotContain("landlords together").doesNotContain("W-119b1");
        assertThat(computations.count()).isEqualTo(stored);
        assertThat(computed().get("inputsFingerprint").asString()).isEqualTo(fingerprint);
    }

    @Test
    void documentChecklist_whenSixMonthsAreReceipted_namesWhatIsMissingAndWhomToAskAndStoresNothing() {
        // Given — basic 16,00,000, HRA 4,80,000, rent 9,60,000 in Mumbai (above r.205(2) Sl. 1's 1,00,000, so the
        // landlord's particulars are asked), six of twelve months receipted, no landlord linked; computed once
        renting();
        save("""
                [{"op": "add", "path": "/entered/employments/0/components/-",
                  "value": {"code": {"value": "HRA"}, "annualAmount": {"amountInRupees": 480000}}},
                 {"op": "add", "path": "/evidence", "value": {"receiptedMonths": [6]}}]""", "\"rev-1\"");
        status("{\"status\": \"READY\"}");
        status("{\"status\": \"ACTED_ON\", \"regimeCode\": \"FIRST_SCHEDULE_RATES\"}");
        String fingerprint = computed().get("inputsFingerprint").asString();
        long stored = computations.count();

        // When
        ResponseEntity<String> response =
                call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/document-checklist", null, null);

        // Then — 12 − 6 = 6 months outstanding; the landlord is asked for their particulars
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode checklist = JsonMapper.builder().build().readTree(response.getBody());
        JsonNode rent = null;
        for (JsonNode claim : checklist.get("claims")) {
            if (claim.get("rule").asString().equals("SAL-HOUSE-RENT-ALLOWANCE")) {
                rent = claim.get("documents");
            }
        }
        assertThat(rent).as(response.getBody()).isNotNull();
        assertThat(rent.at("/0/name").asString()).isEqualTo("Rent receipts");
        assertThat(rent.at("/0/state").asString()).isEqualTo("NOT_HELD");
        assertThat(rent.at("/0/outstanding/months").asLong()).isEqualTo(6L);
        assertThat(rent.at("/1/name").asString()).isEqualTo("Your landlord's particulars");
        assertThat(rent.at("/1/state").asString()).isEqualTo("NOT_HELD");
        assertThat(rent.at("/1/from").asString()).isEqualTo("LANDLORD");
        assertThat(rent.at("/1/unsupportedTenancies/0/gap").asString()).isEqualTo("NOT_LINKED");
        assertThat(rent.at("/1/unsupportedTenancies/0/to").asString()).isEqualTo("2027-03-31");
        assertThat(rent.at("/1/unsupportedLoans").size()).isZero();
        assertThat(checklist.get("notIncluded").toString()).contains("not yet catalogued");
        assertThat(computations.count()).isEqualTo(stored);
        assertThat(computed().get("inputsFingerprint").asString()).isEqualTo(fingerprint);
    }

    @Test
    void previewFirstFigure_whenGrossPayAndADueDateAreGiven_showsTheSameFiguresAndKeepsNoDraft() {
        // Given — the figures worked out in the first figure's own test: nil under the new regime, 1,63,800 (88,920 at least) under the old
        long draftsBefore = drafts.count();
        long revisionsBefore = revisions.count();
        long computationsBefore = computations.count();

        // When
        String body = "{\"grossPay\": {\"amountInRupees\": 1200000}, \"dueDate\": \"2027-07-31\"}";
        ResponseEntity<String> preview = call(HttpMethod.POST, OWNER, "/profiles/" + profileId + "/workspaces/2026/first-figure/preview", body, null);

        // Then
        assertThat(preview.getStatusCode()).as(preview.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode figures = JsonMapper.builder().build().readTree(preview.getBody()).get("figures");
        assertThat(figures.size()).isEqualTo(2);
        assertThat(figures.at("/0/regime").asString()).isEqualTo("NEW_TAX_REGIME");
        assertThat(figures.at("/0/figures/bill/amountInRupees").decimalValue()).isEqualByComparingTo("0");
        assertThat(figures.at("/1/regime").asString()).isEqualTo("FIRST_SCHEDULE_RATES");
        assertThat(figures.at("/1/figures/bill/amountInRupees").decimalValue()).isEqualByComparingTo("163800");
        assertThat(figures.at("/1/band/lower/amountInRupees").decimalValue()).isEqualByComparingTo("88920");
        assertThat(preview.getBody()).doesNotContain("receipt", "draftId");
        assertThat(drafts.count()).isEqualTo(draftsBefore);
        assertThat(revisions.count()).isEqualTo(revisionsBefore);
        assertThat(computations.count()).isEqualTo(computationsBefore);
        assertThat(call(HttpMethod.POST, OWNER, "/profiles/" + profileId + "/workspaces/2026/first-figure/preview",
                "{\"dueDate\": \"2027-07-31\"}", null).getBody()).contains("A first figure needs /grossPay");
    }

    @Test
    void firstFigure_whenGrossPayAndADueDateAreGiven_computesBothRegimesCoarseAndAnswersStepOne() throws Exception {
        // Given — gross pay 12,00,000, the return due 31-07-2027, the profile born 1985

        // When
        ResponseEntity<String> response = call(HttpMethod.POST, OWNER, "/profiles/" + profileId + "/workspaces/2026/first-figure",
                """
                {"label": "First figure", "grossPay": {"amountInRupees": 1200000}, "dueDate": "2027-07-31"}""", null);

        // Then — new regime: 11,25,000 taxable, 20,000 + 32,500 = 52,500, all rebated (≤ 60,000): 0. Old regime:
        // 11,50,000 taxable, 1,12,500 + 45,000 = 1,57,500 + cess 6,300 = 1,63,800; band down to 88,920 (W-122b's rooms)
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode first = JsonMapper.builder().build().readTree(response.getBody());
        String created = first.get("draftId").asString();
        assertThat(first.get("revision").asInt()).isEqualTo(1);
        assertThat(first.get("figures").size()).isEqualTo(2);
        JsonNode byDefault = first.at("/figures/0");
        assertThat(byDefault.at("/tax/regime").asString()).isEqualTo("NEW_TAX_REGIME");
        assertThat(byDefault.at("/tax/bill/amountInRupees").decimalValue()).isEqualByComparingTo("0");
        assertThat(byDefault.get("coarse").asBoolean()).isTrue();
        JsonNode old = first.at("/figures/1");
        assertThat(old.at("/tax/regime").asString()).isEqualTo("FIRST_SCHEDULE_RATES");
        assertThat(old.at("/tax/bill/amountInRupees").decimalValue()).isEqualByComparingTo("163800");
        assertThat(old.get("coarse").asBoolean()).isTrue();
        assertThat(old.at("/band/lower/amountInRupees").decimalValue()).isEqualByComparingTo("88920");
        assertThat(computations.count()).isEqualTo(2);
        JsonNode steps = JsonMapper.builder().build().readTree(
                call(HttpMethod.GET, OWNER, "/drafts/" + created + "/onboarding", null, null).getBody());
        assertThat(steps.at("/steps/0/answered").asBoolean()).isTrue();
        assertThat(steps.at("/next").asString()).isEqualTo("PAY_STRUCTURE_AND_RENT");
    }

    @Test
    void compareRegimes_whenAStepIsOpenAndThenAllAreAnswered_isCoarseAndThenNot() throws Exception {
        // Given — an employment and a due date, no onboarding step answered
        renting();

        // When
        JsonNode open = JsonMapper.builder().build().readTree(
                call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/compare-regimes", null, null).getBody());
        save("""
                [{"op": "add", "path": "/onboarding/answered/-", "value": "PAY"},
                 {"op": "add", "path": "/onboarding/answered/-", "value": "PAY_STRUCTURE_AND_RENT"},
                 {"op": "add", "path": "/onboarding/answered/-", "value": "EMPLOYER_FUNDS"},
                 {"op": "add", "path": "/onboarding/answered/-", "value": "INVESTMENTS_AND_INSURANCE"},
                 {"op": "add", "path": "/onboarding/answered/-", "value": "OTHER_INCOME_AND_PROPERTY"}]""", "\"rev-1\"");
        JsonNode answered = JsonMapper.builder().build().readTree(
                call(HttpMethod.POST, OWNER, "/drafts/" + draftId + "/compare-regimes", null, null).getBody());

        // Then — the engine's fields as before, the label beside them
        assertThat(open.get("chosen").asString()).isNotBlank();
        assertThat(open.get("priced").size()).isPositive();
        assertThat(open.get("coarse").asBoolean()).isTrue();
        assertThat(open.get("says").asString()).startsWith("This is a coarse figure");
        assertThat(answered.get("coarse").asBoolean()).isFalse();
        assertThat(answered.path("says").isNull() || answered.path("says").isMissingNode()).isTrue();
    }

    @Test
    void firstFigure_whenNoDueDateIsGiven_expected400AndCreatesNoDraft() {
        // Given
        long draftsBefore = drafts.count();

        // When
        ResponseEntity<String> response = call(HttpMethod.POST, OWNER, "/profiles/" + profileId + "/workspaces/2026/first-figure",
                "{\"label\": \"First figure\", \"grossPay\": {\"amountInRupees\": 1200000}}", null);

        // Then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("/dueDate");
        assertThat(drafts.count()).isEqualTo(draftsBefore);
    }

    @Test
    void documentChecklist_whenAnotherAccountAsks_expected400() {
        // When / Then
        assertThat(call(HttpMethod.GET, OTHER, "/drafts/" + draftId + "/document-checklist", null, null).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void claimIntegrity_whenAnotherAccountAsks_expected400() {
        // When / Then
        assertThat(call(HttpMethod.GET, OTHER, "/drafts/" + draftId + "/claim-integrity", null, null).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    /** W-122a C1a: which steps are answered is the product's record; marking one changes no figure and no fingerprint. */
    @Test
    void patch_whenAnOnboardingStepIsAnswered_keepsItInTheRevisionAndMovesNoFigureOrFingerprint() {
        // Given — computed before any step is answered
        renting();
        JsonNode before = computed();

        // When — step 4 answered: nothing to invest
        ResponseEntity<String> saved = save("[{\"op\": \"add\", \"path\": \"/onboarding/answered/-\","
                + " \"value\": \"INVESTMENTS_AND_INSURANCE\"}]", "\"rev-1\"");
        JsonNode after = computed();
        ResponseEntity<String> read = call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/onboarding", null, null);

        // Then
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(call(HttpMethod.GET, OWNER, "/drafts/" + draftId + "/revisions/2", null, null).getBody())
                .contains("\"answered\":[\"INVESTMENTS_AND_INSURANCE\"]");
        assertThat(after.get("inputsFingerprint")).isEqualTo(before.get("inputsFingerprint"));
        assertThat(after.get("finalAmount")).isEqualTo(before.get("finalAmount"));
        assertThat(after.get("trace")).isEqualTo(before.get("trace"));
        assertThat(read.getStatusCode()).as(read.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode onboarding = JsonMapper.builder().build().readTree(read.getBody());
        assertThat(onboarding.get("revision").asInt()).isEqualTo(2);
        assertThat(onboarding.get("next").asString()).isEqualTo("PAY");
        assertThat(onboarding.at("/steps/3/step").asString()).isEqualTo("INVESTMENTS_AND_INSURANCE");
        assertThat(onboarding.at("/steps/3/answered").asBoolean()).isTrue();
        assertThat(onboarding.at("/steps/0/answered").asBoolean()).isFalse();
    }

    @Test
    void patch_whenAnOnboardingStepIsUnknownOrTheRevisionStale_isRefused() {
        // Given
        renting();

        // When
        ResponseEntity<String> unknown = save(
                "[{\"op\": \"add\", \"path\": \"/onboarding/answered/-\", \"value\": \"SALARY\"}]", "\"rev-1\"");
        ResponseEntity<String> stale = save(
                "[{\"op\": \"add\", \"path\": \"/onboarding/answered/-\", \"value\": \"PAY\"}]", "\"rev-0\"");

        // Then
        assertThat(unknown.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(unknown.getBody()).contains("/onboarding/answered");
        assertThat(stale.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void onboarding_whenAnotherAccountAsks_expected400() {
        // When / Then
        assertThat(call(HttpMethod.GET, OTHER, "/drafts/" + draftId + "/onboarding", null, null).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
