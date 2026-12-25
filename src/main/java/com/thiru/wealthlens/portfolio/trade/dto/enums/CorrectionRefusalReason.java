package com.thiru.wealthlens.portfolio.trade.dto.enums;

/** Why a trade could not be corrected (W-718). */
public enum CorrectionRefusalReason {
    /** The trade was made by a company event and is corrected through it. */
    MADE_BY_CORPORATE_ACTION,
    /** The trade was voided before. */
    ALREADY_VOIDED,
    /** The new date is after today. */
    DATED_IN_THE_FUTURE,
    /** A sale would be left without the shares it sold; the refusal names each. */
    SALE_SHORT_OF_SHARES,
    /** Shares of the trade were given away or moved to another broker since. */
    SHARES_GIVEN_OR_MOVED,
    /** The holding has a trade recorded in the first way, whose history is kept as stored. */
    RECORDED_IN_FIRST_FLOW,
    /** The holding's history cannot be worked out again for another reason, which the sentence gives. */
    HISTORY_NOT_REPLAYED
}
