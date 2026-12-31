package com.thiru.wealthlens.tax.planning.jobs;

import com.thiru.wealthlens.tax.planning.compute.DraftComputationRepository;
import com.thiru.wealthlens.tax.planning.compute.FollowedPlanRepository;
import com.thiru.wealthlens.tax.planning.compute.PlanDecisionRepository;
import com.thiru.wealthlens.tax.planning.workspace.DraftRevisionRepository;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraft;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraftRepository;
import com.thiru.wealthlens.tax.planning.workspace.TaxYearWorkspaceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deletes a draft with everything that is only its own — revisions, computations, its followed plan and the decisions on it — in one transaction, and unsets it as its
 * workspace's primary. The access log and the regime election history stay: they outlive the draft ({@code DR 14} O4, O5).
 */
@Service
@Transactional
@RequiredArgsConstructor
public class DraftRemoval {

    private final FilingDraftRepository drafts;
    private final DraftRevisionRepository revisions;
    private final DraftComputationRepository computations;
    private final PlanDecisionRepository planDecisions;
    private final FollowedPlanRepository followedPlans;
    private final TaxYearWorkspaceRepository workspaces;
    private final JobFailureRepository jobFailures;

    public void remove(FilingDraft draft) {
        computations.deleteByDraftId(draft.getId());
        revisions.deleteByDraftId(draft.getId());
        planDecisions.deleteByDraftId(draft.getId());
        followedPlans.deleteByDraftId(draft.getId());
        jobFailures.deleteBySubject(JobFailure.forDraft(draft.getId()));
        workspaces.findById(draft.getWorkspaceId()).filter(workspace -> draft.getId().equals(workspace.getPrimaryDraftId()))
                .ifPresent(workspace -> {
                    workspace.setPrimaryDraftId(null);
                    workspaces.save(workspace);
                });
        drafts.delete(draft);
    }
}
