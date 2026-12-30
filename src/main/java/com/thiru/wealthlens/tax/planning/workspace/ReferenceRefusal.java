package com.thiru.wealthlens.tax.planning.workspace;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;

/**
 * Why a family member, landlord or lender is kept, and the draft that names them, as facts beside the sentence (W-820).
 *
 * @param draftId the first such draft
 * @param label what its owner calls it
 * @param taxYearStart its tax year's first calendar year
 */
public record ReferenceRefusal(Reason reason, String draftId, String label, int taxYearStart) implements RefusalFacts {

    /** How the draft names the record. */
    public enum Reason {
        NAMED_BY_A_RETURN,
        /** By place in the list, as drafts stored before W-503 do, so deleting any member could make it name another. */
        NAMED_BY_PLACE
    }

    static ExplainedRefusalException of(Reason reason, FilingDraft draft, String message) {
        return new ExplainedRefusalException(message, new ReferenceRefusal(reason, draft.getId(), draft.getLabel(), draft.getTaxYearStart()));
    }
}
