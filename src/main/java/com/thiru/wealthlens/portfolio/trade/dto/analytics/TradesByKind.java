package com.thiru.wealthlens.portfolio.trade.dto.analytics;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;

/** Trades of one asset type and registered kind. An unclassified equity stays separate from company shares. */
public record TradesByKind(AssetType assetType, InstrumentKind instrumentKind, long buys, long sells, double boughtRupees,
        double soldRupees) {
}
