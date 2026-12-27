package com.thiru.wealthlens.portfolio.event.dto.enums;

/** Why a corporate action was left unapplied at a broker (W-836). */
public enum CorporateActionSkipReason {
    /** A trade of the stock at the broker waits for the user's answer. */
    TRADES_WAITING,
    /** The action's ex-date is ahead. */
    NOT_YET_DUE,
    /** The action has no ex-date on file. */
    EX_DATE_MISSING,
    /** The holding's records do not fit the action; the sentence says how. */
    HOLDING_NOT_RECONCILED
}
