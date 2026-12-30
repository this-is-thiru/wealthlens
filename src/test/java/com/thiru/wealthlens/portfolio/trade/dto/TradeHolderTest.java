package com.thiru.wealthlens.portfolio.trade.dto;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** A selection of trades always names its holder (W-485, W-502a, W-505b, D-1273). */
class TradeHolderTest {

    @Test
    void tradeHolder_whenNoHolderIsNamed_refuses() {
        assertThatThrownBy(() -> new TradeHolder(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("A trade holder needs an account holder");
    }
}
