package com.thiru.wealthlens.portfolio.dto.enums;

/**
 * The registered form of a business trust whose units trade on a recognised stock exchange (W-600, D-1501): a fact on the
 * instrument registry, while its trades, lots and broker charges stay {@link AssetType#EQUITY}.
 */
public enum BusinessTrustKind {
    REIT,
    INVIT
}
