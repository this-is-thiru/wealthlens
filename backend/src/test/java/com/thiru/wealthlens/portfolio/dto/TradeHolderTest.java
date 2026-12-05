package com.thiru.wealthlens.portfolio.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.shared.dto.enums.AccountType;
import org.junit.jupiter.api.Test;

/** Which stored trades a selection takes (W-485, W-502a; D-1272 C2a an untyped trade is SELF, D-1273 by the holder's id). */
class TradeHolderTest {

    private static final TradeHolder RAVI = new TradeHolder(AccountType.SELF, "ravi-id");

    @Test
    void includes_whenTheTradeIsTheHoldersOwnSelfTrade_takesIt() {
        assertThat(RAVI.includes(AccountType.SELF, "ravi-id")).isTrue();
    }

    @Test
    void includes_whenTheTradeIsAnotherHolders_leavesIt() {
        assertThat(RAVI.includes(AccountType.SELF, "asha-id")).isFalse();
        assertThat(RAVI.includes(AccountType.SELF, "RAVI-ID")).isFalse();
    }

    @Test
    void includes_whenTheTradeIsOutsourced_leavesIt() {
        assertThat(RAVI.includes(AccountType.OUTSOURCED, "ravi-id")).isFalse();
    }

    @Test
    void includes_whenTheTradeStoredNoType_readsItAsSelf() {
        assertThat(RAVI.includes(null, "ravi-id")).isTrue();
    }

    @Test
    void includes_whenTheTradeNamesNoHolder_leavesIt() {
        assertThat(RAVI.includes(AccountType.SELF, null)).isFalse();
    }

    @Test
    void tradeHolder_whenNoHolderIsNamed_refuses() {
        assertThatThrownBy(() -> new TradeHolder(AccountType.SELF, null)).isInstanceOf(NullPointerException.class)
                .hasMessage("A trade holder needs an account holder");
    }
}
