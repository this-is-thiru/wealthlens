package com.thiru.wealthlens.portfolio.importing.dto;

import java.util.List;

/** What one broker tradebook holds after reading: its trades and any credit movements (W-540l2). */
public record BrokerTradebook(List<BrokerTrade> trades, List<BrokerCredit> credits) {

    public BrokerTradebook {
        trades = List.copyOf(trades);
        credits = List.copyOf(credits);
    }
}
