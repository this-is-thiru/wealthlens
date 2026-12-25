package com.thiru.wealthlens.portfolio.instrument.dto.enums;

/**
 * What kind of land or building a property sale disposed of (2025 s.86(1) / 1961 s.54F(1); W-088i4):
 * the house-reinvestment exemption excludes a {@link #RESIDENTIAL_HOUSE} as the original asset and
 * reaches {@link #OTHER_LAND_OR_BUILDING} (plots of land, commercial buildings).
 */
public enum PropertyKind {
    RESIDENTIAL_HOUSE,
    OTHER_LAND_OR_BUILDING
}
