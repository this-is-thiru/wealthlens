package com.thiru.wealthlens.portfolio.dto.enums;

import java.util.Optional;

/**
 * What an instrument is, more finely than the {@link AssetType} its trades, rate cards and charges are kept under (W-650, D-1631): an
 * exchange-traded fund, a business trust and a company's share all trade as {@link AssetType#EQUITY}. A fact, never what a law makes of it.
 */
public enum InstrumentKind {
    COMPANY_SHARE(AssetType.EQUITY),
    EXCHANGE_TRADED_FUND(AssetType.EQUITY),
    REIT(AssetType.EQUITY),
    INVIT(AssetType.EQUITY),
    MUTUAL_FUND(AssetType.MUTUAL_FUND),
    BOND(AssetType.BOND),
    GOLD_BOND(AssetType.GOLD_BOND);

    private final AssetType assetType;

    InstrumentKind(AssetType assetType) {
        this.assetType = assetType;
    }

    public AssetType assetType() {
        return assetType;
    }

    public Optional<BusinessTrustKind> businessTrust() {
        return switch (this) {
            case REIT -> Optional.of(BusinessTrustKind.REIT);
            case INVIT -> Optional.of(BusinessTrustKind.INVIT);
            case COMPANY_SHARE, EXCHANGE_TRADED_FUND, MUTUAL_FUND, BOND, GOLD_BOND -> Optional.empty();
        };
    }
}
