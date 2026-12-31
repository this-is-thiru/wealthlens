package com.thiru.wealthlens.tax.planning.workspace.controller;

import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import com.thiru.wealthlens.tax.engine.api.DeclarationQuestion;
import com.thiru.wealthlens.tax.planning.jobs.DraftDeletion;
import com.thiru.wealthlens.tax.planning.workspace.DraftConflictException;
import com.thiru.wealthlens.tax.planning.workspace.DraftLabelRequest;
import com.thiru.wealthlens.tax.planning.workspace.DraftRefusal;
import com.thiru.wealthlens.tax.planning.workspace.DraftSaveRetry;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.DraftStatusRequest;
import com.thiru.wealthlens.tax.planning.workspace.DraftView;
import com.thiru.wealthlens.tax.planning.workspace.NewDraftRequest;
import com.thiru.wealthlens.tax.planning.workspace.RevisionResponse;
import com.thiru.wealthlens.tax.planning.workspace.WorkspaceResponse;
import jakarta.validation.Valid;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/** Workspaces and drafts (TS T8), with {@code ETag} and {@code If-Match} on a save ({@code DR 11} F5). */
@RequiredArgsConstructor
@MeApi
@RestController
public class DraftController {

    private static final Pattern REVISION = Pattern.compile("^\"rev-(\\d{1,9})\"$");

    private final DraftService draftService;
    private final DraftSaveRetry draftSaveRetry;
    private final DraftDeletion draftDeletion;

    @GetMapping("/profiles/{profileId}/workspaces/{taxYear}")
    public WorkspaceResponse workspace(@CallerEmail String email, @PathVariable String profileId, @PathVariable int taxYear) {
        return WorkspaceResponse.of(draftService.workspace(email, profileId, taxYear));
    }

    @GetMapping("/profiles/{profileId}/workspaces/{taxYear}/drafts")
    public List<DraftView> drafts(@CallerEmail String email, @PathVariable String profileId, @PathVariable int taxYear) {
        return draftService.drafts(email, profileId, taxYear);
    }

    @PostMapping("/profiles/{profileId}/workspaces/{taxYear}/drafts")
    public ResponseEntity<DraftView> create(@CallerEmail String email, @PathVariable String profileId,
            @PathVariable int taxYear, @Valid @RequestBody NewDraftRequest request) {
        return tagged(request.copyOf() == null
                ? draftService.createDraft(email, profileId, taxYear, request.label())
                : draftService.copyDraft(email, profileId, taxYear, request));
    }

    /** The questions the year's return asks that the engine cannot compute, for a draft's {@code /filing/declarations} (W-090a2). */
    @GetMapping("/declarations/{taxYear}")
    public List<DeclarationQuestion> declarations(@CallerEmail String email, @PathVariable int taxYear) {
        return draftService.declarations(taxYear);
    }

    @GetMapping("/drafts/{draftId}")
    public ResponseEntity<DraftView> draft(@CallerEmail String email, @PathVariable String draftId) {
        return tagged(draftService.draft(email, draftId));
    }

    @PatchMapping("/drafts/{draftId}")
    public ResponseEntity<?> patch(@CallerEmail String email, @PathVariable String draftId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch, @Valid @RequestBody JsonNode patch) {
        try {
            return tagged(draftSaveRetry.patch(email, draftId, revisionIn(ifMatch), patch));
        } catch (DraftConflictException e) {
            return conflict(e.conflict());
        }
    }

    @PutMapping("/drafts/{draftId}/label")
    public ResponseEntity<DraftView> rename(@CallerEmail String email, @PathVariable String draftId,
            @Valid @RequestBody DraftLabelRequest request) {
        return tagged(draftService.rename(email, draftId, request.label()));
    }

    @DeleteMapping("/drafts/{draftId}")
    public void delete(@CallerEmail String email, @PathVariable String draftId) {
        draftDeletion.delete(email, draftId);
    }

    @PostMapping("/drafts/{draftId}/status")
    public ResponseEntity<DraftView> status(@CallerEmail String email, @PathVariable String draftId,
            @Valid @RequestBody DraftStatusRequest request) {
        return tagged(draftService.changeStatus(email, draftId, request));
    }

    @PostMapping("/drafts/{draftId}/primary")
    public WorkspaceResponse primary(@CallerEmail String email, @PathVariable String draftId) {
        return WorkspaceResponse.of(draftService.makePrimary(email, draftId));
    }

    @GetMapping("/drafts/{draftId}/revisions")
    public PagedModel<RevisionResponse> revisions(@CallerEmail String email, @PathVariable String draftId, Pageable pageable) {
        return new PagedModel<>(draftService.revisions(email, draftId, pageable).map(RevisionResponse::of));
    }

    @GetMapping("/drafts/{draftId}/revisions/{number}")
    public JsonNode inputsAt(@CallerEmail String email, @PathVariable String draftId, @PathVariable int number) {
        return draftService.inputsAt(email, draftId, number);
    }

    public static ResponseEntity<DraftConflictException.DraftConflict> conflict(DraftConflictException.DraftConflict conflict) {
        return ResponseEntity.status(HttpStatus.CONFLICT).eTag(tag(conflict.current())).body(conflict);
    }

    static ResponseEntity<DraftView> tagged(DraftView view) {
        return ResponseEntity.ok().eTag(tag(view)).body(view);
    }

    private static String tag(DraftView view) {
        return "\"rev-" + view.revision() + "\"";
    }

    public static int revisionIn(String ifMatch) {
        Matcher match = ifMatch == null ? REVISION.matcher("") : REVISION.matcher(ifMatch);
        if (!match.matches()) {
            throw DraftRefusal.of(DraftRefusal.Reason.REVISION_MISSING, "A change needs an If-Match header holding the revision it was made against");
        }
        return Integer.parseInt(match.group(1));
    }
}
