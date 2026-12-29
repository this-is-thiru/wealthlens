package com.thiru.wealthlens.tax.planning.workspace;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import java.util.List;
import java.util.Optional;

/**
 * Why a draft was not deleted, copied, shown at a version, moved to a status or imported into, as facts beside the sentence
 * (W-822, W-867).
 *
 * @param revision the revision that imported the workbook, or the latest there is where the one asked for is not there; empty
 *     for the other reasons
 * @param regimesOffered the regimes the year offers, where the one asked for is not among them
 */
public record DraftRefusal(Reason reason, Optional<Integer> revision, List<String> regimesOffered) {

    /** What stands in the way. */
    public enum Reason {
        /** The draft was filed once, and later years read from it. */
        FILED_IS_KEPT,
        /** The status asked for does not follow the draft's own. */
        STATUS_CANNOT_FOLLOW,
        WORKBOOK_ALREADY_IMPORTED,
        /** The draft to copy is of another year or taxpayer. */
        COPY_FROM_ELSEWHERE,
        REVISION_NOT_THERE,
        /** Too old to be shown exactly: its links named entries by place. */
        REVISION_TOO_OLD,
        REGIME_NOT_OFFERED,
        /** The return is late, or revises one filed under other rules. */
        REGIME_CHOSEN_TOO_LATE
    }

    public static ExplainedRefusalException filedIsKept() {
        return new ExplainedRefusalException("This draft was marked as filed, so it is kept: later years read from it. It can be archived",
                because(Reason.FILED_IS_KEPT));
    }

    static ExplainedRefusalException cannotFollow(DraftStatus current, DraftStatus asked) {
        return new ExplainedRefusalException("A draft that is " + current + " cannot become " + asked,
                because(Reason.STATUS_CANNOT_FOLLOW));
    }

    static ExplainedRefusalException alreadyImported(int revision) {
        return new ExplainedRefusalException("This workbook was already imported into the draft at revision " + revision,
                new DraftRefusal(Reason.WORKBOOK_ALREADY_IMPORTED, Optional.of(revision), List.of()));
    }

    static ExplainedRefusalException copiedFromElsewhere() {
        return new ExplainedRefusalException("A draft can be copied only within its own profile and tax year",
                because(Reason.COPY_FROM_ELSEWHERE));
    }

    static ExplainedRefusalException noRevision(int asked, int latest) {
        return new ExplainedRefusalException("This draft has no revision " + asked,
                new DraftRefusal(Reason.REVISION_NOT_THERE, Optional.of(latest), List.of()));
    }

    static ExplainedRefusalException revisionTooOld() {
        return new ExplainedRefusalException("This revision predates entry ids and cannot be shown exactly",
                because(Reason.REVISION_TOO_OLD));
    }

    static ExplainedRefusalException notOffered(TaxYearId year, String asked, List<String> offered) {
        return new ExplainedRefusalException("TY " + year.label() + " offers no regime " + asked + "; it offers "
                + String.join(", ", offered), new DraftRefusal(Reason.REGIME_NOT_OFFERED, Optional.empty(), List.copyOf(offered)));
    }

    /** @param why the engine's own sentence: the day, the section and what made the choice late */
    public static ExplainedRefusalException chosenTooLate(String why) {
        return new ExplainedRefusalException(why, because(Reason.REGIME_CHOSEN_TOO_LATE));
    }

    private static DraftRefusal because(Reason reason) {
        return new DraftRefusal(reason, Optional.empty(), List.of());
    }
}
