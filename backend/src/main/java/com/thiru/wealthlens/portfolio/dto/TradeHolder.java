package com.thiru.wealthlens.portfolio.dto;

import com.thiru.wealthlens.shared.dto.enums.AccountType;
import java.util.Objects;

/**
 * Whose trades a capital-gains summary or a list of held lots is read for (W-485, W-502a; D-1272, D-1273): one account type and
 * one account holder, by the holder's id, so no spelling of a name can move a trade in or out. Which holder a reader asks for is
 * the reader's decision; this only selects on the facts a trade stored.
 *
 * @param accountType the type taken; a trade stored before its type was recorded took {@code SELF} (D-607) and is read as one
 * @param accountHolderId the holder taken, by its id in the register
 */
public record TradeHolder(AccountType accountType, String accountHolderId) {

    public TradeHolder {
        Objects.requireNonNull(accountType, "A trade holder needs an account type");
        Objects.requireNonNull(accountHolderId, "A trade holder needs an account holder");
    }

    /** Whether a trade of {@code type}, possibly unrecorded, for the holder {@code holderId} is one this selection takes. */
    public boolean includes(AccountType type, String holderId) {
        return (type == null ? AccountType.SELF : type) == accountType && accountHolderId.equals(holderId);
    }
}
