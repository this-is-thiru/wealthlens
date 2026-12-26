package com.thiru.wealthlens.portfolio.instrument.dto.enums;

/**
 * What the money put in something is in (W-784): a gold exchange-traded fund and a gold bond are both gold. A fact of the instrument, never
 * what a law makes of it. A fund that holds more than one of them is {@link #MIXED}; its parts change by the day and are not kept.
 */
public enum Underlying {
    SHARES,
    GOLD,
    SILVER,
    DEBT,
    PROPERTY,
    INFRASTRUCTURE,
    MIXED,
    DEPOSIT,
    INSURANCE
}
