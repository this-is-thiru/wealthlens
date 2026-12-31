package com.thiru.wealthlens.tax.planning.workspace;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import java.util.List;
import java.util.Optional;

/**
 * Why a draft was not made, found, deleted, copied, shown at a version, moved to a status, computed, compared or imported into, as
 * facts beside the sentence (W-822, W-867, W-894).
 *
 * @param revision the revision that imported the workbook, or the latest there is where the one asked for is not there; empty
 *     for the other reasons
 * @param regimesOffered the regimes the year offers, where the one asked for is not among them
 */
public record DraftRefusal(Reason reason, Optional<Integer> revision, List<String> regimesOffered) implements RefusalFacts {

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
        REGIME_CHOSEN_TOO_LATE,
        /** The taxpayer has started nothing for the year. */
        YEAR_NOT_STARTED,
        /** There is none, or its taxpayer is not this account's or is being erased. */
        NO_SUCH_DRAFT,
        LABEL_MISSING,
        STATUS_MISSING,
        /** The save does not say which revision it was made against. */
        REVISION_MISSING,
        /** A regime is elected only when acting on the draft. */
        REGIME_BEFORE_ACTING,
        REGIME_MISSING,
        /** Nothing to compare the draft with: none of the year's papers is confirmed. */
        NO_PAPER_CONFIRMED,
        /** There is none with this receipt, or it is another account's; which is not said (W-898). */
        NO_SUCH_COMPUTATION,
        /** The draft was filed or archived, so its plan takes no decision. */
        PLAN_CLOSED,
        /** The plan offers no such step, and nothing was decided about one. */
        STEP_NOT_IN_PLAN,
        /** There is none with this id on this draft. */
        NO_SUCH_DECISION
    }

    /** A refusal the reason says whole. */
    public static ExplainedRefusalException of(Reason reason, String message) {
        return new ExplainedRefusalException(message, because(reason));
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
