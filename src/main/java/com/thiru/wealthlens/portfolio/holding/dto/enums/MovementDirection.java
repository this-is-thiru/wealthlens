package com.thiru.wealthlens.portfolio.holding.dto.enums;

/**
 * Which way a {@link MovementDirection#CREDIT} or debit moves shares into or out of a holding key (W-540h1). A credit is an
 * acquisition that is not a trade (an IPO or ESOP allotment); a debit is a disposal that is not a sale, and the transfer and
 * gift work that records one is W-525 and W-526.
 */
public enum MovementDirection {
    CREDIT,
    DEBIT
}
