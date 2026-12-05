package com.thiru.wealthlens.portfolio.dto;

import com.thiru.wealthlens.shared.dto.enums.AccountType;
import java.util.Objects;
import java.util.Optional;

/**
 * Whose trades a capital-gains summary or a list of held lots is read for (W-485, D-1272): one account type, one holder's name,
 * and whether trades that name no holder are taken too. Which of these a reader asks for is the reader's decision; this only
 * selects on the facts a trade stored.
 *
 * @param accountType the type taken; a trade stored before its type was recorded took {@code SELF} (D-607) and is read as one
 * @param accountHolder the holder taken, matched exactly after trimming, as the portfolio groups its holders (D-558)
 * @param includesUnnamed whether a trade that names no holder is taken
 */
public record TradeHolder(AccountType accountType, Optional<String> accountHolder, boolean includesUnnamed) {

    public TradeHolder {
        Objects.requireNonNull(accountType, "A trade holder needs an account type");
        accountHolder = accountHolder.map(String::trim);
    }

    /** Whether a trade of {@code type} for {@code holder}, either possibly absent, is one this selection takes. */
    public boolean includes(AccountType type, String holder) {
        if ((type == null ? AccountType.SELF : type) != accountType) {
            return false;
        }
        String named = holder == null ? "" : holder.trim();
        return named.isEmpty() ? includesUnnamed : accountHolder.filter(named::equals).isPresent();
    }
}
