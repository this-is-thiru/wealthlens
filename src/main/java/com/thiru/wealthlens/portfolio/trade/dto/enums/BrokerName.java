package com.thiru.wealthlens.portfolio.trade.dto.enums;

import org.springframework.modulith.NamedInterface;

@NamedInterface(name = "holdings", propagate = false)
public enum BrokerName {
    UPSTOX,
    FYERS,
    ZERODHA
}
