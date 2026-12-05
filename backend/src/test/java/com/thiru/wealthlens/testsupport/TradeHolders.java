package com.thiru.wealthlens.testsupport;

import com.thiru.wealthlens.portfolio.dto.TradeHolder;
import com.thiru.wealthlens.shared.dto.enums.AccountType;
import java.util.Optional;

/** The trade selections tests read gains and lots for (W-485). */
public final class TradeHolders {

    /** What a profile that holds the portfolio and names no holder takes: the {@code SELF} trades that name no holder. */
    public static final TradeHolder PORTFOLIO_HOLDER = new TradeHolder(AccountType.SELF, Optional.empty(), true);

    /** What a profile that holds the portfolio and names the holder {@code "Self"} takes, as the trade fixtures name it. */
    public static final TradeHolder SELF_HOLDER = new TradeHolder(AccountType.SELF, Optional.of("Self"), true);

    private TradeHolders() {
    }
}
