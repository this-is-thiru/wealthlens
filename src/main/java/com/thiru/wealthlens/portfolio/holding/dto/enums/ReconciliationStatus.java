package com.thiru.wealthlens.portfolio.holding.dto.enums;

/**
 * How a holding on a broker's statement compares with the app's open lots, by quantity alone (W-355a, D-1181 C2a). Whether a
 * difference is a trade not yet entered is not judged: the answer publishes the dates that tell (C7a).
 */
public enum ReconciliationStatus {
    EQUAL,
    QUANTITY_DIFFERS,
    ONLY_AT_BROKER,
    ONLY_IN_APP,
    /** The statement's ISIN is not in the instrument registry, so the app's side cannot be found (C3a). */
    UNREGISTERED
}
