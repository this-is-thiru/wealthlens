package com.thiru.wealthlens.portfolio.trade.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** Which stored trades a selection takes (W-485, W-502a, W-505b): every trade of the holder, by the holder's id (D-1273). */
class TradeHolderTest {

    private static final TradeHolder RAVI = new TradeHolder("ravi-id");

    @Test
    void includes_whenTheTradeIsTheHolders_takesIt() {
        assertThat(RAVI.includes("ravi-id")).isTrue();
    }

    @Test
    void includes_whenTheTradeIsAnotherHolders_leavesIt() {
        assertThat(RAVI.includes("asha-id")).isFalse();
        assertThat(RAVI.includes("RAVI-ID")).isFalse();
    }

    @Test
    void includes_whenTheTradeNamesNoHolder_leavesIt() {
        assertThat(RAVI.includes(null)).isFalse();
    }

    @Test
    void tradeHolder_whenNoHolderIsNamed_refuses() {
        assertThatThrownBy(() -> new TradeHolder(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("A trade holder needs an account holder");
    }
}
