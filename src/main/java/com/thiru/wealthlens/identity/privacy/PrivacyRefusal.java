package com.thiru.wealthlens.identity.privacy;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Why a step of the privacy duties is not recorded, as facts beside the sentence (W-828).
 *
 * @param at the time, UTC, that stands in the way: when the step was recorded, or when the Board's report is due now
 * @param emails the addresses named that the breach does not affect
 */
public record PrivacyRefusal(Reason reason, Optional<LocalDateTime> at, List<String> emails) implements RefusalFacts {

    public enum Reason {
        NO_SUCH_GRIEVANCE,
        GRIEVANCE_ALREADY_ANSWERED,
        NO_SUCH_BREACH,
        BREACH_TIME_IN_FUTURE,
        NOBODY_AFFECTED,
        BOARD_STEP_ALREADY_RECORDED,
        /** The longer period ends no later than the report is due now. */
        REPORT_TIME_NOT_LATER,
        NOT_AFFECTED,
        NO_ERASURE_REQUESTED,
        SNAPSHOT_TIME_IN_FUTURE
    }

    static ExplainedRefusalException of(Reason reason, String message) {
        return new ExplainedRefusalException(message, new PrivacyRefusal(reason, Optional.empty(), List.of()));
    }

    static ExplainedRefusalException at(Reason reason, LocalDateTime at, String message) {
        return new ExplainedRefusalException(message, new PrivacyRefusal(reason, Optional.of(at), List.of()));
    }

    static ExplainedRefusalException notAffected(List<String> emails, String message) {
        return new ExplainedRefusalException(message, new PrivacyRefusal(Reason.NOT_AFFECTED, Optional.empty(), List.copyOf(emails)));
    }
}
