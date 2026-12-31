package com.thiru.wealthlens.tax.planning.workspace;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.engine.api.DeclarationQuestion;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.profile.FamilyMember;
import com.thiru.wealthlens.tax.planning.profile.FamilyMemberRepository;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileReferenceService;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileService;
import com.thiru.wealthlens.tax.planning.protection.ReadSubject;
import com.thiru.wealthlens.tax.planning.protection.TaxAccessLog;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * Workspaces, drafts and their revisions ({@code DR 11} F2, F3, F5). Every path first proves the profile is this account's. A save
 * writes its revision before the draft: the unique revision key is what turns two racing saves into one winner, and the loser's
 * failure ends its transaction, so the controller asks for the conflict afterwards.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class DraftService {

    /** How long one save attempt waits on a racing one; a choice, not a sourced figure (W-337f plan). */
    private static final String RACE_WAIT = "100ms";

    private final TaxProfileService taxProfileService;
    private final TaxProfileReferenceService thirdPartyReferences;
    private final TaxYearWorkspaceRepository workspaceRepository;
    private final FilingDraftRepository draftRepository;
    private final DraftRevisionRepository revisionRepository;
    private final RegimeElectionHistoryRepository electionHistoryRepository;
    private final TaxAccessLog taxAccessLog;
    private final Clock clock;
    private final TaxLaw taxLaw;
    private final FamilyMemberRepository familyMemberRepository;

    /** The profile's workspace for the year; a read never makes one (W-410, D-986), so asking for a year not started is refused. */
    public TaxYearWorkspace workspace(String email, String profileId, int taxYearStart) {
        taxProfileService.owned(email, profileId);
        return workspaceRepository.findByProfileIdAndTaxYearStart(profileId, taxYearStart)
                .orElseThrow(() -> DraftRefusal.of(DraftRefusal.Reason.YEAR_NOT_STARTED, "This profile has no workspace for that year"));
    }

    /** The workspace a new draft goes into, made with the year's first draft. */
    private TaxYearWorkspace workspaceMadeIfAbsent(String email, String profileId, int taxYearStart) {
        taxProfileService.owned(email, profileId);
        return workspaceRepository.findByProfileIdAndTaxYearStart(profileId, taxYearStart)
                .orElseGet(() -> create(profileId, taxYearStart));
    }

    private TaxYearWorkspace create(String profileId, int taxYearStart) {
        TaxYearWorkspace workspace = new TaxYearWorkspace();
        workspace.setId(UUID.randomUUID().toString());
        workspace.setNewlyCreated(true);
        workspace.setProfileId(profileId);
        workspace.setTaxYearStart(taxYearStart);
        return workspaceRepository.save(workspace);
    }

    /**
     * The questions a draft for the year may answer at {@code /filing/declarations}; empty for a year no pack ships (W-090a2).
     * The year's law, not the person's data, so no read is recorded.
     */
    public List<DeclarationQuestion> declarations(int taxYearStart) {
        return taxLaw.declarations(TaxYearId.of(taxYearStart));
    }

    /**
     * The year's drafts, each read recorded: a draft's inputs carry claims such as medical spend ({@code DR 14} O1.1). A year
     * not started has none, and the read makes no workspace (W-410).
     */
    public List<DraftView> drafts(String email, String profileId, int taxYearStart) {
        taxProfileService.owned(email, profileId);
        List<FilingDraft> drafts = workspaceRepository.findByProfileIdAndTaxYearStart(profileId, taxYearStart)
                .map(found -> draftRepository.findByWorkspaceId(found.getId())).orElse(List.of());
        drafts.forEach(draft -> taxAccessLog.record(email, ReadSubject.DRAFT, draft.getId()));
        return drafts.stream().map(this::view).toList();
    }

    /**
     * Every draft of a profile this account holds, across its years (W-123b): what its computations are listed by.
     *
     * @throws BadRequestException if the profile is not this account's, or is held for erasure
     */
    public List<FilingDraft> profileDrafts(String email, String profileId) {
        taxProfileService.owned(email, profileId);
        return draftRepository.findByProfileId(profileId);
    }

    /**
     * The draft's figures are current again: it was just computed under the shipped pack (W-138), or its corrected holdings
     * re-computed (W-540d4). A filed draft ({@link DraftStatus#ACTED_ON}) keeps {@code holdingsChanged} so the user still sees
     * that the filed figures differ from the books (W-586e e4, D-1460).
     */
    public void clearStaleness(String draftId) {
        draftRepository.findById(draftId)
                .filter(draft -> draft.getStaleness() != null
                        || (draft.getHoldingsChanged() != null && draft.getStatus() != DraftStatus.ACTED_ON))
                .ifPresent(draft -> {
                    draft.setStaleness(null);
                    if (draft.getStatus() != DraftStatus.ACTED_ON) {
                        draft.setHoldingsChanged(null);
                    }
                    draftRepository.save(draft);
                });
    }

    /** A blank draft at revision nil; the workspace's first becomes its primary. */
    public DraftView createDraft(String email, String profileId, int taxYearStart, String label) {
        return started(email, profileId, taxYearStart, label, DraftInputsMapper.blank());
    }

    /**
     * A draft at revision nil holding what another of the profile's drafts for the year holds now (W-763). Only the entries are
     * copied: the status, the regime acted on and the earlier versions stay the other draft's.
     *
     * @throws BadRequestException if the other draft is not this account's, or is of another profile or year
     */
    public DraftView copyDraft(String email, String profileId, int taxYearStart, NewDraftRequest request) {
        FilingDraft source = owned(email, request.copyOf());
        if (!source.getProfileId().equals(profileId) || source.getTaxYearStart() != taxYearStart) {
            throw DraftRefusal.copiedFromElsewhere();
        }
        taxAccessLog.record(email, ReadSubject.DRAFT, source.getId());
        String entries = DraftInputsMapper.text(DraftInputsMapper.tree(source.getInputsJson(), familyOf(source)));
        return started(email, profileId, taxYearStart, request.label(), entries);
    }

    private DraftView started(String email, String profileId, int taxYearStart, String label, String inputsJson) {
        requireLabel(label);
        taxLaw.requireNotGainsOnly(TaxYearId.of(taxYearStart));
        TaxYearWorkspace workspace = workspaceMadeIfAbsent(email, profileId, taxYearStart);
        FilingDraft draft = new FilingDraft();
        draft.setId(UUID.randomUUID().toString());
        draft.setNewlyCreated(true);
        draft.setWorkspaceId(workspace.getId());
        draft.setProfileId(profileId);
        draft.setTaxYearStart(taxYearStart);
        draft.setLabel(label);
        draft.setStatus(DraftStatus.DRAFT);
        draft.setInputsJson(inputsJson);
        draftRepository.save(draft);
        DraftRevision first = revision(draft, 0, email, false);
        first.setFullStateJson(draft.getInputsJson());
        revisionRepository.save(first);
        if (workspace.getPrimaryDraftId() == null) {
            workspace.setPrimaryDraftId(draft.getId());
            workspaceRepository.save(workspace);
        }
        return view(draft);
    }

    /**
     * Renames a draft in any status (W-747): its label is not an entry, so no revision is written and a filed draft stays as filed.
     * Only the label is written, so a save of its entries at the same moment is not undone.
     */
    public DraftView rename(String email, String draftId, String label) {
        requireLabel(label);
        owned(email, draftId);
        draftRepository.rename(draftId, label);
        taxAccessLog.record(email, ReadSubject.DRAFT, draftId);
        return view(owned(email, draftId));
    }

    private static void requireLabel(String label) {
        if (label == null || label.isBlank()) {
            throw DraftRefusal.of(DraftRefusal.Reason.LABEL_MISSING, "A draft needs a label");
        }
    }

    /**
     * The draft and its document, if this account owns it.
     *
     * @throws BadRequestException otherwise
     */
    @Transactional(readOnly = true)
    public OwnedDraft ownedDraft(String email, String draftId) {
        FilingDraft draft = owned(email, draftId);
        JsonNode tree = DraftInputsMapper.tree(draft.getInputsJson(), familyOf(draft));
        return new OwnedDraft(draft, DraftInputsMapper.bind(tree), DraftEntryIds.idsOf(tree));
    }

    /** As {@link #ownedDraft}, no other transaction holding or saving the draft until this one ends (W-944). */
    public OwnedDraft ownedDraftHeld(String email, String draftId) {
        draftRepository.hold(draftId);
        return ownedDraft(email, draftId);
    }

    /** The profile's family member ids in the order they were added, which a draft stored before W-503 counted positions in (W-501). */
    private List<String> familyOf(FilingDraft draft) {
        return familyMemberRepository.findByProfileIdOrderByAuditMetadataCreatedAtAscIdAsc(draft.getProfileId()).stream()
                .map(FamilyMember::getId).toList();
    }

    private DraftView view(FilingDraft draft) {
        return DraftView.of(draft, familyOf(draft));
    }

    /** A draft with its document read, and the ids its employments, tenancies, house properties and loans carry (W-504a). */
    public record OwnedDraft(FilingDraft draft, DraftInputs inputs, DraftEntryIds.EntryIds entryIds) {

        /** A draft read without its entry ids: a caller that never looks a link up, or a test naming an employment by position. */
        public OwnedDraft(FilingDraft draft, DraftInputs inputs) {
            this(draft, inputs, employmentIds(inputs));
        }

        private static DraftEntryIds.EntryIds employmentIds(DraftInputs inputs) {
            int employments = inputs == null || inputs.entered() == null ? 0 : inputs.entered().employments().size();
            return DraftEntryIds.EntryIds.ofEmployments(employments);
        }
    }

    public DraftView draft(String email, String draftId) {
        FilingDraft draft = owned(email, draftId);
        taxAccessLog.record(email, ReadSubject.DRAFT, draftId);
        return view(draft);
    }

    /**
     * Applies {@code patch} if {@code expectedRevision} is current.
     *
     * @throws DraftConflictException if it is not, or the draft is frozen, carrying the draft as it stands
     * @throws BadRequestException if the result would not bind
     */
    public DraftView patch(String email, String draftId, int expectedRevision, JsonNode patch) {
        return save(email, draftId, expectedRevision, patch, Optional.empty());
    }

    /**
     * As {@link #patch}, the revision recording that the change is a salary workbook's (W-133b C5a).
     *
     * @throws BadRequestException if the draft already has a revision importing the same workbook, naming it (C6a)
     */
    public DraftView importInto(String email, String draftId, int expectedRevision, JsonNode patch, WorkbookImport imported) {
        owned(email, draftId);
        revisionRepository.findFirstByDraftIdAndImportedFromWorkbookSha256(draftId, imported.getWorkbookSha256()).ifPresent(earlier -> {
            throw DraftRefusal.alreadyImported(earlier.getRevisionNumber());
        });
        return save(email, draftId, expectedRevision, patch, Optional.of(imported));
    }

    private DraftView save(String email, String draftId, int expectedRevision, JsonNode patch, Optional<WorkbookImport> imported) {
        // A racing save waits on the winner's revision row; bounded, the wait fails as a conflict,
        // so DraftSaveRetry can still answer that the other save had not finished (D-621 C2a)
        revisionRepository.boundLockWaits(RACE_WAIT);
        FilingDraft draft = owned(email, draftId);
        if (!draft.getStatus().isEditable()) {
            throw new DraftConflictException(DraftConflictException.Reason.NOT_EDITABLE,
                    "A draft that is " + draft.getStatus() + " cannot be edited", view(draft), List.of());
        }
        if (draft.getCurrentRevision() != expectedRevision) {
            throw stale(draft, expectedRevision, patch);
        }
        JsonNode inputs = changed(draft, patch).tree();
        boolean reopened = draft.getStatus() == DraftStatus.READY;
        DraftRevision revision = revision(draft, expectedRevision + 1, email, reopened);
        String fullState = DraftInputsMapper.text(inputs);
        revision.setFullStateJson(fullState);
        revision.setChangeSetJson(DraftInputsMapper.text(patch));
        imported.ifPresent(revision::setImportedFrom);
        revisionRepository.save(revision);
        draft.setInputsJson(fullState);
        draft.setCurrentRevision(expectedRevision + 1);
        draft.setStatus(DraftStatus.DRAFT);
        return view(draftRepository.save(draft));
    }

    /**
     * The draft as it would read after {@code patch}, with nothing stored (W-939): checked as a save checks it, so a change that can
     * be tried can be saved. A draft that can no longer be edited can still be tried on.
     *
     * @param expectedRevision the revision the patch was made against, since a patch names a list's entries by position
     * @throws DraftConflictException if that revision is not current, carrying the draft as it stands
     * @throws BadRequestException if the draft is not this account's, or a save would refuse the patch
     */
    @Transactional(readOnly = true)
    public OwnedDraft ownedDraftAfter(String email, String draftId, int expectedRevision, JsonNode patch) {
        FilingDraft draft = owned(email, draftId);
        if (draft.getCurrentRevision() != expectedRevision) {
            throw stale(draft, expectedRevision, patch);
        }
        ChangedInputs changed = changed(draft, patch);
        return new OwnedDraft(draft, changed.bound(), DraftEntryIds.idsOf(changed.tree()));
    }

    /**
     * A draft's entries moved to another year and then changed by each patch in turn, with nothing stored (W-966).
     *
     * @param owned the draft the entries came from, whose ids the patches may name them by
     * @param entered the entries as they stand in that year
     * @param patches changes to what was entered, each made to what the one before left
     * @throws BadRequestException if a patch changes anything but what was entered, or a save would refuse the entry it makes
     */
    @Transactional(readOnly = true)
    public EnteredFacts enteredAfter(OwnedDraft owned, EnteredFacts entered, List<JsonNode> patches) {
        List<String> family = familyOf(owned.draft());
        JsonNode inputs = FamilyLinks.named(DraftInputsMapper.tree(entered, owned.entryIds()), family);
        for (JsonNode patch : patches) {
            requireOnEntries(patch);
            inputs = JsonPatchApplier.apply(inputs, patch);
        }
        FamilyLinks.requireNamed(inputs, Set.copyOf(family), owned.draft().getProfileId());
        DraftEntryIds.assign(inputs);
        DraftEntryIds.requireNamed(inputs);
        return DraftInputsMapper.requireBinds(inputs).entered();
    }

    private static void requireOnEntries(JsonNode patch) {
        for (JsonNode operation : patch) {
            String path = operation.path("path").asString("");
            if (!path.startsWith("/entered/")) {
                throw new BadRequestException("Only what is entered can differ next year, under /entered/; " + path + " is not");
            }
        }
    }

    /** A draft's document after a patch, as text would store it and as the engine reads it. */
    private record ChangedInputs(JsonNode tree, DraftInputs bound) {
    }

    /** The draft's document with {@code patch} applied, refused unless every entry fits; the draft itself is untouched. */
    private ChangedInputs changed(FilingDraft draft, JsonNode patch) {
        List<String> family = familyOf(draft);
        JsonNode inputs = JsonPatchApplier.apply(DraftInputsMapper.tree(draft.getInputsJson(), family), patch);
        FamilyLinks.requireNamed(inputs, Set.copyOf(family), draft.getProfileId());
        DraftEntryIds.assign(inputs);
        DraftEntryIds.requireNamed(inputs);
        DraftInputs bound = DraftInputsMapper.requireBinds(inputs);
        requireNewThirdPartiesHeld(draft, bound.thirdParties());
        EnteredFacts entered = bound.entered() == null ? EnteredFacts.none() : bound.entered();
        bound.evidence().requireFits(entered, TaxYearId.of(draft.getTaxYearStart()));
        EmployerYear.requireFit(bound.employerYears(), entered, DraftEntryIds.idsOf(inputs), TaxYearId.of(draft.getTaxYearStart()));
        bound.thirdParties().requireFits();
        // A patch may remove /filing whole; the draft then answers nothing, and compute asks for its due date
        taxLaw.requireAsked(TaxYearId.of(draft.getTaxYearStart()),
                Optional.ofNullable(bound.filing()).map(DraftInputs.Filing::declarations).orElse(Map.of()));
        Optional.ofNullable(bound.filing()).map(DraftInputs.Filing::revisedReturn)
                .ifPresent(revised -> requireOffered(draft, revised.firstReturnRegime().value()));
        return new ChangedInputs(inputs, bound);
    }

    /** Only ids this patch adds are checked: one named earlier may since have been deleted by retention (W-239a C2a). */
    private void requireNewThirdPartiesHeld(FilingDraft draft, DraftInputs.ThirdParties after) {
        DraftInputs.ThirdParties before = DraftInputsMapper.read(draft.getInputsJson(), familyOf(draft)).thirdParties();
        thirdPartyReferences.requireHeld(draft.getProfileId(), added(before.landlordIds(), after.landlordIds()),
                added(before.lenderIds(), after.lenderIds()));
    }

    private static Set<String> added(List<String> before, List<String> after) {
        Set<String> added = new LinkedHashSet<>(after);
        before.forEach(added::remove);
        return added;
    }

    @Transactional(readOnly = true)
    public List<DraftRevision> revisions(String email, String draftId) {
        owned(email, draftId);
        return revisionRepository.findByDraftIdOrderByRevisionNumber(draftId);
    }

    /** A page of the draft's revisions, the latest save first (W-358c3b, W-744). */
    public Page<DraftRevision> revisions(String email, String draftId, Pageable pageable) {
        owned(email, draftId);
        return revisionRepository.findByDraftId(draftId,
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(Sort.Direction.DESC, "revisionNumber").and(Sort.by("id"))));
    }

    /**
     * The inputs as they stood at {@code number} (W-578): from the latest revision at or before it that stored its full state,
     * replaying only older patches after that; an older revision whose replay cannot be trusted is refused, never shown wrong.
     */
    public JsonNode inputsAt(String email, String draftId, int number) {
        FilingDraft draft = owned(email, draftId);
        if (number < 0 || number > draft.getCurrentRevision()) {
            throw DraftRefusal.noRevision(number, draft.getCurrentRevision());
        }
        List<DraftRevision> revisions = revisionRepository.findByDraftIdOrderByRevisionNumber(draftId);
        DraftRevision base = latestFullState(revisions, number);
        if (base == null) {
            throw DraftRefusal.revisionTooOld();
        }
        JsonNode state = base.getRevisionNumber() == number ? DraftInputsMapper.tree(base.getFullStateJson())
                : replayAfter(base, draft, revisions, number);
        taxAccessLog.record(email, ReadSubject.DRAFT_REVISION, draftId);
        // A revision from before W-503 names family members by position, counted in the family as it stands; one from
        // before W-504a names its tenancy and loan links by position too
        return DraftEntryIds.named(FamilyLinks.named(state, familyOf(draft)));
    }

    private static DraftRevision latestFullState(List<DraftRevision> revisions, int number) {
        DraftRevision base = null;
        for (DraftRevision revision : revisions) {
            if (revision.getRevisionNumber() > number) {
                break;
            }
            if (revision.getFullStateJson() != null) {
                base = revision;
            }
        }
        return base;
    }

    private static JsonNode replayAfter(DraftRevision base, FilingDraft draft, List<DraftRevision> revisions, int number) {
        JsonNode state = DraftInputsMapper.tree(base.getFullStateJson());
        try {
            for (DraftRevision revision : revisions) {
                if (revision.getRevisionNumber() <= base.getRevisionNumber() || revision.getRevisionNumber() > number) {
                    continue;
                }
                state = JsonPatchApplier.apply(state, DraftInputsMapper.tree(revision.getChangeSetJson()));
            }
        } catch (IllegalArgumentException cannotReplay) {
            throw DraftRefusal.revisionTooOld();
        }
        return replayableEntryIds(state, draft, revisions);
    }

    /** An old replayed document's entry ids, or a refusal when a positional link could now point at another entry. */
    private static JsonNode replayableEntryIds(JsonNode state, FilingDraft draft, List<DraftRevision> revisions) {
        Set<String> positional = DraftEntryIds.positionLinkedLists(state);
        if (!positional.isEmpty()) {
            JsonNode current = DraftInputsMapper.tree(draft.getInputsJson());
            for (String list : positional) {
                if (sizeAt(current, list) < sizeAt(state, list) || removedUnder(revisions, list)) {
                    throw DraftRefusal.revisionTooOld();
                }
            }
        }
        JsonNode named = DraftEntryIds.named(state);
        try {
            DraftEntryIds.requireNamed(named);
        } catch (IllegalArgumentException cannotRebuild) {
            throw DraftRefusal.revisionTooOld();
        }
        return named;
    }

    private static int sizeAt(JsonNode document, String path) {
        JsonNode list = document.at(path);
        return list.isArray() ? list.size() : 0;
    }

    private static boolean removedUnder(List<DraftRevision> revisions, String list) {
        for (DraftRevision revision : revisions) {
            if (revision.getChangeSetJson() == null) {
                continue;
            }
            JsonNode patch = DraftInputsMapper.tree(revision.getChangeSetJson());
            if (!patch.isArray()) {
                continue;
            }
            for (JsonNode operation : patch) {
                String path = operation.path("path").asString("");
                if ("remove".equals(operation.path("op").asString(""))
                        && (path.equals(list) || path.startsWith(list + "/"))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Moves the draft along its life cycle; acting on it with a regime records that election ({@code DR 17} L3). */
    public DraftView changeStatus(String email, String draftId, DraftStatusRequest request) {
        FilingDraft draft = owned(email, draftId);
        if (request.status() == null) {
            throw DraftRefusal.of(DraftRefusal.Reason.STATUS_MISSING, "A status change needs a status");
        }
        if (request.regimeCode() != null && request.status() != DraftStatus.ACTED_ON) {
            throw DraftRefusal.of(DraftRefusal.Reason.REGIME_BEFORE_ACTING, "A regime is elected only when acting on a draft");
        }
        if (!draft.getStatus().canBecome(request.status())) {
            throw DraftRefusal.cannotFollow(draft.getStatus(), request.status());
        }
        if (request.regimeCode() != null) {
            requireOffered(draft, request.regimeCode());
        }
        draft.moveTo(request.status(), LocalDateTime.now(clock.withZone(ZoneOffset.UTC)));
        if (request.status() == DraftStatus.ACTED_ON && request.regimeCode() != null) {
            draft.setRegimeElection(request.regimeCode());
            recordElection(draft, request.regimeCode());
        }
        taxAccessLog.record(email, ReadSubject.DRAFT, draftId);
        return view(draftRepository.save(draft));
    }

    /** A stored election is read back as a {@code RegimeCode} for every later computation, so only one the year offers is taken (W-395a). */
    private void requireOffered(FilingDraft draft, String regimeCode) {
        TaxYearId year = TaxYearId.of(draft.getTaxYearStart());
        List<String> offered = taxLaw.regimes(year).stream().map(RegimeCode::value).toList();
        if (!offered.contains(regimeCode)) {
            throw DraftRefusal.notOffered(year, regimeCode, offered);
        }
    }

    private void recordElection(FilingDraft draft, String regimeCode) {
        RegimeElectionHistory history = electionHistoryRepository
                .findByProfileIdAndRegimeCode(draft.getProfileId(), regimeCode)
                .orElseGet(() -> {
                    RegimeElectionHistory created = new RegimeElectionHistory();
                    created.setId(UUID.randomUUID().toString());
                    created.setNewlyCreated(true);
                    created.setProfileId(draft.getProfileId());
                    created.setRegimeCode(regimeCode);
                    return created;
                });
        history.elect(draft.getTaxYearStart(), draft.getId());
        electionHistoryRepository.save(history);
    }

    /** Makes this the workspace's primary draft. */
    public TaxYearWorkspace makePrimary(String email, String draftId) {
        FilingDraft draft = owned(email, draftId);
        TaxYearWorkspace workspace = workspaceRepository.findById(draft.getWorkspaceId()).orElseThrow(
                () -> new IllegalStateException("The draft " + draftId + " has no workspace"));
        workspace.setPrimaryDraftId(draftId);
        return workspaceRepository.save(workspace);
    }

    /**
     * The conflict for a save that collided on every attempt ({@link DraftSaveRetry}): the other save had not
     * committed, so which paths it changes is not yet known and the revision has not visibly moved.
     */
    @Transactional(readOnly = true)
    public DraftConflictException conflictAfterRace(String email, String draftId) {
        return new DraftConflictException(DraftConflictException.Reason.SAVE_NOT_FINISHED, "Another save of this draft had not finished; read the draft and send again",
                view(owned(email, draftId)), List.of());
    }

    private DraftConflictException stale(FilingDraft current, int expectedRevision, JsonNode patch) {
        List<String> changed = revisionRepository.findByDraftIdOrderByRevisionNumber(current.getId()).stream()
                .filter(revision -> revision.getRevisionNumber() > expectedRevision && revision.getChangeSetJson() != null)
                .flatMap(revision -> pathsIn(DraftInputsMapper.tree(revision.getChangeSetJson())).stream())
                .toList();
        List<String> conflicting = pathsIn(patch).stream()
                .filter(path -> changed.stream().anyMatch(other -> overlap(path, other)))
                .toList();
        return new DraftConflictException(DraftConflictException.Reason.MOVED_ON,
                "This draft has moved on to revision " + current.getCurrentRevision(), view(current), conflicting);
    }

    private static List<String> pathsIn(JsonNode patch) {
        List<String> paths = new ArrayList<>();
        patch.forEach(operation -> paths.add(operation.path("path").asString("")));
        return paths;
    }

    /** Whether one path is the other or lies inside it; an array append overlaps the whole array's later appends. */
    private static boolean overlap(String one, String other) {
        return one.equals(other) || one.startsWith(other + "/") || other.startsWith(one + "/");
    }

    private FilingDraft owned(String email, String draftId) {
        FilingDraft draft = draftRepository.findById(draftId)
                .orElseThrow(() -> DraftRefusal.of(DraftRefusal.Reason.NO_SUCH_DRAFT, "This account holds no such draft"));
        try {
            taxProfileService.owned(email, draft.getProfileId());
        } catch (BadRequestException notTheCallers) {
            throw DraftRefusal.of(DraftRefusal.Reason.NO_SUCH_DRAFT, notTheCallers.getMessage());
        }
        return draft;
    }

    private static DraftRevision revision(FilingDraft draft, int number, String changedBy, boolean reopened) {
        DraftRevision revision = new DraftRevision();
        revision.setId(UUID.randomUUID().toString());
        revision.setNewlyCreated(true);
        revision.setDraftId(draft.getId());
        revision.setRevisionNumber(number);
        revision.setChangedBy(changedBy);
        revision.setReopened(reopened);
        return revision;
    }
}
