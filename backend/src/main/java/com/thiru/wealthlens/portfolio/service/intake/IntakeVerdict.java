package com.thiru.wealthlens.portfolio.service.intake;

/** What the intake decided for a trade: record it now, or the place it waits instead. */
public sealed interface IntakeVerdict {

    /** Every check passed: the trade is recorded now. */
    record Admitted() implements IntakeVerdict {
    }

    /** Held for the owner's answer; {@code answer} tells the caller where. */
    record Held(String answer) implements IntakeVerdict {
    }

    /** Kept as a temporary until a corporate action before it is performed. */
    record AwaitingCorporateAction(String temporaryId) implements IntakeVerdict {
    }
}
