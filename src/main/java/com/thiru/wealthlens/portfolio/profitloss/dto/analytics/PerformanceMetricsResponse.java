package com.thiru.wealthlens.portfolio.profitloss.dto.analytics;

import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** What the sales of a login's holders came to. A sale counts once, however many lots it took; the holding period is averaged over the lots (W-839). */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PerformanceMetricsResponse {
    private Long totalTrades;
    private Long winCount;
    private Long lossCount;
    private Long breakevenCount;
    private Double averageProfitPerWin;
    private Double averageLossPerLoss;
    private Double winLossRatio;
    private Double averageHoldingPeriodDays;
    private Double portfolioTurnover;
    private StockPerformance bestPerformingStock;
    private StockPerformance worstPerformingStock;
    /** Stocks left out because what some of the sold shares cost is not known (W-709). */
    private List<String> stocksWithoutProfit;
    /** The name on file of each stock left out, by its code; one with no name on file is absent (W-840). */
    private Map<String, String> stockNames;
}
