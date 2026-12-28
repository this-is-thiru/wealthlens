package com.thiru.wealthlens.tax.planning.workspace;

import java.util.List;

/**
 * A save that cannot apply, because the draft moved on or is frozen; carries what a client needs to merge ({@code DR 11} F5, F10).
 */
public class DraftConflictException extends RuntimeException {

    private final transient DraftConflict conflict;

    DraftConflictException(Reason reason, String sentence, DraftView current, List<String> conflictingPaths) {
        super(sentence);
        this.conflict = new DraftConflict(reason, sentence, current, conflictingPaths);
    }

    public DraftConflict conflict() {
        return conflict;
    }

    /** Why the save could not apply (W-822). */
    public enum Reason {
        /** Another save came first. */
        MOVED_ON,
        /** The draft's status takes no edits. */
        NOT_EDITABLE,
        /** Another save was still running after every attempt, so what it changes is not known. */
        SAVE_NOT_FINISHED
    }

    /**
     * What a 409 carries.
     *
     * @param reason why it could not apply, as a code
     * @param message why it could not apply
     * @param current the draft as it stands
     * @param conflictingPaths the request's paths another save has changed since the revision it was made against
     */
    public record DraftConflict(Reason reason, String message, DraftView current, List<String> conflictingPaths) {
    }
}
