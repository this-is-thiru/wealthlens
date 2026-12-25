package com.thiru.wealthlens.portfolio.trade.dto;

import java.util.Objects;
import org.springframework.modulith.NamedInterface;

/**
 * Whose trades a capital-gains summary or a list of held lots is read for (W-485, W-502a, W-505b; D-1272, D-1273): one account
 * holder, by the holder's id, so no spelling of a name can move a trade in or out, and every trade of that holder is theirs. Which
 * holder a reader asks for is the reader's decision; this only selects on the fact a trade stored.
 *
 * @param accountHolderId the holder taken, by its id in the register
 */
@NamedInterface(name = "holdings", propagate = false)
public record TradeHolder(String accountHolderId) {

    public TradeHolder {
        Objects.requireNonNull(accountHolderId, "A trade holder needs an account holder");
    }

    /** Whether a trade for the holder {@code holderId} is one this selection takes. */
    public boolean includes(String holderId) {
        return accountHolderId.equals(holderId);
    }
}
