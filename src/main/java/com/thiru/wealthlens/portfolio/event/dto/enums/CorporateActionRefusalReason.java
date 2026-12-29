package com.thiru.wealthlens.portfolio.event.dto.enums;

/** Why a company event could not be recorded, corrected, reordered or deleted, or an exchange's one decided (W-849, W-870). */
public enum CorporateActionRefusalReason {
    /** No event, or no exchange's event under review, has that id. */
    NOT_ON_FILE,
    /** A correction names another stock or another type than the event has. */
    ANOTHER_STOCK_OR_TYPE,
    /** It has been performed or is on a recorded trade. */
    ALREADY_USED,
    /** Recording it put an ISIN on file, which stays. */
    ISIN_PUT_ON_FILE,
    /** The stock has an event of the same type on that day. */
    ALREADY_RECORDED,
    /** Another event of the stock and day has that order number. */
    ORDER_TAKEN,
    /** It has that order number already. */
    ORDER_UNCHANGED,
    /** The exchange's event was promoted or rejected before. */
    ALREADY_DECIDED,
    /** The exchange's own code for the stock names no stock on file. */
    STOCK_NOT_ON_FILE,
    /** The event entered is for another stock than the exchange's event. */
    ANOTHER_STOCK
}
