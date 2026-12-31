package com.thiru.wealthlens.portfolio.trade.service.intake;

/** The way a trade reaches the intake; each check names the routes it guards (W-540a). */
public enum IntakeRoute {
    /** {@code POST /api/v1/me/portfolio/transaction/v2}. */
    BY_HAND,
    /** A row of the template upload. */
    UPLOAD,
    /** A row of a broker's tradebook. */
    BROKER_IMPORT,
    /** A temporary trade run again once its corporate action is performed. */
    REDRIVE,
    /** A held trade the owner answered as one to record. */
    HELD_RELEASE,
    /** A sale only tried, to see its gain and tax, in a transaction always undone (W-957); the one route that may be dated after today. */
    TRIED
}
