package com.thiru.wealthlens.portfolio.instrument.dto.enums;

/**
 * What a file writes to name an instrument (W-440b, D-1055). An ISIN, NSE's symbol and BSE's number are the instrument's own, the same at
 * every broker (W-650c); a scrip code (Upstox's "Scrip Code") and a broker symbol (Fyers' and Upstox's names) are the broker's, so they
 * are registered per broker.
 */
public enum InstrumentAliasKind {
    ISIN,
    NSE_SYMBOL,
    BSE_NUMBER,
    SCRIP_CODE,
    BROKER_SYMBOL;

    public boolean isBrokersOwn() {
        return this == SCRIP_CODE || this == BROKER_SYMBOL;
    }
}
