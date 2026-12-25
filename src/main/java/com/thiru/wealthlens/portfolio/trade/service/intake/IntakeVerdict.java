package com.thiru.wealthlens.portfolio.trade.service.intake;

/** What the intake decided for a trade: record it now, skip an already-settled repeat, or hold it for the owner's answer. */
public sealed interface IntakeVerdict {

    /** Every check passed: the trade is recorded now. */
    record Admitted() implements IntakeVerdict {
    }

    /** Already recorded, or already resolved as {@code SAME_TRADE} / {@code NOT_A_TRADE}: a repeat that changes nothing. */
    record AlreadySettled() implements IntakeVerdict {
    }

    /** Held for the owner's answer; {@code answer} tells the caller where. */
    record Held(String answer) implements IntakeVerdict {
    }}
