package com.thiru.wealthlens.portfolio.instrument.dto.enums;

import org.springframework.modulith.NamedInterface;

@NamedInterface(name = "instruments", propagate = false)
public enum AssetType {
    EQUITY,
    MUTUAL_FUND,
    BOND,
    GOLD_BOND,
    FD,
    INSURANCE,
    LAND_OR_BUILDING;

    /** A depository security, which an ISIN names (D-1298 D3); a deposit, a policy and land have none. */
    public boolean hasIsin() {
        return this == EQUITY || this == MUTUAL_FUND || this == BOND || this == GOLD_BOND;
    }

    /**
     * Why a {@link #LAND_OR_BUILDING} is refused on the broker trade paths (W-088g5, D-433): no rate card prices a
     * plot, so the charge engine records nothing for it, a V2 buy's entered charges are replaced by that nothing, and
     * the capital-gains summary reads only coded charges — its purchase expenses could never reach its cost. One
     * sentence for the JSON paths and the upload, so the two cannot drift.
     */
    public static final String NOT_A_BROKER_TRADE = "A LAND_OR_BUILDING cannot be recorded as a broker trade: no"
            + " broker card prices it, so its stamp duty, registration and brokerage would be lost from its cost; enter its sale at"
            + " POST /api/v1/me/portfolio/properties/sales";
}
