package com.thiru.wealthlens.portfolio.dto;

/**
 * Every row naming holder {@code fromId} of {@code email} now names {@code toId}, called {@code name} (W-502a, D-1273): a rename
 * when the two ids are one, a merge when they differ. Each module that stores a holder moves its own rows, in the transaction
 * that published it, so a module refusing the move undoes it whole.
 */
public record AccountHolderMoved(String email, String fromId, String toId, String name) {

    public boolean isMerge() {
        return !fromId.equals(toId);
    }
}
