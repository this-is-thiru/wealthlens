package com.thiru.wealthlens.portfolio.holding.dto;

import org.springframework.modulith.NamedInterface;

/**
 * Every row naming holder {@code fromId} of {@code email} now names {@code toId}: the first holder was merged into the second
 * (W-502a, D-1273). Each module that stores a holder moves its own rows, in the transaction that published it, so a module refusing
 * the move undoes it whole. A rename publishes nothing, since rows keep only the id (W-502b).
 */
@NamedInterface(name = "holdings", propagate = false)
public record AccountHolderMoved(String email, String fromId, String toId) {
}
