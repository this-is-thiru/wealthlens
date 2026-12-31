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
    HISTORY_NOT_REPLAYED,
    /** The user has no such entry. */
    NOT_ON_FILE,
    /** The same entry is on file. */
    ALREADY_RECORDED,
    /** The holding has an entry on or before the day the opening position is stated for. */
    EARLIER_ENTRY_RECORDED,
    /** A company event due by the entry's date is not performed at one of its brokers. */
    CORPORATE_ACTION_DUE,
    /** The kind of movement is not one this entry records. */
    REASON_NOT_TAKEN,
    STOCK_MISSING,
    BROKER_MISSING,
    ISIN_MISSING,
    DATE_MISSING,
    QUANTITY_NOT_ABOVE_NIL,
    PRICE_BELOW_NIL,
    CHARGES_BELOW_NIL,
    COST_MISSING,
    COST_NOT_ABOVE_NIL,
    /** Both a cost for each share and one for all are given, or neither. */
    UNIT_OR_TOTAL_COST,
    /** A cost is given with the statement that it is not known. */
    COST_NOT_EXPECTED,
    /** The entry whose cost is stated is not an opening position, or is removed. */
    NOT_AN_OPENING,
    OPENING_FACTS_MISSING,
    /** Facts only an opening position takes are given on another entry. */
    OPENING_FACTS_NOT_EXPECTED,
    ACQUIRED_AFTER_OPENING,
    ALLOTMENT_DATE_MISSING,
    ALLOTTED_AFTER_CREDIT,
    PREVIOUS_OWNER_DATE_MISSING,
    PREVIOUS_OWNER_AFTER_RECEIPT,
    /** How the previous owner came by the shares is given on an entry that has none. */
    PREVIOUS_OWNER_NOT_EXPECTED,
    /** A gift made names nobody who receives it. */
    RECEIVER_MISSING,
    /** An opening position names a second person. */
    OTHER_HOLDER_NOT_EXPECTED,
    SAME_HOLDER,
    /** One side of a gift between two of the user's people is not on file. */
    GIFT_HALF_MISSING,
    /** The entry is not a gift from one of the user's people to another. */
    NOT_A_GIFT_BETWEEN_HOLDERS,
    /** A share chosen to be given or moved was bought after the day it leaves. */
    BOUGHT_AFTER_LEAVING,
    /** A move needs two brokers, and they differ. */
    TWO_BROKERS_NEEDED,
    /** What is held is of a kind that does not move between brokers. */
    KIND_NOT_MOVED,
    LOT_NAMED_TWICE,
    /** A chosen lot is not an open one of that stock, broker and person. */
    LOT_NOT_HELD
}
