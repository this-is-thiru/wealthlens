package com.thiru.wealthlens.brokercharges.dto.enums;

/** Why a stored charge without a scheme profile was left as it is (W-666). */
public enum ProfileGapReason {

    /** The trade was voided or is gone, or the lots the sale took are not all recorded with their day of purchase. */
    TRADE_NOT_RECORDED,

    /** Priced today it is still a gap: no profile is on file for the day of the sale. */
    STILL_A_GAP,

    /** Priced today it would cost something else than what is recorded, and a stored charge is never re-priced (ADR-32). */
    AMOUNT_WOULD_CHANGE
}
