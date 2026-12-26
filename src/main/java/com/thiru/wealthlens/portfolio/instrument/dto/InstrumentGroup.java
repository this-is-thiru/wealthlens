package com.thiru.wealthlens.portfolio.instrument.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;

/** The recorded type and the current kind, absent when the register cannot distinguish a share from a fund or trust. */
public record InstrumentGroup(AssetType assetType, InstrumentKind instrumentKind) {
}
