package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.util.List;
import java.util.Map;

/**
 * What a rebuild of one holding did and what it changed (W-540d2a).
 *
 * @param reason why the holding was refused, else null
 * @param differences where the replay differed from what was stored, as the dry run lists them
 * @param before the holding's open lots and realised gain per financial year as stored before the rebuild
 * @param after the same after it; equal to {@code before} unless the status is {@code REBUILT}
 * @param shortSales the sales the replay could not take, when that is why the holding was refused, else empty (W-718)
 */
public record HoldingRebuildResult(HoldingRebuildStatus status, String reason, List<HoldingDifference> differences, Figures before,
        Figures after, List<ShortSale> shortSales) {

    /** An open lot's quantity and price. */
    public record LotFigure(String stockCode, BrokerName brokerName, double quantity, double price) {
    }

    /** The open lots, and the realised gain by financial year label. */
    public record Figures(List<LotFigure> lots, Map<String, Double> realisedGainByYear) {
    }
}
