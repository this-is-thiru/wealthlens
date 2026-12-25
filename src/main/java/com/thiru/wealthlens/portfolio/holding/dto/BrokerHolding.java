package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import java.util.Optional;

/**
 * One holding as a broker's holdings statement writes it (W-355a, D-1181), every cell already checked: the instrument still by its
 * ISIN, resolved to the app's stock code only through the registry (W-440b).
 *
 * @param row          the line number, as the owner sees it in the file
 * @param name         the instrument as the file names it ({@code NSE:HDFCBANK-EQ})
 * @param averagePrice the broker's average buy price per unit, by the broker's own definition; shown beside the app's, never judged
 *                     (D-1181 C2a); empty where the statement gives none (Upstox, W-355c)
 * @param assetType    whether the statement holds it as a share or a fund unit — the sheet it is on (Zerodha), or the only kind
 *                     the statement carries (Fyers: NSE equity); empty where the statement does not say (Upstox) (W-591)
 */
public record BrokerHolding(int row, String name, String isin, double quantity, Optional<Double> averagePrice,
        Optional<AssetType> assetType) {
}
