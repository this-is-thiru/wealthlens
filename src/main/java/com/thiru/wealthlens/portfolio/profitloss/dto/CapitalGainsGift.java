package com.thiru.wealthlens.portfolio.profitloss.dto;

import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import java.time.LocalDate;
import org.springframework.modulith.NamedInterface;

/**
 * One lot slice given away by the holder as a gift in the year (W-581, D-1515): a fact published for the tax side so
 * tax-year rule data ({@code RS-CG-GIFT-TRANSFER}) decides whether the gift is a transfer in that year.
 */
@NamedInterface(name = "gains", propagate = false)
public record CapitalGainsGift(AssetType assetType, AcquisitionMode acquisitionMode, double quantity, LocalDate givenOn) {

    public CapitalGainsGift {
        if (assetType == null || acquisitionMode == null || givenOn == null) {
            throw new IllegalArgumentException("A gift made needs its asset type, acquisition mode and date given");
        }
        if (!Double.isFinite(quantity) || quantity <= 0) {
            throw new IllegalArgumentException("A gift made needs a positive quantity, but was " + quantity);
        }
    }
}
