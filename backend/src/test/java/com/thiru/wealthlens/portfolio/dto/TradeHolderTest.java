package com.thiru.wealthlens.portfolio.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.shared.dto.enums.AccountType;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Which stored trades a selection takes (W-485, D-1272: C1a exact after trimming, C2a an untyped trade is SELF). */
class TradeHolderTest {

    private static final TradeHolder RAVI_HOLDING = new TradeHolder(AccountType.SELF, Optional.of(" Ravi "), true);
    private static final TradeHolder ASHA = new TradeHolder(AccountType.SELF, Optional.of("Asha"), false);

    @Test
    void includes_whenTheTradeIsTheHoldersOwnSelfTrade_takesIt() {
        assertThat(RAVI_HOLDING.includes(AccountType.SELF, "Ravi")).isTrue();
        assertThat(RAVI_HOLDING.includes(AccountType.SELF, "  Ravi")).isTrue();
    }

    @Test
    void includes_whenTheTradeIsAnotherHolders_leavesIt() {
        assertThat(RAVI_HOLDING.includes(AccountType.SELF, "Asha")).isFalse();
        assertThat(RAVI_HOLDING.includes(AccountType.SELF, "ravi")).isFalse();
        assertThat(ASHA.includes(AccountType.SELF, "Ravi")).isFalse();
    }

    @Test
    void includes_whenTheTradeIsOutsourced_leavesItWhoeverItNames() {
        assertThat(RAVI_HOLDING.includes(AccountType.OUTSOURCED, "Ravi")).isFalse();
        assertThat(RAVI_HOLDING.includes(AccountType.OUTSOURCED, null)).isFalse();
    }

    @Test
    void includes_whenTheTradeNamesNoHolder_takesItOnlyWhereUnnamedTradesAreIncluded() {
        assertThat(RAVI_HOLDING.includes(AccountType.SELF, null)).isTrue();
        assertThat(RAVI_HOLDING.includes(AccountType.SELF, " ")).isTrue();
        assertThat(ASHA.includes(AccountType.SELF, null)).isFalse();
    }

    @Test
    void includes_whenTheTradeStoredNoType_readsItAsSelf() {
        assertThat(RAVI_HOLDING.includes(null, "Ravi")).isTrue();
        assertThat(ASHA.includes(null, "Ravi")).isFalse();
    }
}
