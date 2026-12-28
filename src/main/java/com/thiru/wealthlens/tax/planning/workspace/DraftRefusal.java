package com.thiru.wealthlens.tax.planning.workspace;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import java.util.Optional;

/**
 * Why a draft was not deleted, moved to a status or imported into, as facts beside the sentence (W-822).
 *
 * @param revision the revision that imported the workbook; empty for the other reasons
 */
public record DraftRefusal(Reason reason, Optional<Integer> revision) {

    /** What stands in the way. */
    public enum Reason {
        /** The draft was filed once, and later years read from it. */
        FILED_IS_KEPT,
        /** The status asked for does not follow the draft's own. */
        STATUS_CANNOT_FOLLOW,
        WORKBOOK_ALREADY_IMPORTED
    }

    public static ExplainedRefusalException filedIsKept() {
        return new ExplainedRefusalException("This draft was marked as filed, so it is kept: later years read from it. It can be archived",
                new DraftRefusal(Reason.FILED_IS_KEPT, Optional.empty()));
    }

    static ExplainedRefusalException cannotFollow(DraftStatus current, DraftStatus asked) {
        return new ExplainedRefusalException("A draft that is " + current + " cannot become " + asked,
                new DraftRefusal(Reason.STATUS_CANNOT_FOLLOW, Optional.empty()));
    }

    static ExplainedRefusalException alreadyImported(int revision) {
        return new ExplainedRefusalException("This workbook was already imported into the draft at revision " + revision,
                new DraftRefusal(Reason.WORKBOOK_ALREADY_IMPORTED, Optional.of(revision)));
    }
}
