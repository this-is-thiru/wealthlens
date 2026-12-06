package com.thiru.wealthlens.portfolio.dto;

import java.util.Set;

/**
 * The OUTSOURCED trades {@code transactionIds} of {@code email} moved from the login's own holder {@code fromId} to {@code toId}
 * (W-505a, D-1276 C1a): each module moves its own rows of those trades, in the transaction that published it. Removed by W-507.
 */
public record OutsourcedTradesMoved(String email, String fromId, String toId, Set<String> transactionIds) {

    public OutsourcedTradesMoved {
        transactionIds = Set.copyOf(transactionIds);
    }
}
