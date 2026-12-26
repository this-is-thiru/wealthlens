package com.thiru.wealthlens.portfolio.instrument.dto.enums;

import java.util.Optional;
import org.springframework.modulith.NamedInterface;

/**
 * What an instrument is, more finely than the {@link AssetType} its trades, rate cards and charges are kept under (W-650, D-1631): an
 * exchange-traded fund, a business trust and a company's share all trade as {@link AssetType#EQUITY}. A fact, never what a law makes of it.
 */
@NamedInterface(name = "instruments", propagate = false)
public enum InstrumentKind {
    COMPANY_SHARE(AssetType.EQUITY, Underlying.SHARES),
    EXCHANGE_TRADED_FUND(AssetType.EQUITY, null),
    REIT(AssetType.EQUITY, Underlying.PROPERTY),
    INVIT(AssetType.EQUITY, Underlying.INFRASTRUCTURE),
    MUTUAL_FUND(AssetType.MUTUAL_FUND, null),
    BOND(AssetType.BOND, Underlying.DEBT),
    GOLD_BOND(AssetType.GOLD_BOND, Underlying.GOLD);

    private final AssetType assetType;
    private final Underlying underlying;

    InstrumentKind(AssetType assetType, Underlying underlying) {
        this.assetType = assetType;
        this.underlying = underlying;
    }

    public AssetType assetType() {
        return assetType;
    }

    /** What every one of this kind is in; empty for a fund, each of which states its own (W-784). */
    public Optional<Underlying> underlying() {
        return Optional.ofNullable(underlying);
    }
}
