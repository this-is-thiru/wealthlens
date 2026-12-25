package com.thiru.wealthlens.portfolio.instrument.dto;

/**
 * Published when the registry gains an alias (W-452, D-1186 C2a), so what caches an instrument by its stock code — the charge
 * profile resolver — reads the registry again. It names nothing: every cached answer may have changed.
 */
public record InstrumentAliasesRegistered() {
}
