package com.thiru.wealthlens.portfolio.instrument.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import org.springframework.modulith.NamedInterface;

/** The name and kind on file for a stock. Either fact may be missing independently. */
@NamedInterface(name = "instruments", propagate = false)
public record InstrumentLabel(String name, InstrumentKind kind) {
}
