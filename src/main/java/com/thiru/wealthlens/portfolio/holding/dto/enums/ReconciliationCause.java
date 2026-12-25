package com.thiru.wealthlens.portfolio.holding.dto.enums;

/**
 * A fact that can explain a reconciliation difference (W-540o O2), read from the stored rows, never guessed: a pending row of the
 * key; a trade of the removed V1 flow or one recorded before trades named their flow; a split, bonus or demerger of the stock not
 * yet applied; the statement holding more than the replay with nothing else to explain it; or nothing found.
 */
public enum ReconciliationCause {
    PENDING_ROW,
    V1_OR_FLOWLESS_TRADE,
    ACTION_NOT_APPLIED,
    TRANSFER_NOT_RECORDED,
    UNEXPLAINED
}
