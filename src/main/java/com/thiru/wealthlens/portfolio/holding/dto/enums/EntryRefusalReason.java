package com.thiru.wealthlens.portfolio.holding.dto.enums;

/** Why a trade, a movement or a custody transfer could not be recorded, corrected or removed (W-718, W-732). */
public enum EntryRefusalReason {
    /** The trade was made by a company event and is corrected through it. */
    MADE_BY_CORPORATE_ACTION,
    /** The entry was voided before. */
    ALREADY_VOIDED,
    /** The entry's date is after today. */
    DATED_IN_THE_FUTURE,
    /** Fewer shares are held than the gift or transfer moves. */
    NOT_ENOUGH_SHARES,
    /** A company event performed at one of the brokers stands in the way of the transfer. */
    CORPORATE_ACTION_PERFORMED,
    /** A sale would be left without the shares it sold; the refusal names each. */
    SALE_SHORT_OF_SHARES,
    /** Shares of the holding were given away or moved to another broker since. */
    SHARES_GIVEN_OR_MOVED,
    /** The holding has a trade recorded in the first way, whose history is kept as stored. */
    RECORDED_IN_FIRST_FLOW,
    /** The holding's history cannot be worked out again for another reason, which the sentence gives. */
    HISTORY_NOT_REPLAYED
}
