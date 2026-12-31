package com.thiru.wealthlens.portfolio.trade.dto.enums;

/** Why a trade could not be recorded, for a page to say in its own words (W-836). */
public enum TradeRefusalReason {
    /** The stock's code was changed; the trade is entered under the new one. */
    STOCK_RENAMED,
    /** A corporate action due before the trade could not be applied, so the trade would be recorded on the wrong shares. */
    CORPORATE_ACTION_NOT_APPLIED,
    /** A same-day sale has no same-day buy left to square off. */
    SAME_DAY_SALE_WITHOUT_BUY,
    /** The shares credited are already recorded as a buy entered by hand. */
    ENTERED_BY_HAND,
    /** The trade does not say something it must; the refusal names the field (W-855). */
    FIELD_MISSING,
    QUANTITY_NOT_ABOVE_NIL,
    PRICE_BELOW_NIL,
    /** A quantity, price or charge past any real one; the refusal names the field (W-952). */
    AMOUNT_TOO_LARGE,
    /** The stock's code has a space before or after it, so it would name another stock. */
    STOCK_CODE_HAS_SPACES,
    DATED_IN_THE_FUTURE,
    /** A date before 1900; the refusal names the field. */
    DATED_TOO_EARLY,
    /** The time zone the order's time was read in is not one there is (W-954). */
    TIME_ZONE_NOT_KNOWN,
    /** An order number, name or comment is longer than is kept; the refusal names the field. */
    TEXT_TOO_LONG,
    /** Land or a building is entered as a property sale. */
    NOT_A_BROKER_TRADE,
    /** The exchange is not one this kind trades on; the refusal names those that are. */
    EXCHANGE_NOT_ACCEPTED,
    /** A deposit or a policy names an ISIN, which it has none of. */
    ISIN_NOT_EXPECTED,
    /** More shares are sold than are held on the day; the refusal gives both (W-887). */
    NOT_ENOUGH_SHARES,
    /** The trade is of a day the opening position already counts; the refusal gives the opening's day. */
    COUNTED_IN_OPENING,
    /** A recorded rename of the stock names no new code, or its renames lead back to the first. */
    RENAME_NOT_USABLE,
    /** The next six are {@code InstrumentRefusal}'s: the trade does not agree with what is on file of its stock (W-862). */
    STOCK_NOT_ON_FILE,
    ASSET_TYPE_DIFFERS,
    ISIN_NOT_ON_FILE,
    ISIN_DIFFERS,
    TWO_ISINS_ON_DAY,
    MATURITY_DIFFERS,
    /** The trade is dated before entries or company events already on file, and the holding cannot be worked out again to take it (W-897). */
    HOLDING_NOT_REBUILT,
    /** Two rate cards, or two charge profiles of the stock, would both price the trade; an admin has to close one (W-904). */
    RATE_CARDS_OVERLAP,
    /** A sale only tried would, if made, wait for the owner's answer before it is recorded, so what it would come to is not known (W-957). */
    WAITS_FOR_ANSWER,
    /** Another reason, which only the sentence gives. */
    OTHER
}
