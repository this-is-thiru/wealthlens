package com.thiru.wealthlens.portfolio.instrument.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;

/** The name and kind on file for a stock. Either fact may be missing independently. */
public record InstrumentLabel(String name, InstrumentKind kind) {
}
