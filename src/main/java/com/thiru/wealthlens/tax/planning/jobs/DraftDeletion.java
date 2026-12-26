package com.thiru.wealthlens.tax.planning.jobs;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraft;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deletes a draft its owner no longer wants, as {@link DraftRemoval} does for the jobs (W-747). A draft ever acted on is refused,
 * archived since or not: later years read its losses and its regime ({@code DR 11} F3).
 */
@Service
@Transactional
@RequiredArgsConstructor
public class DraftDeletion {

    private final DraftService draftService;
    private final DraftRemoval draftRemoval;

    public void delete(String email, String draftId) {
        FilingDraft draft = draftService.ownedDraft(email, draftId).draft();
        if (draft.getActedOnAt() != null) {
            throw new BadRequestException("This draft was marked as filed, so it is kept: later years read from it. It can be archived");
        }
        draftRemoval.remove(draft);
    }
}
