package com.thiru.wealthlens.portfolio.instrument.dto.enums;

/** Why the uploaded lists cannot settle what an instrument is (W-915). */
public enum UnsettledReason {
    /** A held trade names an ISIN that neither NSE's nor AMFI's lists sent do. */
    HELD_ISIN_NOT_LISTED,
    /** A held trade's ISIN is listed under a stock code that is on file with another ISIN. */
    STOCK_CODE_TAKEN,
    /** None of the instrument's ISINs is in the lists sent. */
    NOT_LISTED,
    /** Only a list that does not say kinds names it. */
    KIND_NOT_STATED,
    /** The lists, or a list and the register, give it different kinds. */
    KINDS_DIFFER
}
