package com.thiru.wealthlens.portfolio.charges.dto.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** How often a broker bills an account's maintenance; a card states the charge for a year (W-209). */
@Getter
@RequiredArgsConstructor
public enum AmcChargeFrequency {
    ANNUALLY(1),
    QUARTERLY(4);

    private final int billingsPerYear;
}
