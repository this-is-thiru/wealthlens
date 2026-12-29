package com.thiru.wealthlens.tax.planning.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.planning.profile.FamilyMemberRepository;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileReferenceService;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileService;
import com.thiru.wealthlens.tax.planning.protection.TaxAccessLog;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Old draft revisions replay only where exact; new full states start the read and are never replayed past (W-578). */
@ExtendWith(MockitoExtension.class)
class DraftRevisionReplayTest {

    private static final String EMAIL = "drafter@example.com";
    private static final String DRAFT_ID = "draft-1";
    private static final String PROFILE_ID = "profile-1";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Mock
    private TaxProfileService taxProfileService;
    @Mock
    private TaxProfileReferenceService thirdPartyReferences;
    @Mock
    private TaxYearWorkspaceRepository workspaceRepository;
    @Mock
    private FilingDraftRepository draftRepository;
    @Mock
    private DraftRevisionRepository revisionRepository;
    @Mock
    private RegimeElectionHistoryRepository electionHistoryRepository;
    @Mock
    private TaxAccessLog taxAccessLog;
    @Mock
    private Clock clock;
    @Mock
    private TaxLaw taxLaw;
    @Mock
    private FamilyMemberRepository familyMemberRepository;
    @InjectMocks
    private DraftService draftService;

    @BeforeEach
    void emptyFamily() {
        lenient().when(familyMemberRepository.findByProfileIdOrderByAuditMetadataCreatedAtAscIdAsc(PROFILE_ID))
                .thenReturn(List.of());
    }

    private void draft(String inputsJson, int currentRevision) {
        FilingDraft draft = new FilingDraft();
        draft.setId(DRAFT_ID);
        draft.setProfileId(PROFILE_ID);
        draft.setCurrentRevision(currentRevision);
        draft.setInputsJson(inputsJson);
        when(draftRepository.findById(DRAFT_ID)).thenReturn(java.util.Optional.of(draft));
    }

    private static DraftRevision full(int number, String state) {
        DraftRevision revision = new DraftRevision();
        revision.setRevisionNumber(number);
        revision.setFullStateJson(state);
        return revision;
    }

    private static DraftRevision patch(int number, String patch) {
        DraftRevision revision = new DraftRevision();
        revision.setRevisionNumber(number);
        revision.setChangeSetJson(patch);
        return revision;
    }

    @Test
    void inputsAt_whenAnOldReplayCannotRebuild_refusesNamingThatItPredatesEntryIds() {
        // Given — revision 1 is an old patch removing an employment that does not exist
        draft("{\"entered\":{\"employments\":[]}}", 1);
        when(revisionRepository.findByDraftIdOrderByRevisionNumber(DRAFT_ID)).thenReturn(List.of(
                full(0, "{\"entered\":{\"employments\":[],\"gifts\":[]}}"),
                patch(1, "[{\"op\":\"remove\",\"path\":\"/entered/employments/3\"}]")));

        // When / Then
        assertThatThrownBy(() -> draftService.inputsAt(EMAIL, DRAFT_ID, 1))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("This revision predates entry ids and cannot be shown exactly");
        assertThat(RefusalFacts.of(() -> draftService.inputsAt(EMAIL, DRAFT_ID, 1)))
                .isEqualTo(new DraftRefusal(DraftRefusal.Reason.REVISION_TOO_OLD, Optional.empty(), List.of()));
    }

    @Test
    void inputsAt_whenAnOldReplayHasAPositionalLinkAfterARemoval_refusesRatherThanShowingTheWrongEntry() {
        // Given — rev1 adds two employments and a gift on position 1; rev2 removes position 0
        String added = "[{\"op\":\"add\",\"path\":\"/entered/employments/-\",\"value\":{\"id\":\"a\"}},"
                + "{\"op\":\"add\",\"path\":\"/entered/employments/-\",\"value\":{\"id\":\"b\"}},"
                + "{\"op\":\"add\",\"path\":\"/entered/gifts/-\",\"value\":{\"employment\":1,\"amount\":1}}]";
        String removed = "[{\"op\":\"remove\",\"path\":\"/entered/employments/0\"}]";
        draft("{\"entered\":{\"employments\":[{\"id\":\"b\"}],\"gifts\":[{\"employmentId\":\"b\",\"amount\":1}]}}", 2);
        when(revisionRepository.findByDraftIdOrderByRevisionNumber(DRAFT_ID)).thenReturn(List.of(
                full(0, "{\"entered\":{\"employments\":[],\"gifts\":[]}}"),
                patch(1, added),
                patch(2, removed)));

        // When / Then — neither the revision before the removal nor after it is shown with a link that may be wrong
        assertThatThrownBy(() -> draftService.inputsAt(EMAIL, DRAFT_ID, 1))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("This revision predates entry ids and cannot be shown exactly");
        assertThatThrownBy(() -> draftService.inputsAt(EMAIL, DRAFT_ID, 2))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("This revision predates entry ids and cannot be shown exactly");
    }

    @Test
    void inputsAt_whenARevisionStoredFullState_startsThereAndNeverReplaysAnOldPatchBeforeIt() {
        // Given — rev1's old patch would fail if replayed; rev2 stores the full state as saved
        draft("{\"entered\":{\"employments\":[{\"id\":\"e\"}]}}", 2);
        when(revisionRepository.findByDraftIdOrderByRevisionNumber(DRAFT_ID)).thenReturn(List.of(
                full(0, "{\"entered\":{\"employments\":[],\"gifts\":[]}}"),
                patch(1, "[{\"op\":\"remove\",\"path\":\"/entered/employments/9\"}]"),
                full(2, "{\"entered\":{\"employments\":[{\"id\":\"e\"}]}}")));

        // When
        JsonNode state = draftService.inputsAt(EMAIL, DRAFT_ID, 2);

        // Then
        assertThat(state.at("/entered/employments/0/id").asString()).isEqualTo("e");
    }

    @Test
    void inputsAt_whenAnOldPositionalLinkHasNoRemoval_isShownWithItsDeterministicId() {
        // Given — rev1 adds an employment and a gift by position, nothing removed since
        draft("{\"entered\":{\"employments\":[{\"id\":\"employment-0\"}],\"gifts\":[{\"employmentId\":\"employment-0\"}]}}", 1);
        when(revisionRepository.findByDraftIdOrderByRevisionNumber(DRAFT_ID)).thenReturn(List.of(
                full(0, "{\"entered\":{\"employments\":[],\"gifts\":[]}}"),
                patch(1, "[{\"op\":\"add\",\"path\":\"/entered/employments/-\",\"value\":{}},"
                        + "{\"op\":\"add\",\"path\":\"/entered/gifts/-\",\"value\":{\"employment\":0}}]")));

        // When
        JsonNode state = draftService.inputsAt(EMAIL, DRAFT_ID, 1);

        // Then
        assertThat(state.at("/entered/gifts/0/employmentId").asString()).isEqualTo("employment-0");
    }
}
