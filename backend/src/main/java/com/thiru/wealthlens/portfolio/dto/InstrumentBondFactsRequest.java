package com.thiru.wealthlens.portfolio.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** One bond or debenture's facts as the owner registers them (W-437c, D-1088), under the stock code its trades are stored under. */
public record InstrumentBondFactsRequest(@NotBlank String stockCode, @NotNull Boolean listed, @NotNull Boolean marketLinked) {

    public BondFacts facts() {
        return new BondFacts(listed, marketLinked);
    }
}
