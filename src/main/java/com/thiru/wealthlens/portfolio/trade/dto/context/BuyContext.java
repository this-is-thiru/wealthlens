package com.thiru.wealthlens.portfolio.trade.dto.context;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import java.time.LocalDate;
import java.util.Optional;

/**
 * One lot a V2 sale consumed.
 *
 * @param assetType what the lot was recorded as at its buy — the fact the P&L's split falls back on when the sale
 *     itself does not say (W-160d1, D-367)
 * @param unitsAllotted what the lot held before any sale, which a scheme's free units are a share of (W-303b)
 * @param unitsSoldBefore what earlier sales took from the lot
 */
public record BuyContext(double quantity, LocalDate date, double price, Optional<AssetType> assetType,
        double unitsAllotted, double unitsSoldBefore) {
}
