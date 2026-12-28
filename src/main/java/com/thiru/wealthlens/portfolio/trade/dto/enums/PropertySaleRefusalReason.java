package com.thiru.wealthlens.portfolio.trade.dto.enums;

/**
 * Why a property sale could not be recorded or removed (W-841). One dated after today keeps the reason every entry gives,
 * {@code DATED_IN_THE_FUTURE} of {@code EntryRefusalReason}.
 */
public enum PropertySaleRefusalReason {
    /** The user has no property sale with that id. */
    NOT_ON_FILE,
    /** The same property, bought and sold on the same days, is recorded. */
    ALREADY_RECORDED,
    NAME_MISSING,
    /** The day it was bought or the day it was sold is missing. */
    DATES_MISSING,
    /** It was sold on or before the day it was bought. */
    SOLD_BY_THE_PURCHASE_DAY,
    SALE_PRICE_MISSING,
    STAMP_DUTY_VALUE_MISSING,
    TAXED_ON_RECEIPT_NOT_ABOVE_NIL,
    AGREEMENT_INCOMPLETE,
    AGREEMENT_AFTER_SALE,
    PAYMENT_INCOMPLETE,
    PAYMENT_AFTER_SALE,
    PAYMENTS_ABOVE_PRICE,
    VALUATION_INCOMPLETE,
    /** A property bought has no cost. */
    COST_MISSING,
    /** A property bought has a previous owner entered. */
    PREVIOUS_OWNER_NOT_EXPECTED,
    /** No property sale is entered with that way of acquiring. */
    ACQUISITION_MODE_NOT_TAKEN,
    /** A property received has a cost or acquisition expense of the seller's own. */
    OWN_COST_NOT_EXPECTED,
    PREVIOUS_OWNER_MISSING,
    PREVIOUS_OWNER_INCOMPLETE,
    /** Both the previous owner's cost and a value are given, or neither. */
    PREVIOUS_OWNER_COST_OR_VALUE,
    PREVIOUS_OWNER_AFTER_RECEIPT,
    /** The list itself is missing; an empty one says there were none. */
    IMPROVEMENTS_MISSING,
    IMPROVEMENT_INCOMPLETE,
    IMPROVEMENT_OUTSIDE_OWNERSHIP,
    /** The map itself is missing; an empty one says there were none. */
    EXPENSES_MISSING,
    EXPENSE_NOT_KNOWN,
    /** An expense has no amount, or one below nil. */
    EXPENSE_AMOUNT_MISSING
}
